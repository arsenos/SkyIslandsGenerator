package com.skyislands.moderation;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.voice.VoiceModule;

import javax.annotation.Nonnull;
import java.util.Map;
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
 * <p>Pull #22, items 12 and 13: a timer lifts the voice only when no chat mute is still running (a newer or longer
 * mute keeps it muted). After a restart the voice mutes are put back from the saved chat mutes ({@link #restoreAll}).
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
        long until = minutes <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() + minutes * 60_000L;
        applyUntil(uuid, until);
    }

    /** Mutes the voice until {@code until} (epoch millis; Long.MAX_VALUE = until unmuted). */
    static void applyUntil(@Nonnull String uuid, long until) {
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
            if (until != Long.MAX_VALUE) {
                long delay = Math.max(0L, until - System.currentTimeMillis());
                timers().schedule(() -> liftIfEnded(uuid), delay, TimeUnit.MILLISECONDS);
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not mute the voice of " + uuid);
        }
    }

    /** A timer of an earlier mute ends: the voice speaks again only if no chat mute is still running. */
    private static void liftIfEnded(@Nonnull String uuid) {
        if (!ChatFilter.muteActive(uuid)) lift(uuid);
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

    /**
     * After a restart: the voice mutes of the chat mutes saved in muted.json. The voice module may not be ready at
     * start, so this tries again every 10 seconds for up to 2 minutes.
     */
    static void restoreAll() {
        restoreAttempt(12);
    }

    private static void restoreAttempt(int left) {
        try {
            timers().schedule(() -> {
                try {
                    if (VoiceModule.get() != null) {
                        for (Map.Entry<String, Long> e : ChatFilter.activeMutes().entrySet()) {
                            applyUntil(e.getKey(), e.getValue());
                        }
                        LOG.at(Level.INFO).log("[SkyIslands] Voice mutes restored from the chat mutes.");
                    } else if (left > 1) {
                        restoreAttempt(left - 1);
                    }
                } catch (Throwable t) {
                    LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not restore the voice mutes");
                }
            }, 10, TimeUnit.SECONDS);
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not schedule the voice mute restore");
        }
    }
}
