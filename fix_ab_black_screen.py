from pathlib import Path

gn_path = Path("app/src/main/java/dev/armbat/GuestNatives.kt")
gn = gn_path.read_text(encoding="utf-8")

old_gn_wc = """    /** The surface exists: the archive's ANativeActivity gets its window. */
    external fun windowCreated(surface: Surface?)"""

new_gn_wc = """    /** True once an ANativeActivity window has been created in this session. */
    @Volatile
    var nativeWindowOpened: Boolean = false

    /** The surface exists: the archive's ANativeActivity gets its window. */
    fun onWindowCreated(surface: Surface?) {
        nativeWindowOpened = true
        windowCreated(surface)
    }

    /** The surface exists: the archive's ANativeActivity gets its window. */
    external fun windowCreated(surface: Surface?)"""

assert gn.count(old_gn_wc) == 1, f"gn wc count={gn.count(old_gn_wc)}"
gn = gn.replace(old_gn_wc, new_gn_wc, 1)
gn_path.write_text(gn, encoding="utf-8")

# Redirect callers of GuestNatives.windowCreated( to GuestNatives.onWindowCreated(
for kt in Path("app/src/main/java/dev/armbat").glob("*.kt"):
    if kt == gn_path:
        continue
    text = kt.read_text(encoding="utf-8")
    if "GuestNatives.windowCreated(" in text:
        kt.write_text(text.replace("GuestNatives.windowCreated(", "GuestNatives.onWindowCreated("), encoding="utf-8")
        print(f"Updated caller in {kt.name}")

gl_path = Path("app/src/main/java/dev/armbat/GuestLauncher.kt")
gl = gl_path.read_text(encoding="utf-8")

old_focus = """        if (hasFocus && !GuestNatives.hasWindow()) {
            hosted.frame.recreateGuestSurface()
        }"""

new_focus = """        if (hasFocus && GuestNatives.nativeWindowOpened && !GuestNatives.hasWindow()) {
            hosted.frame.recreateGuestSurface()
        }"""

assert gl.count(old_focus) == 1, f"old_focus count={gl.count(old_focus)}"
gl = gl.replace(old_focus, new_focus, 1)

old_reset = "this.session = null"
assert gl.count(old_reset) == 1, f"old_reset count={gl.count(old_reset)}"
gl = gl.replace(old_reset, "GuestNatives.nativeWindowOpened = false\n        this.session = null", 1)

gl_path.write_text(gl, encoding="utf-8")
print("Patched GuestNatives.kt and GuestLauncher.kt successfully!")
