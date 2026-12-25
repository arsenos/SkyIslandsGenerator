package com.skyislands.moderation;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.voice.VoiceModule;

import javax.annotation.Nonnull;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #22, item 10: a chat mute also stops the player's voice. Hytale's voice module has its own mute list
 * ({@code VoiceModule.mutePlayer}, the same as /voice mute, which needs the Admin group). Every mute of
 * {@link ChatFilter} goes through here, so chat and voice stay the same.
 *
 * <p>A timed chat mute lifts the voice mute when its time is up (a timer here). A restart loses the timers:
 * the chat mutes come back from the file, the voice mutes don't (see the report).
 */
final class VoiceMute {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static volatile ScheduledExecutorService timers;

    private VoiceMute() {
    }

    private static synchronized ScheduledExecutorService timers() {
        if (timers == null) {
            timers = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "SkyIslands-VoiceMute");
                t.setDaemon(true);
                return t;
            });
        }
        return timers;
    }

    /** A chat mute of this player: mute the voice too. {@code minutes} &lt;= 0 means until unmuted. */
    static void apply(@Nonnull String uuid, int minutes) {
        UUID id;
        try {
            id = UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            return;
        }
        try {
            VoiceModule voice = VoiceModule.get();
            if (voice == null) return;
            voice.mutePlayer(id);
            if (minutes > 0) {
                timers().schedule(() -> lift(uuid), minutes, TimeUnit.MINUTES);
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not mute the voice of " + uuid);
        }
    }

    /** The chat mute ended or was lifted: the voice may speak again. */
    static void lift(@Nonnull String uuid) {
        UUID id;
        try {
            id = UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            return;
        }
        try {
            VoiceModule voice = VoiceModule.get();
            if (voice != null) voice.unmutePlayer(id);
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not unmute the voice of " + uuid);
        }
    }
}
