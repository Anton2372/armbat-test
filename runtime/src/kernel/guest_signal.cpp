#include "armbat/guest_signal.h"

#include <signal.h>
#include <sys/syscall.h>
#include <unistd.h>

#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <vector>

#include <android/log.h>

#include "armbat/log.h"

#include "armbat/a32_machine.h"
#include "armbat/guest_arena.h"
#include "armbat/guest_container.h"
#include "armbat/guest_modules.h"
#include "armbat/guest_pthread.h"
#include "armbat/guest_timer.h"
#include "armbat/trace.h"

namespace armbat {
namespace {

// A signal frame per thread. The page sits between the page the platform lended
// contexts use (0x00d00000) and the HLE stub region, which nothing else claims.
constexpr std::uint32_t kFrameBase = 0x00d80000;
constexpr std::uint32_t kFrameSlotSize = 0x800;
// A frame is taken per *delivery*, not per thread. A guest handler is guest
// code, so it reaches the safe point, and a pending signal -- a collector's
// suspend -- is delivered on top of it; the second delivery would memset the
// frame the first handler is still reading. That is not hypothetical: a fault
// handler that ran while a zeroed suspend frame landed on its slot resumed at
// pc=0 with every register and cpsr zeroed, which reads as a crash somewhere
// else entirely. One frame per live delivery removes the overlap whatever shape
// it takes, and a thread that exits can never leave a frame owned.
constexpr std::uint32_t kFrameSlots = A32Machine::Config::kProcessorLimit;
constexpr std::uint32_t kFrameWords = (kFrameSlots + 63) / 64;
constexpr std::uint32_t kFrameRegionEnd = 0x00e00000;  // HLE stubs start here
static_assert(kFrameBase + kFrameSlots * kFrameSlotSize <= kFrameRegionEnd,
              "signal frames must end before the HLE stub region");
constexpr std::uint32_t kUcontextOffset = 0x100;
constexpr std::uint32_t kUcontextSize = 0x400;

// The host signal that breaks a guest thread out of a blocking syscall. It has
// to be one the platform does not use for anything else and whose handler may
// return: SIGUSR2 is free on Android, SIGSEGV belongs to the JIT's fault path.
constexpr int kWakeupSignal = SIGUSR2;

constexpr std::uint32_t kSaSiginfo = 0x00000004u;
// SA_RESTART: the kernel restarts a slow syscall the handler interrupted instead
// of failing it with EINTR. It decides whether a parked wait may be ended.
constexpr std::uint32_t kSaRestart = 0x10000000u;
// SA_NODEFER: the handler runs with its own signal still deliverable. Without
// it a device blocks the signal being handled for the lifetime of the handler.
constexpr std::uint32_t kSaNodefer = 0x40000000u;
constexpr std::uint32_t kSigDfl = 0;
constexpr std::uint32_t kSigIgn = 1;
// sa_mask: signals the handler blocks while it runs. libmono's Boehm suspend
// handler is installed with every signal in it, which is what keeps the restart
// signal queued instead of running it inside the suspend handler.
using Action = GuestSignalAction;

GuestArena* g_arena = nullptr;
std::mutex g_actions_mutex;
Action g_actions[65];
std::atomic<bool> g_ready{false};

void WakeupHandler(int) {
    // The syscall that was interrupted returns EINTR by itself. The guest signal
    // handler runs later, on the guest thread, at a safe point.
}

// The ARM32 siginfo_t and ucontext_t the guest's own C library and its runtime
// read. sigcontext is the kernel's, unchanged since ARMv7: three bookkeeping
// words, then r0-r10, fp, ip, sp, lr, pc, cpsr and the address that faulted.
// ucontext keeps it at 0x14, after the flags, the link and the stack.
constexpr std::uint32_t kUcMcontext = 0x14;
// siginfo_t: si_signo, si_errno, si_code, then the union; SIGSEGV fills
// _sigfault with the address that faulted.
constexpr std::uint32_t kSiSegv = 11;
constexpr std::uint32_t kSegvMaperr = 1;  // the page is not mapped at all
constexpr std::uint32_t kSegvAccerr = 2;  // the page exists, the access does not
constexpr std::uint32_t kThumbCpsr = 0x20;

// The restorer runs `mov r7, #__NR_rt_sigreturn; svc #0` from the trap page,
// whose first word is the halt instruction. A handler that returns normally
// lands here; one that siglongjmp()s abandons the stack frame below.
constexpr std::uint32_t kSignalRestorer = 0x00f00100;
constexpr std::uint32_t kSyncFrameSize = 0x520;
constexpr std::uint32_t kSyncSavedMaskOffset = 0x500;
constexpr std::uint32_t kSyncMagicOffset = 0x508;
constexpr std::uint32_t kSyncMagic = 0x53494752u;  // "SIGR"
// The pc this frame was built for, next to the magic. The restore path
// compares it with the uc_mcontext.arm_pc the handler left behind: equal means
// the handler returned to the faulting instruction, which is the only shape of
// a fault loop. A handler that rewrote arm_pc moved the thread elsewhere.
constexpr std::uint32_t kSyncFaultPcOffset = 0x50c;
constexpr std::uint32_t kHandlerStackSlack = 256;

// Set by RestoreGuestSynchronousSignal when the last rt_sigreturn of a
// synchronous frame restored the very pc that faulted: the handler finished
// without moving execution off the faulting instruction, so a fault there
// repeats. Only those repeats are a loop worth stopping. Mono turns a null
// check into a NullReferenceException by rewriting uc_mcontext.arm_pc to the
// catch clause and returns through rt_sigreturn as well, and a game can throw
// and catch that same exception many times a second for as long as it plays
// (LEGO Speedorz does, in its GUI loop), so a watchdog that counts every fault
// at one pc stops healthy runs after ~22 s.
thread_local bool g_sync_returned_to_fault = false;

std::atomic<std::uint64_t> g_frame_used[kFrameWords];

// Zero when every frame is in flight, which the caller reports instead of
// writing somewhere it does not own.
std::uint32_t AcquireFrame() {
    for (std::uint32_t word = 0; word < kFrameWords; ++word) {
        std::uint64_t current = g_frame_used[word].load(std::memory_order_relaxed);
        for (;;) {
            if (current == ~std::uint64_t{0}) {
                break;  // full: try the next word
            }
            const std::uint32_t bit = static_cast<std::uint32_t>(__builtin_ctzll(~current));
            if (g_frame_used[word].compare_exchange_weak(current, current | (1ull << bit),
                                                         std::memory_order_acq_rel,
                                                         std::memory_order_relaxed)) {
                return kFrameBase + (word * 64 + bit) * kFrameSlotSize;
            }
            // `current` now holds the value the exchange lost to; retry with it.
        }
    }
    return 0;
}

void ReleaseFrame(std::uint32_t frame) {
    const std::uint32_t slot = (frame - kFrameBase) / kFrameSlotSize;
    g_frame_used[slot / 64].fetch_and(~(1ull << (slot % 64)), std::memory_order_release);
}

// The register file of the thread the signal interrupted, in the layout of the
// kernel's struct sigcontext. Written for a fault and for an asynchronous
// signal alike: a handler that reads the stack pointer -- a collector's suspend
// handler does -- has to find a real one, not zero.
void WriteSigcontext(GuestArena& arena, std::uint32_t ucontext,
                     const std::uint32_t registers[16], std::uint32_t cpsr,
                     std::uint32_t fault_address) {
    std::uint32_t* const context =
        reinterpret_cast<std::uint32_t*>(arena.Ptr(ucontext + kUcMcontext));
    for (std::uint32_t index = 0; index <= 10; ++index) {
        context[3 + index] = registers[index];
    }
    context[14] = registers[11];
    context[15] = registers[12];
    context[16] = registers[13];
    context[17] = registers[14];
    context[18] = registers[15];
    context[19] = cpsr;
    context[20] = fault_address;
}

}  // namespace

void InitGuestSignals(GuestArena& arena) {
    g_arena = &arena;
    if (!arena.IsMapped(kFrameBase, kFrameSlots * kFrameSlotSize) &&
        !arena.Map(kFrameBase, kFrameSlots * kFrameSlotSize)) {
        ARMBAT_LOG_ERROR("Armbat",
                            "signals: cannot map the signal frame page");
        return;
    }
    if (!arena.IsWritable(kSignalRestorer, 8)) {
        ARMBAT_LOG_ERROR("Armbat", "signals: cannot write the signal restorer");
        return;
    }
    const std::uint32_t restorer[2] = {
        0xE3A070ADu,  // mov r7, #173
        0xEF000000u,  // svc #0
    };
    std::memcpy(arena.Ptr(kSignalRestorer), restorer, sizeof(restorer));

    struct sigaction action {};
    action.sa_handler = WakeupHandler;
    sigemptyset(&action.sa_mask);
    // No SA_RESTART: a guest thread parked in a syscall must wake up with EINTR
    // so it can reach the safe point that runs the handler.
    action.sa_flags = 0;
    if (::sigaction(kWakeupSignal, &action, nullptr) != 0) {
        ARMBAT_LOG_ERROR("Armbat",
                            "signals: cannot install the wakeup handler");
        return;
    }
    UnblockGuestSignalWakeup();
    g_ready.store(true, std::memory_order_release);
}

void UnblockGuestSignalWakeup() {
    sigset_t set;
    sigemptyset(&set);
    sigaddset(&set, kWakeupSignal);
    ::pthread_sigmask(SIG_UNBLOCK, &set, nullptr);
}

void SetGuestSignalAction(int signal, std::uint32_t handler, std::uint32_t flags,
                          std::uint32_t restorer, std::uint64_t mask) {
    if (signal <= 0 || signal >= 65) {
        return;
    }
    // A guest that installs a handler for a signal expects that signal to reach
    // its own code; one line per signal at boot names them, which is the
    // difference between "the runtime took the fault" and "nobody was there",
    // and it is the only way a stop-the-world signal becomes visible at all.
    if (handler != kSigDfl && handler != kSigIgn) {
        static std::atomic<std::uint64_t> reported{0};
        const std::uint64_t bit = 1ull << (signal - 1);
        if ((reported.fetch_or(bit, std::memory_order_relaxed) & bit) == 0) {
            if (signal == kSiSegv) {
                ARMBAT_LOG_INFO("Armbat", "signals: SIGSEGV handler at 0x%08x flags=0x%x",
                                handler, flags);
            } else {
                ARMBAT_LOG_INFO("Armbat", "signals: handler %d at 0x%08x flags=0x%x", signal,
                                handler, flags);
            }
        }
    }
    const std::lock_guard lock(g_actions_mutex);
    g_actions[signal].handler = handler;
    g_actions[signal].flags = flags;
    g_actions[signal].restorer = restorer;
    g_actions[signal].mask = mask;
}

GuestSignalAction GetGuestSignalAction(int signal) {
    if (signal <= 0 || signal >= 65) {
        return {};
    }
    const std::lock_guard lock(g_actions_mutex);
    return g_actions[signal];
}

bool HasGuestSignalHandler(int signal) {
    if (signal <= 0 || signal >= 65) {
        return false;
    }
    const std::lock_guard lock(g_actions_mutex);
    return g_actions[signal].handler != kSigDfl && g_actions[signal].handler != kSigIgn;
}

// Whether every signal in `deliverable` was installed with SA_RESTART, i.e.
// whether Linux would run the handler and then restart the wait instead of
// handing the guest an EINTR. A wait that answers EINTR to a restarted call
// invents a wakeup the guest never got on a device.
bool GuestSignalsRestart(std::uint64_t deliverable) {
    const std::lock_guard lock(g_actions_mutex);
    for (int signal = 1; signal < 65 && deliverable != 0; ++signal) {
        if ((deliverable & (1ull << (signal - 1))) == 0) {
            continue;
        }
        if ((g_actions[signal].flags & kSaRestart) == 0) {
            return false;
        }
    }
    return true;
}

std::array<std::uint32_t, 32> GuestSiginfo(const GuestSignalInfo& signal) {
    // siginfo_t on ARM32: int si_signo, si_errno, si_code, then the union.
    return {signal.signal, 0,           static_cast<std::uint32_t>(signal.code),
            signal.timer,  signal.overrun, signal.value};
}

bool SendGuestSignal(std::uint32_t tid, const GuestSignalInfo& signal) {
    // A guest thread running on a borrowed context carries the lender's
    // identity: bionic answers pthread_self() with the lender's pthread, and the
    // tid cached in it is what raise(), pthread_kill() and a collector's
    // stop-the-world address. RouteGuestSignal sends it to the borrower while
    // that platform thread is inside guest code and to the parked lender while
    // it is back in host/Java code.
    const std::uint32_t target = RouteGuestSignal(tid, signal);
    if (target == 0) {
        return false;
    }
    // A thread blocked in a syscall has no instruction stream to interrupt: the
    // host signal makes that syscall fail with EINTR, and the guest's retry runs
    // through an SVC, which is the safe point where its handler is delivered.
    return ::syscall(__NR_tgkill, ::getpid(), static_cast<int>(target), kWakeupSignal) == 0;
}

int DeliverGuestSignals(A32Machine& machine) {
    if (!g_ready.load(std::memory_order_acquire) || g_arena == nullptr) {
        return 0;
    }
    for (;;) {
        const GuestSignalInfo taken = TakeGuestSignalForDelivery(machine);
        const std::uint32_t signal = taken.signal;
        if (signal == 0) {
            return 0;
        }
        Action action;
        {
            const std::lock_guard lock(g_actions_mutex);
            action = g_actions[signal];
        }
        if (action.handler == kSigDfl || action.handler == kSigIgn) {
            // A signal that had a handler when it was sent does not end the
            // process: the container can deliver it later than a device would,
            // after the guest took the handler away.
            FinishGuestSignalDelivery(machine);
            if (action.handler == kSigDfl && taken.ends_process) {
                return static_cast<int>(signal);
            }
            continue;
        }

        const std::uint32_t frame = AcquireFrame();
        if (frame == 0) {
            // Every frame is with a handler that is still running. Leaving the
            // signal pending offers it again at the next safe point.
            machine.RequestSignal(taken);
            FinishGuestSignalDelivery(machine);
            return 0;
        }
        NoteGuestTimerSignal(taken);
        const auto info = GuestSiginfo(taken);
        std::memcpy(g_arena->Ptr(frame), info.data(), sizeof(info));
        // The handler gets the context the thread was interrupted with. It used
        // to be zeroed: a handler that only read si_signo was fine, and a
        // collector's suspend handler -- which walks the stack the context names
        // -- was not.
        std::memset(g_arena->Ptr(frame + kUcontextOffset), 0, kUcontextSize);
        std::uint32_t registers[16] = {};
        for (std::uint32_t index = 0; index < 16; ++index) {
            registers[index] = machine.Reg(index);
        }
        WriteSigcontext(*g_arena, frame + kUcontextOffset, registers, machine.Cpsr(), 0);

        std::vector<std::uint32_t> arguments{signal};
        if ((action.flags & kSaSiginfo) != 0) {
            arguments.push_back(frame);
            arguments.push_back(frame + kUcontextOffset);
        }
        // A device runs a handler with the thread's own mask, the action's
        // sa_mask and (unless SA_NODEFER) the signal being handled all blocked,
        // and restores the previous mask when the handler returns. That is the
        // whole stop-the-world protocol: a suspend handler is installed with
        // sa_mask = everything, so the resume signal stays queued until the
        // handler itself drops into sigsuspend with a mask that lets it through.
        const std::uint64_t previous = machine.BlockedSignals();
        std::uint64_t during = previous | action.mask;
        if ((action.flags & kSaNodefer) == 0) {
            during |= 1ull << (signal - 1);
        }
        machine.SetBlockedSignals(during);
        machine.CallNestedPreservingRegisters(action.handler, arguments);
        machine.SetBlockedSignals(previous);
        ReleaseFrame(frame);
        FinishGuestSignalDelivery(machine);
    }
}

bool DeliverGuestFault(A32Machine& machine, std::uint32_t address) {
    // Data faults, like SIGILL from ExceptionRaised, are synchronous signals:
    // deliver them on the interrupted outer JIT context with a Linux-style
    // frame on the guest stack and resume through rt_sigreturn. The old nested
    // Jit delivery (CallNestedPreservingRegisters) ran Mono's SIGSEGV handler on
    // a second Jit with zeroed r3-r12 and a synthetic return trap: context and
    // non-local exits did not survive the way a real signal return expects, and
    // Mono returned to the faulting instruction instead of its catch clause.
    ARMBAT_ZONE("guest.fault");
    if (!g_ready.load(std::memory_order_acquire) || g_arena == nullptr) {
        return false;
    }
    if ((machine.BlockedSignals() & (1ull << (kSiSegv - 1))) != 0) {
        // A synchronous SIGSEGV arriving while SIGSEGV is already blocked is
        // not handed to the handler again on a device either; the caller
        // reports the original memory fault.
        return false;
    }

    // Watchdog against a guest that never gets past a fault. Only a handler
    // that returns to the faulting instruction leaves the thread stuck, so only
    // deliveries whose rt_sigreturn restored the faulting pc count. A runtime
    // that turns faults into exceptions rewrites uc_mcontext.arm_pc and
    // resumes at its catch clause, and the same null check can then run -- and
    // be caught -- many times a second for as long as the game plays; there is
    // deliberately no cap on that. Counting those instead used to stop healthy
    // runs: Speedorz throws one caught NullReferenceException ~190 times per
    // second through its GUI loop, which exhausted a 4096 counter in 22 s of
    // shop screens.
    static constexpr int kRetryLimit = 4096;
    static thread_local std::uint32_t retry_pc = 0;
    static thread_local std::uint32_t retry_lr = 0;
    static thread_local int retries = 0;
    static thread_local bool reported_return = false;

    const std::uint32_t fault_pc = machine.Reg(15);
    const std::uint32_t fault_lr = machine.Reg(14);
    const bool returned_to_fault = g_sync_returned_to_fault;
    g_sync_returned_to_fault = false;
    if (retry_pc == fault_pc && retry_lr == fault_lr) {
        if (returned_to_fault) {
            if (!reported_return) {
                reported_return = true;
                ARMBAT_LOG_WARN("Armbat",
                                "fault: handler at 0x%08x returned to the faulting "
                                "instruction pc=0x%08x lr=0x%08x",
                                GetGuestSignalAction(kSiSegv).handler, fault_pc, fault_lr);
            }
            if (++retries > kRetryLimit) {
                ARMBAT_LOG_ERROR("Armbat",
                                 "fault: 0x%08x faulted %d times from 0x%08x and every handler "
                                 "returned to it; stopping the run",
                                 retry_pc, retries, retry_lr);
                return false;
            }
        } else {
            // The handler unwound this fault elsewhere: the next fault at this
            // pc is a fresh null check, not another turn of a loop.
            retries = 0;
        }
    } else {
        retry_pc = fault_pc;
        retry_lr = fault_lr;
        retries = 0;
    }

    static thread_local bool logged = false;
    if (!logged) {
        logged = true;
        ARMBAT_LOG_INFO("Armbat",
                        "fault: sigsegv at 0x%08x taken by the guest, handler=0x%08x "
                        "pc=0x%08x lr=0x%08x sp=0x%08x",
                        address, GetGuestSignalAction(kSiSegv).handler, fault_pc, fault_lr,
                        machine.Reg(13));
    }

    const int code = g_arena->IsMapped(address, 1) ? kSegvAccerr : kSegvMaperr;
    return DeliverGuestSynchronousSignal(machine, kSiSegv, code, fault_pc, address);
}

bool DeliverGuestSynchronousSignal(A32Machine& machine, int signal, int code,
                                   std::uint32_t fault_pc, std::uint32_t fault_address) {
    if (!g_ready.load(std::memory_order_acquire) || g_arena == nullptr) {
        return false;
    }
    const Action action = GetGuestSignalAction(signal);
    if (action.handler == kSigDfl || action.handler == kSigIgn) {
        return false;
    }

    GuestArena& arena = *g_arena;
    std::uint32_t interrupted[16] = {};
    for (std::uint32_t index = 0; index < 16; ++index) {
        interrupted[index] = machine.Reg(index);
    }
    // Dynarmic has already advanced the PC past the faulting instruction when
    // ExceptionRaised reports it; the guest context must point at the
    // instruction itself.
    interrupted[15] = fault_pc;
    const std::uint32_t interrupted_cpsr = machine.Cpsr();
    const std::uint32_t sp = interrupted[13];
    if (sp < kSyncFrameSize + kHandlerStackSlack) {
        return false;
    }
    const std::uint32_t frame = (sp - kSyncFrameSize - kHandlerStackSlack) & ~7u;
    if (!arena.IsWritable(frame - kHandlerStackSlack, kSyncFrameSize + kHandlerStackSlack)) {
        return false;
    }

    // The frame stays on the guest stack. If the handler longjmps, the saved
    // stack pointer abandons it without leaving any runtime bookkeeping behind.
    std::memset(arena.Ptr(frame), 0, kSyncFrameSize);
    auto* const info = reinterpret_cast<std::uint32_t*>(arena.Ptr(frame));
    info[0] = static_cast<std::uint32_t>(signal);
    info[2] = static_cast<std::uint32_t>(code);
    info[3] = fault_address;
    const std::uint32_t ucontext = frame + kUcontextOffset;
    WriteSigcontext(arena, ucontext, interrupted, interrupted_cpsr, fault_address);
    const std::uint64_t previous_mask = machine.BlockedSignals();
    *reinterpret_cast<std::uint64_t*>(arena.Ptr(frame + kSyncSavedMaskOffset)) = previous_mask;
    *reinterpret_cast<std::uint32_t*>(arena.Ptr(frame + kSyncMagicOffset)) = kSyncMagic;
    *reinterpret_cast<std::uint32_t*>(arena.Ptr(frame + kSyncFaultPcOffset)) = fault_pc;
    // A new delivery: until its rt_sigreturn says otherwise, the handler is
    // assumed to move the thread somewhere else (or to abandon the frame
    // through a longjmp), which is progress, not a loop.
    g_sync_returned_to_fault = false;

    std::uint64_t during = previous_mask | action.mask;
    if ((action.flags & kSaNodefer) == 0 && signal >= 1 && signal <= 64) {
        during |= 1ull << (signal - 1);
    }
    machine.SetBlockedSignals(during);

    for (std::uint32_t index = 0; index < 13; ++index) {
        machine.SetReg(index, interrupted[index]);
    }
    machine.SetReg(0, static_cast<std::uint32_t>(signal));
    if ((action.flags & kSaSiginfo) != 0) {
        machine.SetReg(1, frame);
        machine.SetReg(2, ucontext);
    } else {
        machine.SetReg(1, 0);
        machine.SetReg(2, 0);
    }
    machine.SetReg(13, frame);
    machine.SetReg(14, kSignalRestorer);
    machine.SetReg(15, action.handler & ~1u);
    machine.SetCpsr((interrupted_cpsr & ~kThumbCpsr) |
                    ((action.handler & 1u) != 0 ? kThumbCpsr : 0u));
    return true;
}

bool RestoreGuestSynchronousSignal(A32Machine& machine, std::uint32_t* restored_r0) {
    if (!g_ready.load(std::memory_order_acquire) || g_arena == nullptr) {
        return false;
    }
    GuestArena& arena = *g_arena;
    const std::uint32_t frame = machine.Reg(13);
    if (frame == 0 || !arena.IsWritable(frame, kSyncFrameSize) ||
        *reinterpret_cast<const std::uint32_t*>(arena.Ptr(frame + kSyncMagicOffset)) !=
            kSyncMagic) {
        return false;
    }
    const std::uint32_t ucontext = frame + kUcontextOffset;
    const std::uint32_t* const context =
        reinterpret_cast<const std::uint32_t*>(arena.Ptr(ucontext + kUcMcontext));
    std::uint32_t registers[16] = {};
    for (std::uint32_t index = 0; index <= 10; ++index) {
        registers[index] = context[3 + index];
    }
    registers[11] = context[14];
    registers[12] = context[15];
    registers[13] = context[16];
    registers[14] = context[17];
    registers[15] = context[18];
    std::uint32_t pc = registers[15];
    std::uint32_t cpsr = context[19];
    if ((pc & 1u) != 0) {
        pc &= ~1u;
        cpsr |= kThumbCpsr;
    }
    // The raw arm_pc the handler left, against the pc this frame was built
    // for. Mono's NullReferenceException path rewrites arm_pc to the catch
    // clause; a handler that left it on the faulting instruction came back to
    // it, so the fault there repeats.
    const std::uint32_t frame_fault_pc =
        *reinterpret_cast<const std::uint32_t*>(arena.Ptr(frame + kSyncFaultPcOffset));
    g_sync_returned_to_fault = (registers[15] == frame_fault_pc);
    const std::uint64_t previous_mask =
        *reinterpret_cast<const std::uint64_t*>(arena.Ptr(frame + kSyncSavedMaskOffset));
    *reinterpret_cast<std::uint32_t*>(arena.Ptr(frame + kSyncMagicOffset)) = 0;
    for (std::uint32_t index = 0; index < 15; ++index) {
        machine.SetReg(index, registers[index]);
    }
    machine.SetReg(15, pc);
    machine.SetCpsr(cpsr);
    machine.SetBlockedSignals(previous_mask);
    if (restored_r0 != nullptr) {
        *restored_r0 = registers[0];
    }
    return true;
}

}  // namespace armbat
