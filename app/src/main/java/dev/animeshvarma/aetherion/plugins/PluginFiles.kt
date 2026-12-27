package dev.animeshvarma.aetherion.plugins

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.security.MessageDigest

data class StagedPluginImport(
    val moduleName: String,
    val stem: String,
    val extension: String,
    val tempFile: File,
    val hash: String
)

sealed interface PluginPrepareResult {
    data class Staged(val staged: StagedPluginImport) : PluginPrepareResult
    data class Failure(val message: String) : PluginPrepareResult
}

sealed interface PluginImportResult {
    data class Success(val moduleName: String) : PluginImportResult
    data class Failure(val message: String) : PluginImportResult
}

class PluginFiles(private val context: Context) {

    val customDir: File
        get() = File(context.applicationContext.filesDir, CUSTOM_DIR_NAME).also { it.mkdirs() }

    fun stageImport(uri: Uri): PluginPrepareResult {
        val fileName = displayName(uri)
            ?: return PluginPrepareResult.Failure("Could not read that file name.")
        val match = FILE_PATTERN.matchEntire(fileName.trim())
            ?: return PluginPrepareResult.Failure(
                "Choose a .py plugin file whose name uses letters, digits and underscores. " +
                    "Compiled .pyc bundles need a Hub manifest."
            )
        val stem = match.groupValues[1]
        val extension = "py"
        val dir = customDir
        val temp = File(dir, ".staging_$stem.$extension")
        try {
            temp.delete()
            val input = context.contentResolver.openInputStream(uri)
                ?: return PluginPrepareResult.Failure("Could not open that file.")
            input.use { source ->
                temp.outputStream().use { target ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_PLUGIN_BYTES) {
                            temp.delete()
                            return PluginPrepareResult.Failure("Plugin file is too large.")
                        }
                        target.write(buffer, 0, read)
                    }
                }
            }
            if (temp.length() == 0L) {
                temp.delete()
                return PluginPrepareResult.Failure("Plugin file is empty.")
            }
            val hash = sha256(temp.readBytes())
            return PluginPrepareResult.Staged(
                StagedPluginImport(
                    moduleName = CUSTOM_PREFIX + stem,
                    stem = stem,
                    extension = extension,
                    tempFile = temp,
                    hash = hash
                )
            )
        } catch (_: Throwable) {
            temp.delete()
            return PluginPrepareResult.Failure("Could not read that plugin file.")
        }
    }

    fun stageHubBundle(moduleName: String, bytes: ByteArray): PluginPrepareResult {
        if (!moduleName.startsWith(CUSTOM_PREFIX)) {
            return PluginPrepareResult.Failure("Hub plugin module must use the custom namespace.")
        }
        val stem = moduleName.removePrefix(CUSTOM_PREFIX)
        if (!MODULE_NAME_PATTERN.matches(stem)) {
            return PluginPrepareResult.Failure("Hub plugin module name is not allowed.")
        }
        if (bytes.isEmpty() || bytes.size > MAX_PLUGIN_BYTES) {
            return PluginPrepareResult.Failure("Hub plugin bundle was empty or too large.")
        }
        val dir = customDir
        val temp = File(dir, ".staging_$stem.py")
        return try {
            temp.delete()
            temp.writeBytes(bytes)
            val hash = sha256(bytes)
            // Temporary file keeps the .py extension so static inspection can parse it.
            PluginPrepareResult.Staged(
                StagedPluginImport(
                    moduleName = moduleName,
                    stem = stem,
                    extension = "py",
                    tempFile = temp,
                    hash = hash
                )
            )
        } catch (_: Throwable) {
            temp.delete()
            PluginPrepareResult.Failure("Could not stage the Hub plugin file.")
        }
    }

    fun cancelStaged(staged: StagedPluginImport) {
        staged.tempFile.delete()
    }

    private fun clearCompiledCache(stem: String) {
        val cache = File(customDir, "__pycache__")
        if (!cache.isDirectory) return
        cache.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("$stem.") && file.name.endsWith(".pyc")) {
                file.delete()
            }
        }
    }

    fun commitStaged(staged: StagedPluginImport): PluginImportResult {
        val dir = customDir
        return try {
            File(dir, "${staged.stem}.py").delete()
            File(dir, "${staged.stem}.pyc").delete()
            clearCompiledCache(staged.stem)
            val target = File(dir, "${staged.stem}.${staged.extension}")
            if (!staged.tempFile.renameTo(target)) {
                staged.tempFile.delete()
                PluginImportResult.Failure("Could not save the plugin file.")
            } else {
                PluginImportResult.Success(staged.moduleName)
            }
        } catch (_: Throwable) {
            staged.tempFile.delete()
            PluginImportResult.Failure("Could not save the plugin file.")
        }
    }

    fun deleteCustomPlugin(moduleName: String): Boolean {
        if (!moduleName.startsWith(CUSTOM_PREFIX)) return false
        val stem = moduleName.removePrefix(CUSTOM_PREFIX)
        if (!MODULE_NAME_PATTERN.matches(stem)) return false
        val dir = customDir
        val a = File(dir, "$stem.py").delete()
        val b = File(dir, "$stem.pyc").delete()
        clearCompiledCache(stem)
        return a || b
    }

    /** Existing local custom .py module names (for legacy Hub-install update discovery). */
    fun listCustomSourceModules(): List<String> {
        val dir = customDir
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("py", ignoreCase = true) &&
                MODULE_NAME_PATTERN.matches(it.nameWithoutExtension) }
            .map { CUSTOM_PREFIX + it.nameWithoutExtension }
            .sorted()
    }

    fun customFilePath(moduleName: String): File? {
        if (!moduleName.startsWith(CUSTOM_PREFIX)) return null
        val stem = moduleName.removePrefix(CUSTOM_PREFIX)
        if (!MODULE_NAME_PATTERN.matches(stem)) return null
        val dir = customDir
        return File(dir, "$stem.py").takeIf { it.isFile }
            ?: File(dir, "$stem.pyc").takeIf { it.isFile }
    }

    fun customFileHash(moduleName: String): String? {
        val file = customFilePath(moduleName) ?: return null
        return runCatching { sha256(file.readBytes()) }.getOrNull()
    }

    fun customStem(moduleName: String): String =
        moduleName.removePrefix(CUSTOM_PREFIX)

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun displayName(uri: Uri): String? {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val value = cursor.getString(index)
                        if (!value.isNullOrBlank()) return value
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    companion object {
        const val CUSTOM_DIR_NAME = "custom_plugins"
        const val CUSTOM_PREFIX = "custom."
        const val MAX_PLUGIN_BYTES = 2 * 1024 * 1024
        private val FILE_PATTERN = Regex(
            "^([A-Za-z_][A-Za-z0-9_]{0,63})\\.py$",
            RegexOption.IGNORE_CASE
        )
        private val MODULE_NAME_PATTERN = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")
    }
}
