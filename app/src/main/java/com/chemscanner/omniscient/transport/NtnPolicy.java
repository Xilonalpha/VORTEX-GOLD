package com.chemscanner.omniscient.transport;

/** A constrained cellular network is only an NTN candidate, not proof of satellite access. */
public final class NtnPolicy {
    private NtnPolicy() {}
    public enum Kind { SATELLITE, CONSTRAINED_CELLULAR, INTERNET, NONE }
    public static Kind classify(boolean internet, boolean satellite, boolean cellular,
                                boolean constraintKnown, boolean constrained, boolean validated) {
        if (!internet) return Kind.NONE;
        if (satellite) return Kind.SATELLITE;
        if (cellular && constraintKnown && constrained) return Kind.CONSTRAINED_CELLULAR;
        if (constraintKnown && constrained) return Kind.NONE;
        return validated ? Kind.INTERNET : Kind.NONE;
    }
    public static boolean allowed(Kind kind, boolean satelliteMode, boolean unmetered,
                                  boolean notRoaming, boolean allowCharged) {
        if (kind == Kind.NONE || (satelliteMode ? kind == Kind.INTERNET : kind != Kind.INTERNET)) return false;
        return (unmetered && notRoaming) || allowCharged;
    }
    public static final int MAX_TEXT = 512;
    public static final long TTL_MS = 24 * 60 * 60 * 1000L;
    public static boolean fresh(long created, long now) { return created > 0 && now >= created && now-created < TTL_MS; }
}
