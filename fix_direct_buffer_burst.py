from pathlib import Path

p = Path("runtime/src/jni/jni_bridge.cpp")
src = p.read_text(encoding="utf-8")

old_block = """        const jlong capacity = remembered.capacity;
        const std::uint64_t bytes_needed = remembered.bytes;
        static std::atomic<int> big{0};
        if (bytes_needed >= 65536 && big.fetch_add(1, std::memory_order_relaxed) < 8) {
            ARMBAT_LOG_INFO("Armbat", "jni: direct buffer mirror %llu bytes",
                            static_cast<unsigned long long>(bytes_needed));
        }
        const std::uintptr_t thread = MirrorThread();
        const std::lock_guard lock(mirrors_mutex);
        for (DirectMirror& mirror : mirrors) {
            if (mirror.host != host || mirror.capacity != bytes_needed || mirror.owner != thread) {
                continue;
            }
            // One the last boundary could not finish writing back is still
            // handed out, and its undelivered bytes are the guest's.
            const std::size_t java_owned = JavaOwned(mirror);
            mirror.handed_out = true;
            mirror.written = 0;
            ++mirror_pending;
            if (const ForeignCopy copied =
                    CopyForeign(arena.Ptr(mirror.guest), host, java_owned, true);
                copied.moved < java_owned) {
                NoteRefreshShort(mirror, copied.moved, java_owned);
            }
            mirror_owned = true;
            return mirror.guest;
        }"""

new_block = """        const std::uint64_t bytes_needed = remembered.bytes;
        static std::atomic<int> big{0};
        if (bytes_needed >= 65536 && big.fetch_add(1, std::memory_order_relaxed) < 8) {
            ARMBAT_LOG_INFO("Armbat", "jni: direct buffer mirror %llu bytes",
                            static_cast<unsigned long long>(bytes_needed));
        }
        const std::uintptr_t thread = MirrorThread();
        const std::lock_guard lock(mirrors_mutex);
        for (DirectMirror& mirror : mirrors) {
            if (mirror.host != host || mirror.capacity != bytes_needed || mirror.owner != thread) {
                continue;
            }
            // Skip redundant host->guest copies when this mirror is already
            // handed out on the current native turn (Java has not run since
            // the previous GetDirectBufferAddress call).
            if (!mirror.handed_out) {
                const std::size_t java_owned = JavaOwned(mirror);
                mirror.handed_out = true;
                mirror.written = 0;
                ++mirror_pending;
                if (const ForeignCopy copied =
                        CopyForeign(arena.Ptr(mirror.guest), host, java_owned, true);
                    copied.moved < java_owned) {
                    NoteRefreshShort(mirror, copied.moved, java_owned);
                }
            }
            mirror_owned = true;
            return mirror.guest;
        }"""

assert src.count(old_block) == 1, f"old_block count={src.count(old_block)}"
src = src.replace(old_block, new_block, 1)
p.write_text(src, encoding="utf-8")
print("Patched DirectBufferAddress in jni_bridge.cpp successfully!")
