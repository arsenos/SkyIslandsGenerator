package com.skyislands.social;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.voice.VoiceModule;

import java.util.logging.Level;

/**
 * Pull #22, item 10: Hytale's own nearby voice chat is on for the server. Its default is on too (VoiceModuleConfig,
 * VoiceEnabled = true, 32 blocks, full volume within 4); this makes sure a changed config doesn't turn it off.
 * Each player's own voice setting is theirs (PlayerVoiceSettings: the client's option), not the server's.
 */
public final class VoiceChat {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private VoiceChat() {
    }

    /** From plugin setup. Never throws. */
    public static void turnOn() {
        try {
            VoiceModule voice = VoiceModule.get();
            if (voice == null) {
                LOG.at(Level.WARNING).log("[SkyIslands] Hytale's voice module is not loaded; voice chat is off.");
                return;
            }
            if (!voice.isVoiceEnabled()) {
                voice.setVoiceEnabled(true);
                LOG.at(Level.INFO).log("[SkyIslands] Voice chat was off; turned it on for the server.");
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not check voice chat.");
        }
    }
}
