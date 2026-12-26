package dev.animeshvarma.aetherion.scripts

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Thin Chaquopy entry point for app-hosted Aetherion scripts.
 *
 * All methods call into Python synchronously; callers must run them on a
 * background dispatcher/executor, never the main thread.
 */
object ScriptRuntime {
    const val HOST_MODULE = "aetherion_host"

    @Synchronized
    private fun ensureStarted(context: Context) {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
    }

    fun loadUi(context: Context, moduleName: String): ScriptUiSchema {
        ensureStarted(context)
        val raw = Python.getInstance()
            .getModule(HOST_MODULE)
            .callAttr("build_ui", moduleName)
            .toString()
        return ScriptJson.parseUiSchema(raw)
    }

    fun runScript(
        context: Context,
        moduleName: String,
        options: JsonObject,
        onAction: (ScriptActionRequest) -> JsonObject,
        onLog: (String) -> Unit = {}
    ): ScriptRunOutcome {
        ensureStarted(context)
        val actions = mutableListOf<ScriptActionRequest>()
        val logs = mutableListOf<String>()

        val transportBridge = PythonTransportBridge { requestJson ->
            val request = ScriptJson.parseRequest(requestJson)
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
        val element = ScriptJson.json.parseToJsonElement(raw)
        val result: JsonElement? = if (element is JsonNull) null else element
        return ScriptRunOutcome(result = result, actions = actions, logs = logs)
    }
}
