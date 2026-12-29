package dev.armbat

import android.content.Context
import java.io.File

/**
 * Which archives are paused outright when the window loses the focus (the
 * notification shade, the screenshot toolbar).
 *
 * Kept in files, not preferences: the switch is flipped in the library's
 * process and read in the guest's.
 */
object FocusPause {
    private val ON_BY_DEFAULT = setOf("com.rebuilt.abgo", "com.rovio.angrybirdsgo")

    private fun choice(context: Context, packageName: String) =
        File(File(context.filesDir, "focus-pause"), packageName)

    fun isEnabled(context: Context, packageName: String): Boolean {
        val file = choice(context, packageName)
        return if (file.isFile) file.readText() == "1" else packageName in ON_BY_DEFAULT
    }

    fun setEnabled(context: Context, packageName: String, on: Boolean) {
        val file = choice(context, packageName)
        file.parentFile?.mkdirs()
        file.writeText(if (on) "1" else "0")
    }
}
