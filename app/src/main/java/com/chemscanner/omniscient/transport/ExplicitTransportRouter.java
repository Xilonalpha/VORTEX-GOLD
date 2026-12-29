package com.chemscanner.omniscient.transport;

/** Pure decision policy. A selected offline/unavailable route must never fall back to LAN.
 * BLE and Wi-Fi Direct are explicit foreground screens, not implicit fallback routes. */
public final class ExplicitTransportRouter {
    public enum Route { LOCAL_MESH, OPTICAL, SATELLITE, ONION, CONFLICT }
    private ExplicitTransportRouter() {}
    public static Route select(boolean optical, boolean satellite, boolean onion) {
        int count = (optical ? 1 : 0) + (satellite ? 1 : 0) + (onion ? 1 : 0);
        if (count > 1) return Route.CONFLICT;
        if (optical) return Route.OPTICAL;
        if (satellite) return Route.SATELLITE;
        if (onion) return Route.ONION;
        return Route.LOCAL_MESH;
    }
    public static boolean mediaAllowed(boolean meshActive, boolean optical, boolean satellite, boolean onion) {
        return meshActive && select(optical, satellite, onion) == Route.LOCAL_MESH;
    }
}
