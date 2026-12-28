package dev.armbat

import android.content.Context
import java.io.File

/**
 * Kinds of records left out of the log. The native writer reads the file when a
 * process starts, so a change applies from the next launch. Warnings and errors
 * are always written.
 */
object LogFilter {
    val CATEGORIES = listOf(
        "gfx" to R.string.log_category_graphics,
        "jni" to R.string.log_category_jni,
        "fs" to R.string.log_category_files,
        "audio" to R.string.log_category_audio,
        "linker" to R.string.log_category_linker,
    )

    // Beside the log itself, where the native writer looks.
    private fun files(context: Context) = listOf(
        File(GuestStorage.root(), "logs-test/muted"),
        File(context.filesDir, "logs-test/muted"),
    )

    fun muted(context: Context): Set<String> =
        files(context).firstOrNull { it.isFile }?.readText()
            ?.split(' ')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

    fun set(context: Context, muted: Set<String>) {
        for (file in files(context)) {
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(muted.joinToString(" "))
            }
        }
    }
}
