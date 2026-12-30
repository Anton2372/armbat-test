from pathlib import Path

p = Path("runtime/src/jni/jni_bridge.cpp")
src = p.read_text(encoding="utf-8")

# 1. Active mirror refresh in DirectBufferAddress (GlobalRef keeps host mapping alive)
old_dba = """            if (!mirror.handed_out) {
                const std::size_t java_owned = JavaOwned(mirror);
                mirror.handed_out = true;
                mirror.written = 0;
                ++mirror_pending;
                if (const ForeignCopy copied =
                        CopyForeign(arena.Ptr(mirror.guest), host, java_owned, true);
                    copied.moved < java_owned) {
                    NoteRefreshShort(mirror, copied.moved, java_owned);
                }
            }"""

new_dba = """            if (!mirror.handed_out) {
                const std::size_t java_owned = JavaOwned(mirror);
                mirror.handed_out = true;
                mirror.written = 0;
                ++mirror_pending;
                if (java_owned > 0) {
                    std::memcpy(arena.Ptr(mirror.guest), host, java_owned);
                }
            }"""

assert src.count(old_dba) == 1, f"old_dba count={src.count(old_dba)}"
src = src.replace(old_dba, new_dba, 1)

# 2. Active mirror reuse in DirectBufferAddress (kept GlobalRef is alive)
old_reuse = """            const std::size_t moved =
                CopyForeign(arena.Ptr(spent->guest), host,
                            static_cast<std::size_t>(bytes_needed), true).moved;
            if (moved < spent->block) {
                // Clear the unfilled part and the block's tail so no bytes
                // from the old buffer remain readable through a stale address.
                std::memset(arena.Ptr(spent->guest) + moved, 0,
                            static_cast<std::size_t>(spent->block) - moved);
            }"""

new_reuse = """            const auto moved = static_cast<std::size_t>(bytes_needed);
            if (moved > 0) {
                std::memcpy(arena.Ptr(spent->guest), host, moved);
            }
            if (moved < spent->block) {
                // Clear the unfilled part and the block's tail so no bytes
                // from the old buffer remain readable through a stale address.
                std::memset(arena.Ptr(spent->guest) + moved, 0,
                            static_cast<std::size_t>(spent->block) - moved);
            }"""

assert src.count(old_reuse) == 1, f"old_reuse count={src.count(old_reuse)}"
src = src.replace(old_reuse, new_reuse, 1)

# 3. Initial mirror creation in DirectBufferAddress (kept GlobalRef is alive)
old_init = """        const std::size_t moved =
            CopyForeign(arena.Ptr(guest), host, static_cast<std::size_t>(bytes_needed), true)
                .moved;
        if (moved < bytes_needed) {
            // Fresh pages are already zero past this; the first refresh retries it.
            std::memset(arena.Ptr(guest) + moved, 0,
                        static_cast<std::size_t>(bytes_needed) - moved);
        }"""

new_init = """        const auto moved = static_cast<std::size_t>(bytes_needed);
        if (moved > 0) {
            std::memcpy(arena.Ptr(guest), host, moved);
        }"""

assert src.count(old_init) == 1, f"old_init count={src.count(old_init)}"
src = src.replace(old_init, new_init, 1)

# 4. RefreshDirectBuffers on JNI boundary (active mirrors hold GlobalRef)
old_ref = """            const std::size_t java_owned = JavaOwned(mirror);
            if (const ForeignCopy copied =
                    CopyForeign(arena.Ptr(mirror.guest), mirror.host, java_owned, true);
                copied.moved < java_owned) {
                NoteRefreshShort(mirror, copied.moved, java_owned);
            }"""

new_ref = """            const std::size_t java_owned = JavaOwned(mirror);
            if (java_owned > 0) {
                std::memcpy(arena.Ptr(mirror.guest), mirror.host, java_owned);
            }"""

assert src.count(old_ref) == 1, f"old_ref count={src.count(old_ref)}"
src = src.replace(old_ref, new_ref, 1)

p.write_text(src, encoding="utf-8")
print("Patched jni_bridge.cpp to use memcpy for pinned direct buffer mirrors!")
