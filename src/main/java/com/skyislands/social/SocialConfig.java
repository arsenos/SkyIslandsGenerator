package com.skyislands.social;

import com.google.gson.JsonParser;

import javax.annotation.Nonnull;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Batch 11 settings, in social.json in the plugin data folder (written with these defaults on first
 * start; edit and restart the server). Every feature can be switched off here.
 */
public final class SocialConfig {

    public boolean welcomeNewPlayers = true;

    public boolean afkEnabled = true;
    public int afkTagMinutes = 5;
    /** 0 = never disconnect. */
    public int afkKickMinutes = 15;

    public boolean tipsEnabled = true;
    public int tipMinutes = 15;
    public List<String> tipsEn = new ArrayList<>(List.of(
            "Stuck in the sky? /unstuck sends you home.",
            "Share just one chest: /i trust <player> chest",
            "/i map shows your protected square.",
            "Vote for an island you like with /i vote; /i top shows this week's best.",
            "Neighbours can share the gap between their islands with /i ally.",
            "Tell staff about a problem with /report <player> <what happened>.",
            "The survival portal is on the east side of the Starter Lobby. It resets every week: the sign beside it says when.",
            "Sell while you're offline: /market claim gets you a stall at the Sky Market.",
            "/i log shows who changed blocks on your island.",
            "Close your island to visitors with /i permissions visits off (trusted players still get in).",
            "Give your island a name with /i name <name>.",
            "Choose where visitors arrive with /i setvisit.",
            "Show up to 2 titles in chat with /title. /achievements shows how to earn them.",
            "Talk only to the people on this island with /ic.",
            "Talk in English with /en, in French with /fr, or to everyone with /all.",
            "Français? Tape /lang fr."));
    public List<String> tipsFr = new ArrayList<>(List.of(
            "Coincé dans le ciel? /unstuck te ramène chez toi.",
            "Partage un seul coffre : /i trust <joueur> chest",
            "/i map montre ton carré protégé.",
            "Vote pour une île que tu aimes avec /i vote; /i top montre les meilleures de la semaine.",
            "Des voisins peuvent partager l'espace entre leurs îles avec /i ally.",
            "Signale un problème au personnel avec /report <joueur> <ce qui s'est passé>.",
            "Le portail de survie est du côté est de l'île de départ. Il se réinitialise chaque semaine : le panneau à côté dit quand.",
            "Vends même hors ligne : /market claim te donne un kiosque au Marché du ciel.",
            "/i log montre qui a changé des blocs sur ton île.",
            "Ferme ton île aux visiteurs avec /i permissions visits off (les joueurs de confiance entrent quand même).",
            "Donne un nom à ton île avec /i name <nom>.",
            "Choisis où arrivent les visiteurs avec /i setvisit.",
            "Affiche jusqu'à 2 titres dans le chat avec /title. /achievements explique comment les gagner.",
            "Parle seulement aux gens sur cette île avec /ic.",
            "Parle en français avec /fr, en anglais avec /en, ou à tout le monde avec /all.",
            "English? Type /lang en."));

    public boolean dailyRestartEnabled = true;
    /** Server-local hour (0-23) of the daily restart. */
    public int dailyRestartHour = 5;
    public int dailyRestartMinute = 0;

    /** Discord webhook for "server is up / down" posts; empty = off. Keep it out of GitHub. */
    public String discordStatusWebhook = "";
    /** Pull #22: the same for the French channel; empty = no French post. */
    public String discordStatusWebhookFr = "";

    /**
     * Pull #21: Discord webhook of the channel that gets the "what's new" of each new version; empty = off. Keep it out
     * of GitHub. The version posted last is remembered in discordNewsPosted ("0.14.0+1": only its first message), so each goes out once.
     */
    public String discordNewsWebhook = "";
    public String discordNewsPosted = "";
    /** Pull #22: the French channel; empty = no French post. A channel never gets both languages. */
    public String discordNewsWebhookFr = "";
    public String discordNewsPostedFr = "";

    /**
     * Pull #22: number (id) of the Discord channel where players post pictures for their Island Card. When it's set, only
     * picture links from that channel work, so staff see every picture there first; empty = nobody can load a picture.
     */
    public String discordPictureChannel = "";

    /**
     * Pull #22: pictures on the cards: the avatar on a Character Card, the island or the owner's own picture on an Island
     * Card. Off = nothing is fetched, drawn or sent to players, and the cards show text only. The avatars come from
     * crafthead.net, which gets the player's Hytale id (UUID) and nothing else. Restart after a change. On by itself
     * since Pull #27 (Sam's wish); until a player's picture is there, their card shows a plain figure.
     */
    public boolean cardPictures = true;

    /**
     * Pull #22, on since Pull #38: our chat on the screen. Since Pull #51 it's the whole chat, in place of Hytale's; false is the same as chatMode "normal".
     */
    public boolean chatLineOnScreen = true;
    /** Pull #25: small messages in the corner of the screen (vote, achievement, sale...); false = in the chat, as before. */
    public boolean cornerMessages = true;
    /** Pull #25: the big titles on a gold plate with a gear; false = Hytale's own title. */
    public boolean clockworkTitles = true;
    /** Pull #26: our gear markers on Hytale's map and compass (lobby, market, gate, your islands). */
    public boolean mapMarkers = true;
    /** Pull #62: how far players can zoom out on Hytale's own map (M): 32 is Hytale's own, 16 shows twice as far. Not under 8; 0 = leave it alone. */
    public double mapZoomOut = 16;
    /** Pull #62: the ten ranks that players earn by playing (/i rank) and the bigger islands they open; false = only the levels an admin gives. */
    public boolean ranks = true;
    /** Pull #45: small key hints at the bottom right that change with what a player is doing (each player can turn theirs off); false = Hytale's own list. */
    public boolean actionPrompts = true;
    /** Pull #51: whose chat box everybody gets: "ours", "hytale" or "normal" (/iadmin chat, {@link ChatMode}). */
    public String chatMode = "ours";
    /** Pull #51: where the gold frame of our chat stands: from the left, from the bottom, and from the bottom when people write in Hytale's box under it. */
    public int chatLeft = 40, chatBottom = 90, chatBottomAboveHytale = 300;
    /** Pull #51: the sound of a new private message (a sound of Hytale's; "" = none), and how loud, 0 to 2. */
    public String psstSound = "SFX_Player_Pickup_Item";
    public double psstSoundVolume = 1.0;

    public boolean borderSparkles = true;
    /** Pull #30: walls of light around an island for "Show my border", and small gold cubes near its edge; false = sparks only. */
    public boolean borderWalls = true;
    /** Pull #30: the I key opens the island menu; false = the key does nothing (each player can also change it in the game's Controls). */
    public boolean menuKey = true;
    /** Pull #30: F while looking at the platform of a balloon or a sky whale sits a player down on it, from at most this many blocks away (4 to 320; the game shows them up to about 245). */
    public boolean rideKey = true;
    public int rideReach = 240;
    /** Pull #39: leaves fall from the trees and butterflies fly over the flowers, by day. */
    public boolean leavesAndButterflies = true;

    public boolean holidaySnow = true;
    /** Month-day range (inclusive, may wrap over New Year) when snow falls on the Starter Lobby. */
    public String snowFrom = "12-01";
    public String snowTo = "01-07";

    /**
     * Blocks around the survival world's spawn where only admins can build or break (Pull #14: 63, so the protected
     * circle is about 125 blocks across, as Sam asked). Torches stand around its edge.
     */
    public int survivalSpawnRadius = 63;
    /** Pull #14 (item 19): torches on posts around the edge of the protected spawn circle, this many blocks apart (0 = none). */
    public int survivalSpawnTorchSpacing = 8;
    /** Pull #14: version of the last default change applied to this file (14 = spawn circle 24 -> 63). */
    public int version;

    public boolean whatsNewOnJoin = true;
    /** Pull #14 (item 4): English and French general chats ([EN] / [FR]); false = the server's single chat. */
    public boolean languageChats = true;
    /**
     * Batch 13 (item 35): permissions every player gets on join (Starter, so Moderator and Admin too), for other
     * mods' basic player commands. EssentialsPlus leaves /tpa and /tpaccept to operators by default.
     */
    public List<String> basicPermissions = new ArrayList<>(DEFAULT_BASIC_PERMISSIONS);
    /**
     * Pull #15 (items 11, 20): what every player gets. The tpa family under the names EssentialsPlus may use
     * (a name that doesn't exist does nothing), and the picture frame upload (Online Picture Frames) for stall frames.
     * The mod also adds the permission the server's own tpa commands ask for, found at startup.
     */
    public static final List<String> DEFAULT_BASIC_PERMISSIONS = List.of(
            "essentialsplus.tpa", "essentialsplus.tpaaccept", "essentialsplus.tpaccept", "essentialsplus.tpadeny",
            "essentialsplus.tpdeny", "essentialsplus.tpahere", "essentialsplus.tpacancel",
            "essentialsplus.discord",   // Pull #22: EssentialsPlus's /discord, for everyone
            "boffmedia.frames.upload");
    /** Pull #14 (item 11): the server's permission group every player is in (the Starter rank). */
    public String starterGroup = "Default";

    private static volatile SocialConfig current = new SocialConfig();

    @Nonnull
    public static SocialConfig get() {
        return current;
    }

    public static void load(@Nonnull Path file) {
        SocialConfig c = new SocialConfig();
        try {
            if (Files.exists(file)) {
                SocialConfig read = SocialStore.GSON.fromJson(
                        JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)), SocialConfig.class);
                if (read != null) c = read;
            }
            if (c.version < 14) {
                // Pull #14 (item 19): the bigger spawn circle, unless the radius was set by hand
                if (c.survivalSpawnRadius == 24) c.survivalSpawnRadius = 63;
                c.version = 14;
            }
            if (c.tipsEn == null) c.tipsEn = new SocialConfig().tipsEn;
            // Pull #31: Partner is called Ally now, also in tips a server saved before
            c.tipsEn = new ArrayList<>(c.tipsEn);
            c.tipsEn.replaceAll(s -> s.replace("/island partner", "/i ally").replace("/island ", "/i "));   // Pull #35: /i everywhere
            if (c.basicPermissions == null) c.basicPermissions = new SocialConfig().basicPermissions;
            // Pull #15 (items 11, 20): add the new basic permissions to an existing social.json, no file to delete
            c.basicPermissions = new ArrayList<>(c.basicPermissions);
            for (String perm : DEFAULT_BASIC_PERMISSIONS) if (!c.basicPermissions.contains(perm)) c.basicPermissions.add(perm);
            if (c.tipsFr == null) c.tipsFr = new SocialConfig().tipsFr;
            c.tipsFr = new ArrayList<>(c.tipsFr);
            c.tipsFr.replaceAll(s -> s.replace("/island partner", "/i ally").replace("/island ", "/i "));
            if (c.discordStatusWebhook == null) c.discordStatusWebhook = "";
            if (c.discordNewsWebhook == null) c.discordNewsWebhook = "";
            if (c.discordNewsPosted == null) c.discordNewsPosted = "";
            if (c.discordStatusWebhookFr == null) c.discordStatusWebhookFr = "";
            if (c.discordNewsWebhookFr == null) c.discordNewsWebhookFr = "";
            if (c.discordNewsPostedFr == null) c.discordNewsPostedFr = "";
            if (c.discordPictureChannel == null) c.discordPictureChannel = "";
            if (c.version < 21) {
                // Pull #21: the reset is Sunday evening in Québec (Monday 00:00 UTC), so the "every Monday" tips were wrong
                c.tipsEn = new ArrayList<>(c.tipsEn);
                c.tipsFr = new ArrayList<>(c.tipsFr);
                c.tipsEn.replaceAll(t -> t == null ? "" : t.replace("It resets every Monday.", "It resets every week: the sign beside it says when."));
                c.tipsFr.replaceAll(t -> t == null ? "" : t.replace("Il se réinitialise chaque lundi.", "Il se réinitialise chaque semaine : le panneau à côté dit quand."));
                SocialConfig d = new SocialConfig();
                String en = d.tipsEn.get(d.tipsEn.size() - 2), fr = d.tipsFr.get(d.tipsFr.size() - 2);
                // both lists or none: tip 5 in English and tip 5 in French have to stay the same tip
                if (c.tipsEn.size() == c.tipsFr.size() && !c.tipsEn.contains(en)) {
                    c.tipsEn.add(en);
                    c.tipsFr.add(fr);
                }
                c.version = 21;
            }
            if (c.version < 38) {
                c.chatLineOnScreen = true;   // Pull #38: Sam wants to see it; once, so false stays false after this
                c.version = 38;
            }
            if (c.chatMode == null) c.chatMode = "ours";
            if (c.psstSound == null) c.psstSound = "";
            c.afkTagMinutes = Math.max(1, c.afkTagMinutes);
            c.tipMinutes = Math.max(1, c.tipMinutes);
            c.dailyRestartHour = Math.floorMod(c.dailyRestartHour, 24);
            c.dailyRestartMinute = Math.floorMod(c.dailyRestartMinute, 60);
            Files.writeString(file, SocialStore.GSON.toJson(c), StandardCharsets.UTF_8);   // adds new keys
            source = file;
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read social.json; using the defaults.");
        }
        current = c;
    }

    private static volatile Path source;

    /** Pull #21: writes the settings back (after the "what's new" post). */
    static synchronized void save() {
        Path f = source;
        if (f == null) return;   // the file couldn't be read: leave it alone
        try {
            Files.writeString(f, SocialStore.GSON.toJson(current), StandardCharsets.UTF_8);
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save social.json");
        }
    }
}
