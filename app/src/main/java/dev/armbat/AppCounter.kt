package dev.armbat

import android.content.Context
import java.io.File

/**
 * Which counter one archive gets, when it differs from the global choice.
 * Files, not preferences: written by the library's process, read by the guest's.
 */
object AppCounter {
    /** null stands for the global choice. */
    val CHOICES = listOf(null, "off", "simple", "panel", "both")

    /** The archive this guest process runs. */
    @Volatile
    var running: String? = null

    private fun file(context: Context, packageName: String) =
        File(File(context.filesDir, "app-counter"), packageName)

    fun choice(context: Context, packageName: String?): String? {
        val file = file(context, packageName ?: return null)
        return if (file.isFile) file.readText() else null
    }

    fun set(context: Context, packageName: String, choice: String?) {
        val file = file(context, packageName)
        if (choice == null) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        file.writeText(choice)
    }

    fun simple(context: Context): Boolean = when (choice(context, running)) {
        null -> FpsOverlay.isEnabled(context)
        "simple", "both" -> true
        else -> false
    }

    fun panel(context: Context, packageName: String): Set<PerfOverlay.Part> =
        when (choice(context, packageName)) {
            null -> PerfOverlay.shown(context)
            "panel", "both" -> PerfOverlay.Part.entries.filter { PerfOverlay.show(context, it) }.toSet()
            else -> emptySet()
        }
}
