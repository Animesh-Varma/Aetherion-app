package dev.animeshvarma.aetherion.plugins

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Regression guard for the app-host Python bridge: discovery and import inspection must be
 * static and must never execute untrusted custom plugin top-level code before consent.
 * Skipped only when no host python3 is available to the unit-test JVM.
 */
class PluginHostStaticDiscoveryTest {

    private fun pythonRoot(): File? = listOf(
        File("src/main/python"),
        File("app/src/main/python"),
        File("../app/src/main/python")
    ).firstOrNull { File(it, "aetherion_host.py").isFile }

    private fun pythonAvailable(): Boolean = runCatching {
        val process = ProcessBuilder("python3", "--version").redirectErrorStream(true).start()
        process.waitFor() == 0
    }.getOrDefault(false)

    @Test
    fun listAndInspectDoNotExecuteCustomPluginTopLevelCode() {
        val root = pythonRoot()
        assumeTrue("No app python source found", root != null)
        assumeTrue("No python3 available for host static test", pythonAvailable())

        val temp = Files.createTempDirectory("aetherion-host-static").toFile()
        try {
            val plugin = File(temp, "side_effect.py")
            plugin.writeText(
                """
                TOP_LEVEL_RAN = 1 / 0
                PLUGIN_PERMISSIONS = {
                    "actions": ["profile.read"],
                    "network_domains": ["WS.Audioscrobbler.com"],
                    "storage": True,
                    "secrets": ["api_key"],
                    "background_work": True,
                    "no_step": True,
                }
                def build_ui():
                    return {"plugin_title": "x", "plugin_description": "", "settings": {}}
                def run(sdk, options, log=None):
                    return {"ok": True}
                """.trimIndent()
            )
            val script = """
                import json, sys
                sys.dont_write_bytecode = True
                import aetherion_host as host
                custom_dir, plugin_path = sys.argv[1], sys.argv[2]
                host.configure(custom_dir)
                listed = json.loads(host.list_plugins())
                inspected = json.loads(host.inspect_plugin_file(plugin_path))
                print(json.dumps({
                    "listed": listed,
                    "inspected": inspected,
                }))
            """.trimIndent()
            val process = ProcessBuilder(
                "python3", "-c", script, temp.absolutePath, plugin.absolutePath
            )
                .redirectErrorStream(true)
                .apply {
                    environment()["PYTHONPATH"] = root!!.absolutePath
                    environment()["PYTHONDONTWRITEBYTECODE"] = "1"
                }
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("python host failed: $output", process.waitFor() == 0)
            assertTrue("custom module discovered statically", output.contains("custom.side_effect"))
            assertTrue("declared scope parsed", output.contains("\"profile.read\""))
            assertTrue("network host normalized", output.contains("\"ws.audioscrobbler.com\""))
            assertTrue("background permission parsed", output.contains("\"background_work\": true"))
            assertTrue("no_step flag parsed", output.contains("\"no_step\": true"))

            // A .pyc staged file must be rejected for static inspection without executing.
            val pyc = File(temp, "compiled.pyc")
            pyc.writeBytes(byteArrayOf(0x55, 0x0d, 0x0d, 0x0a, 0, 0, 0, 0))
            val inspectPyc = ProcessBuilder(
                "python3", "-c",
                "import json, sys; sys.dont_write_bytecode=True; import aetherion_host as h\n" +
                    "print(json.dumps(json.loads(h.inspect_plugin_file(sys.argv[1]))))\n",
                pyc.absolutePath
            ).redirectErrorStream(true).apply {
                environment()["PYTHONPATH"] = root!!.absolutePath
                environment()["PYTHONDONTWRITEBYTECODE"] = "1"
            }.start()
            val pycOutput = inspectPyc.inputStream.bufferedReader().use { it.readText() }
            assertTrue(pycOutput.contains("\"ok\": false"))
            assertTrue(pycOutput.contains(".py source file"))

            // Unsafe imports/dunders are rejected statically with a clear error message.
            val unsafe = File(temp, "unsafe_plugin.py")
            unsafe.writeText("import os\ndef build_ui():\n    return {}\ndef run(sdk, options, log=None):\n    return {}\n")
            val inspectUnsafe = ProcessBuilder(
                "python3", "-c",
                "import json, sys; sys.dont_write_bytecode=True; import aetherion_host as h\n" +
                    "print(json.dumps(json.loads(h.inspect_plugin_file(sys.argv[1]))))\n",
                unsafe.absolutePath
            ).redirectErrorStream(true).apply {
                environment()["PYTHONPATH"] = root!!.absolutePath
                environment()["PYTHONDONTWRITEBYTECODE"] = "1"
            }.start()
            val unsafeOutput = inspectUnsafe.inputStream.bufferedReader().use { it.readText() }
            assertTrue(unsafeOutput.contains("\"ok\": false"))
            assertTrue(unsafeOutput.contains("import not allowed in plugin sandbox"))
            assertFalse("sandbox error must not reveal absolute paths", unsafeOutput.contains(temp.absolutePath))
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun hostNormalizesExactHostsAndRejectsMalformedDomainsAndScopes() {
        val root = pythonRoot()
        assumeTrue("No app python source found", root != null)
        assumeTrue("No python3 available for host static test", pythonAvailable())
        val temp = Files.createTempDirectory("aetherion-host-domains").toFile()
        try {
            fun pluginFile(name: String, actions: String, domains: String): File {
                val file = File(temp, name)
                file.writeText(
                    """
                    PLUGIN_PERMISSIONS = {
                        "actions": $actions,
                        "network_domains": $domains,
                        "storage": False,
                        "secrets": [],
                        "background_work": False,
                    }
                    def build_ui():
                        return {"plugin_title": "x", "plugin_description": "", "settings": {}}
                    def run(sdk, options, log=None):
                        return {"ok": True}
                    """.trimIndent()
                )
                return file
            }
            val valid = pluginFile(
                "valid.py",
                """["PROFILE.READ", "profile.read"]""",
                """["API.Example.com", "api.example.com", "lfm.xiffy.nl"]"""
            )
            val invalidFiles = listOf(
                "wildcard.py" to pluginFile(
                    "wildcard.py", """["profile.read"]""", """["*.example.com"]"""
                ),
                "scheme.py" to pluginFile(
                    "scheme.py", """["profile.read"]""", """["https://example.com"]"""
                ),
                "path.py" to pluginFile(
                    "path.py", """["profile.read"]""", """["example.com/path"]"""
                ),
                "port.py" to pluginFile(
                    "port.py", """["profile.read"]""", """["example.com:443"]"""
                ),
                "userinfo.py" to pluginFile(
                    "userinfo.py", """["profile.read"]""", """["user@example.com"]"""
                ),
                "dot.py" to pluginFile(
                    "dot.py", """["profile.read"]""", """["example.com."]"""
                ),
                "empty.py" to pluginFile(
                    "empty.py", """["profile.read"]""", """[""]"""
                ),
                "scope.py" to pluginFile(
                    "scope.py", """["notes.unknown"]""", """[]"""
                )
            )
            val script = """
                import json, sys
                sys.dont_write_bytecode = True
                import aetherion_host as host
                host.configure(sys.argv[1])
                out = {
                    "valid": json.loads(host.inspect_plugin_file(sys.argv[2])),
                    "invalid": [json.loads(host.inspect_plugin_file(p)) for p in sys.argv[3:]],
                }
                print(json.dumps(out))
            """.trimIndent()
            val process = ProcessBuilder(
                listOf("python3", "-c", script, temp.absolutePath, valid.absolutePath) +
                    invalidFiles.map { it.second.absolutePath }
            )
                .redirectErrorStream(true)
                .apply {
                    environment()["PYTHONPATH"] = root!!.absolutePath
                    environment()["PYTHONDONTWRITEBYTECODE"] = "1"
                }
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("python host failed: $output", process.waitFor() == 0)
            assertTrue("valid permissions accepted", output.contains("\"ok\": true"))
            assertTrue("actions normalized/deduped", output.contains("\"actions\": [\"profile.read\"]"))
            assertTrue(
                "domains normalized/deduped",
                output.contains("\"network_domains\": [\"api.example.com\", \"lfm.xiffy.nl\"]")
            )
            invalidFiles.forEach { (name, file) ->
                val escaped = file.absolutePath
                assertFalse("path must not leak for $name", output.contains(escaped))
            }
            val okFalseCount = Regex("\"ok\": false").findAll(output).count()
            assertEquals(invalidFiles.size, okFalseCount)
            assertTrue(output.contains("PLUGIN_PERMISSIONS.network_domains"))
            assertTrue(output.contains("PLUGIN_PERMISSIONS.actions"))
            assertTrue(output.contains("exact hostname") || output.contains("hostname"))
            assertTrue(output.contains("supported permission scope"))
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun hostCachesPluginModuleStateAcrossCallsAndClearsOnForget() {
        val root = pythonRoot()
        assumeTrue("No app python source found", root != null)
        assumeTrue("No python3 available for host static test", pythonAvailable())
        val temp = Files.createTempDirectory("aetherion-host-cache").toFile()
        try {
            val plugin = File(temp, "stateful.py")
            plugin.writeText(
                """
                COUNTER = 0
                PLUGIN_PERMISSIONS = {
                    "actions": [],
                    "network_domains": [],
                    "storage": False,
                    "secrets": [],
                    "background_work": False,
                }
                def build_ui():
                    return {"plugin_title": "Stateful", "plugin_description": "", "settings": {}}
                def run(sdk, options, log=None):
                    global COUNTER
                    COUNTER += 1
                    return {"counter": COUNTER}
                """.trimIndent()
            )
            val script = """
                import json, sys
                sys.dont_write_bytecode = True
                import aetherion_host as host
                host.configure(sys.argv[1])
                host._load_module("custom.stateful")
                m1 = host._load_module("custom.stateful")
                m1.COUNTER = 5
                m2 = host._load_module("custom.stateful")
                before = m2.COUNTER
                host.forget_plugin("custom.stateful")
                m3 = host._load_module("custom.stateful")
                print(json.dumps({"same": m1 is m2, "before": before, "after": m3.COUNTER}))
            """.trimIndent()
            val process = ProcessBuilder("python3", "-c", script, temp.absolutePath)
                .redirectErrorStream(true)
                .apply {
                    environment()["PYTHONPATH"] = root!!.absolutePath
                    environment()["PYTHONDONTWRITEBYTECODE"] = "1"
                }
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("python host failed: $output", process.waitFor() == 0)
            assertTrue(output.contains("\"same\": true"))
            assertTrue(output.contains("\"before\": 5"))
            assertTrue(output.contains("\"after\": 0"))
        } finally {
            temp.deleteRecursively()
        }
    }
}
