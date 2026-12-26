package dev.animeshvarma.aetherion.plugins

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Thin Chaquopy entry point for app-hosted Aetherion plugins.
 *
 * All methods call into Python synchronously; callers must run them on a
 * background dispatcher/executor, never the main thread.
 */
object PluginRuntime {
    const val HOST_MODULE = "aetherion_host"

    @Synchronized
    private fun ensureStarted(context: Context) {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
    }

    fun listPlugins(context: Context): List<PluginDescriptor> {
        ensureStarted(context)
        val raw = Python.getInstance()
            .getModule(HOST_MODULE)
            .callAttr("list_plugins")
            .toString()
        return PluginJson.parsePlugins(raw)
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
