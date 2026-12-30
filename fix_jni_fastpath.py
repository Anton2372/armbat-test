#!/usr/bin/env python3
"""Add a thread-local direct-buffer fast path for repeated ByteBuffer lookups.

Unity's menu transitions call GetDirectBufferAddress tens of thousands of times
for the same ByteBuffer. This patch caches the last resolved (jobject, host,
guest) per thread so a hit needs neither GetDirectBufferAddress nor
IsSameObject nor mirrors_mutex, invalidates the cache at JNI boundaries, and
keeps the already-applied memcpy path for active GlobalRef mirrors.

Every anchor is checked to occur exactly once before it is replaced, so a
changed source tree fails loudly instead of patching the wrong place.
"""

from pathlib import Path

ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "runtime" / "src" / "jni" / "jni_bridge.cpp"
MARKER = "struct DirectBufferCache"


def main() -> None:
    src = SOURCE.read_text()
    if MARKER in src:
        print("fix_jni_fastpath.py: already applied")
        return

    # The active GlobalRef mirror path must already use std::memcpy rather
    # than process_vm_readv; fail if that earlier optimization is missing.
    for anchor in (
        "std::memcpy(arena.Ptr(mirror.guest), host, java_owned);",
        "std::memcpy(arena.Ptr(spent->guest), host, moved);",
        "std::memcpy(arena.Ptr(guest), host, moved);",
        "std::memcpy(arena.Ptr(mirror.guest), mirror.host, java_owned);",
    ):
        assert src.count(anchor) == 1, f"active-mirror memcpy anchor missing: {anchor}"

    def replace(old: str, new: str, label: str) -> None:
        nonlocal src
        assert src.count(old) == 1, f"{label}: expected exactly one anchor, got {src.count(old)}"
        src = src.replace(old, new, 1)

    replace(
        """    // Handed out by this thread and not yet written back.
    static inline thread_local std::size_t mirror_pending = 0;
    // Set once this thread creates or adopts a mirror; stale true only costs a scan.
    static inline thread_local bool mirror_owned = false;
""",
        """    // The last direct buffer this thread resolved. Unity asks for the same
    // ByteBuffer address tens of thousands of times while changing scenes;
    // answering here costs no JNI call and no lock. A hit is invalidated at
    // every boundary that can change what Java sees or wrote (FlushDirectBuffers,
    // RefreshDirectBuffers and after a Java call the guest made).
    struct DirectBufferCache {
        jobject buffer = nullptr;
        std::byte* host = nullptr;
        std::uint32_t guest = 0;
    };
    static inline thread_local DirectBufferCache direct_buffer_cache{};
    static void InvalidateDirectBufferCache() {
        direct_buffer_cache.buffer = nullptr;
        direct_buffer_cache.host = nullptr;
        direct_buffer_cache.guest = 0;
    }
    static void CacheDirectBuffer(jobject buffer, std::byte* host, std::uint32_t guest) {
        direct_buffer_cache.buffer = buffer;
        direct_buffer_cache.host = host;
        direct_buffer_cache.guest = guest;
    }
    // Handed out by this thread and not yet written back.
    static inline thread_local std::size_t mirror_pending = 0;
    // Set once this thread creates or adopts a mirror; stale true only costs a scan.
    static inline thread_local bool mirror_owned = false;
""",
        "cache fields",
    )

    replace(
        """    std::uint32_t DirectBufferAddress(JNIEnv* env, jobject buffer) {
        auto* host = static_cast<std::byte*>(env->GetDirectBufferAddress(buffer));
""",
        """    std::uint32_t DirectBufferAddress(JNIEnv* env, jobject buffer) {
        if (buffer != nullptr && direct_buffer_cache.buffer == buffer &&
            direct_buffer_cache.guest != 0) {
            return direct_buffer_cache.guest;
        }
        auto* host = static_cast<std::byte*>(env->GetDirectBufferAddress(buffer));
""",
        "fast path entry",
    )

    replace(
        """        if (bytes >= base && bytes < base + arena.Size()) {
            return static_cast<std::uint32_t>(bytes - base);
        }
""",
        """        if (bytes >= base && bytes < base + arena.Size()) {
            const std::uint32_t guest = static_cast<std::uint32_t>(bytes - base);
            CacheDirectBuffer(buffer, host, guest);
            return guest;
        }
""",
        "arena buffer cache",
    )

    replace(
        """            mirror_owned = true;
            return mirror.guest;
        }
        auto reuse = [&](DirectMirror* spent, jobject held) -> std::uint32_t {
""",
        """            mirror_owned = true;
            CacheDirectBuffer(buffer, host, mirror.guest);
            return mirror.guest;
        }
        auto reuse = [&](DirectMirror* spent, jobject held) -> std::uint32_t {
""",
        "existing mirror cache",
    )

    replace(
        """            ++mirror_pending;
            return spent->guest;
        };
""",
        """            ++mirror_pending;
            CacheDirectBuffer(buffer, host, spent->guest);
            return spent->guest;
        };
""",
        "reused mirror cache",
    )

    replace(
        """        mirror_owned = true;
        ++mirror_pending;
        return guest;
    }
""",
        """        mirror_owned = true;
        ++mirror_pending;
        CacheDirectBuffer(buffer, host, guest);
        return guest;
    }
""",
        "new mirror cache",
    )

    replace(
        """    void FlushDirectBuffers() {
        if (mirror_pending == 0) {
            return;
        }
""",
        """    void FlushDirectBuffers() {
        InvalidateDirectBufferCache();
        if (mirror_pending == 0) {
            return;
        }
""",
        "flush invalidation",
    )

    replace(
        """    void RefreshDirectBuffers() {
        if (mirror_count.load(std::memory_order_acquire) == 0 || !mirror_owned) {
            return;
        }
""",
        """    void RefreshDirectBuffers() {
        InvalidateDirectBufferCache();
        if (mirror_count.load(std::memory_order_acquire) == 0 || !mirror_owned) {
            return;
        }
""",
        "refresh invalidation",
    )

    replace(
        """        if (index < jni_calls.size() && jni_calls[index]) {
            // The guest is about to hand control to Java: what it wrote into a
            // mirrored direct buffer has to be there before Java reads it.
            FlushDirectBuffers();
""",
        """        if (index < jni_calls.size() && jni_calls[index]) {
            // The guest is about to hand control to Java: what it wrote into a
            // mirrored direct buffer has to be there before Java reads it. The
            // two buffer metadata reads touch no bytes, so a long run of them
            // keeps its mirror and its fast-path cache instead of writing the
            // whole buffer back between every call.
            const bool direct_buffer_metadata =
                index == JNI_IDX(GetDirectBufferAddress) ||
                index == JNI_IDX(GetDirectBufferCapacity);
            if (!direct_buffer_metadata) {
                FlushDirectBuffers();
            }
""",
        "skip metadata flush",
    )

    replace(
        """    void InvokeCall(HleCall& call, char result, bool is_static, bool nonvirtual,
                    jobject object, jobject type, jmethodID method, jvalue* args,
                    const char* result_descriptor = nullptr) {
        InvokeCallRaw(call, result, is_static, nonvirtual, object, type, method, args,
                      result_descriptor);
""",
        """    void InvokeCall(HleCall& call, char result, bool is_static, bool nonvirtual,
                    jobject object, jobject type, jmethodID method, jvalue* args,
                    const char* result_descriptor = nullptr) {
        InvokeCallRaw(call, result, is_static, nonvirtual, object, type, method, args,
                      result_descriptor);
        InvalidateDirectBufferCache();
""",
        "java call invalidation",
    )

    SOURCE.write_text(src)
    print("fix_jni_fastpath.py: patched", SOURCE)


if __name__ == "__main__":
    main()
