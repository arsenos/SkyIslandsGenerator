package com.skyislands.social;

import org.joml.Vector3d;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Batch 11, items 3, 11, 12: island chat (/ic) goes to everyone standing inside the island's protected
 * square right now, visitors included; and normal chat lines get the speaker's rank and titles in front
 * ("[Mod] [Raider] hello"). Party chat is left to the PartyPro mod.
 */
public final class Chat {

    private static final Set<UUID> ISLAND_CHAT = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Long> NOWHERE_WARN = new ConcurrentHashMap<>();
    private static volatile IslandProtection protection;

    private Chat() {
    }

    static void install(@Nonnull IslandService service) {
        protection = new IslandProtection(service.registry());
    }

    public static boolean toggleIslandChat(@Nonnull PlayerRef player) {
        UUID id = player.getUuid();
        ChatTabs.clear(id);   // Pull #49
        if (ISLAND_CHAT.remove(id)) return false;
        ISLAND_CHAT.add(id);
        return true;
    }

    /** Pull #49: the ISLAND tab. */
    static void enterIslandChat(@Nonnull UUID id) {
        ISLAND_CHAT.add(id);
    }

    /** Pull #22: this player's normal lines go to the island they're on. */
    static boolean inIslandChat(@Nonnull UUID id) {
        return ISLAND_CHAT.contains(id);
    }

    public static void forget(@Nonnull UUID id) {
        ISLAND_CHAT.remove(id);
        ChatTabs.clear(id);   // Pull #49
        NOWHERE_WARN.remove(id);
    }

    /** Called by the chat filter: true if island chat took the message (the normal line is cancelled). */
    public static boolean redirect(@Nonnull PlayerRef player, @Nonnull String text) {
        if (!ISLAND_CHAT.contains(player.getUuid())) return false;
        sendIslandChat(player, text);
        return true;
    }

    /** The island whose protected square this player stands in (sky worlds only), or null. */
    @Nullable
    public static IslandPlot islandUnder(@Nonnull PlayerRef player) {
        IslandProtection p = protection;
        if (p == null) return null;
        try {
            if (!IslandService.isSkyWorld(Universe.get().getWorld(player.getWorldUuid()))) return null;
            Vector3d pos = player.getTransform().getPosition();
            return p.plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Pull #31: every island whose protected area is at most this many blocks away, the one under the player too. */
    @Nonnull
    static java.util.Set<IslandPlot> islandsNear(@Nonnull PlayerRef player, int far) {
        java.util.Map<String, IslandPlot> out = new java.util.LinkedHashMap<>();
        IslandProtection p = protection;
        try {
            if (p == null || !IslandService.isSkyWorld(Universe.get().getWorld(player.getWorldUuid()))) return java.util.Set.of();
            Vector3d pos = player.getTransform().getPosition();
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                IslandPlot plot = p.plotAt((int) Math.floor(pos.x) + dx * far, (int) Math.floor(pos.z) + dz * far);
                if (plot != null) out.put(plot.id(), plot);
            }
        } catch (RuntimeException e) {
            return java.util.Set.of();
        }
        return new java.util.LinkedHashSet<>(out.values());
    }

    public static void sendIslandChat(@Nonnull PlayerRef player, @Nonnull String raw) {
        String text = com.skyislands.moderation.ChatFilter.filter(raw.strip());
        if (text.isEmpty()) return;
        IslandPlot plot = islandUnder(player);
        if (plot == null) {
            Lang.say(player, "chat.island.nowhere");
            return;
        }
        String label = Visits.labelOr(plot, plot.isStarter() ? "Starter Lobby" : plot.ownerName() + "'s island");
        int heard = 0;
        try {
            for (PlayerRef other : Universe.get().getPlayers()) {
                if (!other.getWorldUuid().equals(player.getWorldUuid())) continue;
                IslandPlot there = islandUnder(other);
                if (there == null || !there.id().equals(plot.id())) continue;
                island(other, label, player, text);
                heard++;
            }
        } catch (RuntimeException ignored) {
            // universe not ready
        }
        if (heard == 0) island(player, label, player, text);
    }

    private static void island(PlayerRef reader, String label, PlayerRef sender, String text) {
        ChatTabs.say(reader, ChatTab.ISLAND, prefix(sender, Lang.of(reader)) + com.skyislands.cards.Cards.chatName(sender), text, islandLine(reader, label, sender, text));
    }

    /** Batch 13: the island chat line in the reader's language (label and titles). Pull #22: with the sender's character. */
    private static Message islandLine(PlayerRef reader, String label, PlayerRef sender, String text) {
        String lang = Lang.of(reader);
        String l = Lang.FR.equals(lang) ? Fr.toFrench(label) : label;
        return Message.raw("[" + l + "] " + prefix(sender, lang) + com.skyislands.cards.Cards.chatName(sender) + ": " + text).color("#b8f0c8");
    }

    /** "[Admin] [Raider] " etc. for the start of a chat line (empty for a Starter with no titles shown). */
    @Nonnull
    public static String prefix(@Nonnull PlayerRef player) {
        return prefix(player, Lang.EN);
    }

    /** Batch 13 (item 9): the same prefix in a reader's language ("Mod" becomes "Modo" in French). */
    @Nonnull
    public static String prefix(@Nonnull PlayerRef player, @Nonnull String lang) {
        String rank = Ranks.chatTag(player);
        if (Lang.FR.equals(lang) && rank.equals("Mod")) rank = "Modo";
        String titles = Achievements.chatPrefix(player, lang);
        return (rank.isEmpty() ? "" : "[" + rank + "] ") + com.skyislands.progress.Founders.tag(player, lang) + com.skyislands.progress.Donators.tag(player, lang) + titles;
    }
}
