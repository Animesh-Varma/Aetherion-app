package dev.animeshvarma.aetherion.plugins

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Host-side periodic auto-run for plugins whose authoritative manifest declares a
 * background_sync_seconds cadence (currently Euterpe, every 7s). The loop lives while the app
 * process is alive; foreground-only plugins are never auto-run.
 */
@Singleton
class PluginAutoSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcher: PluginActionDispatcher,
    private val store: PluginPersistenceStore,
    private val secretStore: PluginSecretStore,
    private val manifestRepository: PluginManifestRepository,
    private val pluginFiles: PluginFiles,
    private val logCenter: PluginLogCenter
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val busy = AtomicBoolean(false)
    private val lastRun = ConcurrentHashMap<String, Long>()

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            while (isActive) {
                delay(1_000)
                tick()
            }
        }
    }

    private suspend fun tick() {
        if (!busy.compareAndSet(false, true)) return
        try {
            val discovered = PluginRuntime.listPlugins(context)
            val plugins = manifestRepository.resolveAll(discovered)
            val now = System.currentTimeMillis()
            for (descriptor in plugins) {
                val intervalSeconds = descriptor.backgroundSyncSeconds
                if (intervalSeconds <= 0 || !descriptor.permissions.backgroundWork) continue
                if (descriptor.isUnofficial) continue // authoritative manifests only
                if (store.isDeleted(descriptor.id) || !store.isEnabled(descriptor.id)) continue
                if (!store.hasConsent(
                        descriptor.id,
                        descriptor.version,
                        descriptor.hash,
                        descriptor.permissions
                    )
                ) continue
                val last = lastRun[descriptor.id] ?: 0L
                if (now - last < intervalSeconds * 1000L) continue
                lastRun[descriptor.id] = now
                runAuto(descriptor)
            }
        } catch (_: Throwable) {
            // Keep the loop alive; the next tick retries.
        } finally {
            busy.set(false)
        }
    }

    private suspend fun runAuto(descriptor: PluginDescriptor) {
        runCatching {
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
            val options = kotlinx.serialization.json.JsonObject(
                base + ("_auto_sync" to JsonPrimitive(true))
            )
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
                            hostLog = { message -> logCenter.append(descriptor.title, message) }
                        )
                    }
                },
                onLog = { message -> logCenter.append(descriptor.title, message) }
            )
        }.onFailure {
            logCenter.append(descriptor.title, "Auto-update failed.")
        }
    }
}
