package dev.animeshvarma.aetherion.plugins

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.serialization.json.JsonElement
import java.io.File
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Thin Chaquopy entry point for app-hosted Aetherion plugins.
 *
 * All methods call into Python synchronously; callers must run them on a
 * background dispatcher/executor, never the main thread.
 */
data class PluginInspectionOutcome(
    val permissions: PluginPermissions? = null,
    val error: String? = null
)

object PluginRuntime {
    const val HOST_MODULE = "aetherion_host"

    @Volatile
    private var configuredCustomDir: String? = null

    @Synchronized
    private fun ensureStarted(context: Context) {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
        val customDir = File(context.applicationContext.filesDir, PluginFiles.CUSTOM_DIR_NAME)
        customDir.mkdirs()
        val path = customDir.absolutePath
        if (configuredCustomDir != path) {
            Python.getInstance()
                .getModule(HOST_MODULE)
                .callAttr("configure", path)
            configuredCustomDir = path
        }
    }

    fun forgetPlugin(context: Context, moduleName: String) {
        runCatching {
            ensureStarted(context)
            Python.getInstance()
                .getModule(HOST_MODULE)
                .callAttr("forget_plugin", moduleName)
        }
    }

    fun listPlugins(context: Context): List<DiscoveredPlugin> {
        ensureStarted(context)
        val raw = Python.getInstance()
            .getModule(HOST_MODULE)
            .callAttr("list_plugins")
            .toString()
        return PluginJson.parseDiscoveredPlugins(raw)
    }

    fun inspectPluginFile(context: Context, path: String): PluginInspectionOutcome {
        ensureStarted(context)
        val raw = runCatching {
            Python.getInstance()
                .getModule(HOST_MODULE)
                .callAttr("inspect_plugin_file", path)
                .toString()
        }.getOrElse { error ->
            return PluginInspectionOutcome(
                error = "Could not inspect plugin: ${error.message ?: "sandbox error"}"
            )
        }
        return runCatching {
            val root = PluginJson.json.parseToJsonElement(raw).jsonObject
            val ok = (root["ok"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            if (ok != "true") {
                val message = (root["error"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?: "Plugin failed sandbox validation."
                return PluginInspectionOutcome(error = message)
            }
            val perms = root["declared_permissions"] as? kotlinx.serialization.json.JsonObject
                ?: return PluginInspectionOutcome(permissions = PluginPermissions())
            val decoded = PluginJson.json.decodeFromJsonElement(PluginPermissions.serializer(), perms)
            val normalized = decoded.normalizedOrNull()
                ?: return PluginInspectionOutcome(error = "Plugin permissions are invalid.")
            PluginInspectionOutcome(permissions = normalized)
        }.getOrElse {
            PluginInspectionOutcome(error = "Plugin inspection returned an unreadable result.")
        }
    }

    fun loadUi(context: Context, moduleName: String): PluginUiSchema {
        ensureStarted(context)
        val raw = Python.getInstance()
            .getModule(HOST_MODULE)
            .callAttr("build_ui", moduleName)
            .toString()
        return PluginJson.parseUiSchema(raw)
    }

    fun runPlugin(
        context: Context,
        moduleName: String,
        options: JsonObject,
        onAction: (PluginActionRequest) -> JsonObject,
        onLog: (String) -> Unit = {}
    ): PluginRunOutcome {
        ensureStarted(context)
        val actions = mutableListOf<PluginActionRequest>()
        val logs = mutableListOf<String>()

        val transportBridge = PythonTransportBridge { requestJson ->
            val request = PluginJson.parseRequest(requestJson)
            actions += request
            onAction(request).toString()
        }
        val logBridge = PythonLogBridge { message ->
            logs += message
            onLog(message)
        }

        val raw = Python.getInstance()
            .getModule(HOST_MODULE)
            .callAttr("run", moduleName, options.toString(), transportBridge, logBridge)
            .toString()
        val element = PluginJson.json.parseToJsonElement(raw)
        val result: JsonElement? = if (element is JsonNull) null else element
        return PluginRunOutcome(result = result, actions = actions, logs = logs)
    }
}
