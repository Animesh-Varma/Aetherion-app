package dev.animeshvarma.aetherion.plugins

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.animeshvarma.aetherion.media.NowPlayingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Event-driven media triggers + low-frequency fallback poll for plugins whose authoritative
 * manifest declares background_sync_seconds (Euterpe: 60s Last.fm fallback; local media changes
 * trigger immediately via NowPlayingState without network polling). Runs while the app process
 * is alive and is kept alive in the background by PluginSyncService when eligible.
 */
@Singleton
class PluginAutoSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcher: PluginActionDispatcher,
    private val store: PluginPersistenceStore,
    private val secretStore: PluginSecretStore,
    private val manifestRepository: PluginManifestRepository,
    private val pluginFiles: PluginFiles,
    private val logCenter: PluginLogCenter,
    private val nowPlayingState: NowPlayingState
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val mutex = Mutex()
    private val lastRun = ConcurrentHashMap<String, Long>()
    private val fallbackMultiplier = ConcurrentHashMap<String, Int>()
    @Volatile private var cachedPlugins: List<PluginDescriptor> = emptyList()
    @Volatile private var lastDiscoveryAt: Long = 0L
    @Volatile private var mediaState = MediaSyncState()
    private val mediaGeneration = AtomicLong(0L)
    private var idleJob: Job? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            nowPlayingState.track.collect { track ->
                val (nextState, effect) = MediaSyncPolicy.onTrackEvent(
                    state = mediaState,
                    isPlaying = track?.playing == true,
                    idleTimerActive = idleJob?.isActive == true
                )
                mediaState = nextState
                when (effect) {
                    MediaSyncEffect.RunPlayingNow -> {
                        mediaGeneration.incrementAndGet()
                        idleJob?.cancel()
                        idleJob = null
                        // Playing track / automatic song change updates immediately (no idle wait).
                        runMediaTriggered(idleCheck = false)
                    }
                    is MediaSyncEffect.ScheduleIdle -> {
                        val startedAt = mediaGeneration.get()
                        // Give local playback 2 minutes to resume before switching the Note to idle.
                        idleJob = scope.launch {
                            delay(effect.delayMs)
                            if (
                                mediaGeneration.get() == startedAt &&
                                nowPlayingState.track.value?.playing != true
                            ) {
                                runMediaTriggered(idleCheck = true)
                                if (mediaGeneration.get() == startedAt) {
                                    mediaState = MediaSyncPolicy.afterIdleCheck()
                                }
                            }
                        }
                    }
                    MediaSyncEffect.None -> Unit
                }
            }
        }
        scope.launch {
            while (isActive) {
                delay(FALLBACK_CHECK_MS)
                runFallbackTick()
            }
        }
    }

    fun refreshPlugins() {
        lastDiscoveryAt = 0L
        fallbackMultiplier.clear()
        // A plugin enabled while a local track is already playing must update immediately.
        scope.launch {
            val track = nowPlayingState.track.value
            if (track != null && track.playing) {
                mediaGeneration.incrementAndGet()
                mediaState = MediaSyncPolicy.onPlaying()
                idleJob?.cancel()
                idleJob = null
                runMediaTriggered(idleCheck = false)
            }
        }
    }

    private suspend fun descriptors(force: Boolean = false): List<PluginDescriptor> {
        val now = System.currentTimeMillis()
        if (!force && now - lastDiscoveryAt < DISCOVERY_CACHE_MS && cachedPlugins.isNotEmpty()) {
            return cachedPlugins
        }
        val discovered = PluginRuntime.listPlugins(context)
        val plugins = manifestRepository.resolveAll(discovered)
        cachedPlugins = plugins
        lastDiscoveryAt = now
        return plugins
    }

    private fun isEligible(descriptor: PluginDescriptor): Boolean =
        descriptor.backgroundSyncSeconds > 0 &&
            descriptor.permissions.backgroundWork &&
            !descriptor.isUnofficial &&
            !store.isDeleted(descriptor.id) &&
            store.isEnabled(descriptor.id) &&
            store.isBackgroundAutoOptIn(descriptor.id) &&
            store.hasConsent(
                descriptor.id,
                descriptor.version,
                descriptor.hash,
                descriptor.permissions,
                descriptor.backgroundSyncSeconds
            )

    private suspend fun runMediaTriggered(idleCheck: Boolean) {
        mutex.withLock {
            runCatching {
                val plugins = descriptors()
                for (descriptor in plugins) {
                    if (!isEligible(descriptor)) continue
                    if ("media.read" !in descriptor.permissions.actions.map { it.lowercase() }) continue
                    lastRun[descriptor.id] = System.currentTimeMillis()
                    fallbackMultiplier[descriptor.id] = 1
                    val result = runAuto(descriptor, idleCheck)
                    // A playing local-media event resets backoff; the idle check starts idle backoff.
                    fallbackMultiplier[descriptor.id] = if (idleCheck) {
                        AutoSyncBackoffPolicy.nextMultiplier(1, result)
                    } else {
                        1
                    }
                }
            }
        }
    }

    private suspend fun runFallbackTick() {
        mutex.withLock {
            runCatching {
                val plugins = descriptors()
                val now = System.currentTimeMillis()
                for (descriptor in plugins) {
                    if (!isEligible(descriptor)) continue
                    val mediaPlugin = "media.read" in descriptor.permissions.actions.map { it.lowercase() }
                    if (!MediaSyncPolicy.fallbackAllowed(mediaState, mediaPlugin)) continue
                    val last = lastRun[descriptor.id] ?: 0L
                    val multiplier = fallbackMultiplier[descriptor.id] ?: 1
                    val baseSeconds = AutoSyncPollingPolicy.baseSeconds(
                        descriptor.backgroundSyncSeconds,
                        store.loadRawValue(descriptor.module, "poll_minutes")
                    )
                    if (now - last < AutoSyncBackoffPolicy.intervalMs(baseSeconds, multiplier)) continue
                    lastRun[descriptor.id] = now
                    val result = runAuto(descriptor, idleCheck = false)
                    fallbackMultiplier[descriptor.id] = AutoSyncBackoffPolicy.nextMultiplier(multiplier, result)
                }
            }
        }
    }

    private suspend fun runAuto(descriptor: PluginDescriptor, idleCheck: Boolean): JsonElement? {
        return runCatching {
            val schema = PluginRuntime.loadUi(context, descriptor.module)
            val persisted = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
            if (descriptor.permissions.storage) {
                val secrets = descriptor.permissions.secrets.toSet()
                persisted.putAll(
                    store.load(descriptor.module, schema).filterKeys { key ->
                        !PluginPersistenceCodec.isSensitiveKey(key) || key in secrets
                    }
                )
                for (secretKey in descriptor.permissions.secrets) {
                    if (schema.settings[secretKey]?.persistent != true) continue
                    val value = secretStore.get(descriptor.id, secretKey) ?: continue
                    persisted[secretKey] = JsonPrimitive(value)
                }
            }
            val base = PluginJson.optionsPayload(schema, persisted, emptyMap())
            val extra = mutableMapOf<String, kotlinx.serialization.json.JsonElement>(
                "_auto_sync" to JsonPrimitive(true)
            )
            if (idleCheck) extra["_idle_check"] = JsonPrimitive(true)
            val options = JsonObject(base + extra)
            PluginRuntime.runPlugin(
                context = context,
                moduleName = descriptor.module,
                options = options,
                onAction = { request ->
                    runBlocking(Dispatchers.IO) {
                        dispatcher.handle(
                            request = request,
                            permissions = descriptor.permissions,
                            approval = PluginRunApproval(approved = true),
                            hostLog = { message -> logCenter.append(descriptor.title, message) },
                            warmupLog = { entry ->
                                logCenter.append(
                                    descriptor.title,
                                    entry.message,
                                    isWarmup = true,
                                    warmupAction = entry.action
                                )
                            },
                            pluginId = descriptor.id
                        )
                    }
                },
                onLog = { message -> logCenter.append(descriptor.title, message) }
            ).result
        }.onFailure {
            logCenter.append(descriptor.title, "Auto-update failed.")
        }.getOrNull()
    }

    companion object {
        private const val DISCOVERY_CACHE_MS = 60_000L
        private const val FALLBACK_CHECK_MS = 15_000L
    }
}
