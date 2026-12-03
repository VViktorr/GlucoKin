#pragma once

#include <pthread.h>
#include <signal.h>

namespace libre2_imp {

// NFC's timeout handler uses longjmp, which would bypass a held mutex's destructor.
// Declare the guard before any lock it protects so the lock is released first.
class NfcTimeoutGuard {
    sigset_t previous{};
    bool active;

public:
    static constexpr int signal = SIGUSR2;

    NfcTimeoutGuard() {
        sigset_t blocked;
        sigemptyset(&blocked);
        sigaddset(&blocked, signal);
        active = pthread_sigmask(SIG_BLOCK, &blocked, &previous) == 0;
    }

    explicit operator bool() const { return active; }

    ~NfcTimeoutGuard() {
        if (active) pthread_sigmask(SIG_SETMASK, &previous, nullptr);
    }

    NfcTimeoutGuard(const NfcTimeoutGuard &) = delete;
    NfcTimeoutGuard &operator=(const NfcTimeoutGuard &) = delete;
};

}
