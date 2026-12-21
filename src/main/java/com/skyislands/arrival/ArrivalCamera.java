package com.skyislands.arrival;

import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nonnull;

/**
 * Third-person camera for the arrival ride.
 *
 * <p>HOOK, does nothing yet: nothing in this mod controls a player's camera, so there's no confirmed
 * server API to call. To check on Thursday with the real server jar: a server camera setting or packet
 * (names like ServerCameraSettings / SetServerCamera), camera distance / rotation, fade and letterbox.
 * Once confirmed, switch the player to third person here (and back in {@link #restore}). Until then the
 * ride shows a hint to press the camera-view key instead.
 */
public final class ArrivalCamera {

    private ArrivalCamera() {
    }

    /**
     * Puts the player's camera behind them for the ride. TODO(Thursday): no API yet, returns false.
     *
     * @return true if the camera was switched (then the ride skips the "press the camera key" hint)
     */
    public static boolean tryThirdPerson(@Nonnull PlayerRef player) {
        return false;
    }

    /** Gives the player their own camera back. TODO(Thursday): nothing to undo until tryThirdPerson works. */
    public static void restore(@Nonnull PlayerRef player) {
        // nothing switched yet
    }
}
