package com.chemscanner.omniscient.transport;

/** Bounded backoff for Android Wi-Fi P2P BUSY callbacks, not other failures. */
public final class RadioRetry {
    private RadioRetry() {}
    public static long delayMillis(int reason, int busyCode, int attempt) {
        if (reason != busyCode || attempt < 0 || attempt >= 4) return -1;
        return 700L * (attempt + 1);
    }
}
