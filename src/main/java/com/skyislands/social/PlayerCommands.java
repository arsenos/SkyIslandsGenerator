package com.skyislands.social;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Batch 11: /title, /achievements, /stats, /checklist, /ic (island chat). */
public final class PlayerCommands {

    private PlayerCommands() {
    }

    private static void line(PlayerRef p, String text, String color) {
        p.sendMessage(com.skyislands.social.Fr.raw(p, text).color(color));
    }

    /** /title, /title <title>, /title clear */
    public static final class Title extends AbstractPlayerCommand {
        public Title() {
            super("title", "Show up to 2 of your titles in chat / Afficher jusqu'à 2 de tes titres");
            setPermissionGroup(GameMode.Adventure);
            // an optional argument would need --title= in front
            com.skyislands.command.MultiWord.addTo(this, "Show or hide a title you earned, or clear", "title", 6,
                    (ctx, store, ref, player, world, text) -> title(player, text));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            TitlesPage.open(player, ref, store);   // Pull #28: a page instead of chat lines
        }

        /** {@code arg}: a title, "clear", or "" to only show what's there. */
        private static void title(PlayerRef player, String arg) {
            SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
            String lang = Lang.of(player);
            List<String> earned = Achievements.earnedTitles(d, lang);
            if (earned.isEmpty()) {
                Lang.say(player, "title.none");
                return;
            }
            if (arg.isBlank()) {
                Lang.say(player, "title.shown", Achievements.chatPrefix(player).isBlank() ? "-" : Achievements.chatPrefix(player).strip());
                line(player, "  " + String.join(", ", earned), Tone.TEXT.hex);
                return;
            }
            if (com.skyislands.command.FrenchCommands.word(arg).equals("clear") || arg.equalsIgnoreCase("none") || arg.equalsIgnoreCase("aucun")) {
                clear(player);
                Lang.say(player, "title.cleared");
                return;
            }
            Achievements.Achievement a = Achievements.byTitle(d, arg);
            if (a == null) {
                Lang.say(player, "title.unknown", String.join(", ", earned));
                return;
            }
            player.sendMessage(Message.raw(SocialStore.PREFIX + flip(player, a)).color(Tone.TEXT.hex));
        }

        /** Shows a title the player earned, or hides it when it's shown. Returns what to say, in their language. */
        static String flip(PlayerRef player, Achievements.Achievement a) {
            SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
            String lang = Lang.of(player);
            if (d.shownTitles.contains(a.id())) {
                d.shownTitles.remove(a.id());
            } else if (d.shownTitles.size() >= 2) {
                return Lang.text(lang, "title.max");
            } else {
                d.shownTitles.add(a.id());
            }
            SocialStore.savePlayers();
            String shown = Achievements.chatPrefix(player).strip();
            return Lang.text(lang, "title.shown", shown.isEmpty() ? "-" : shown);
        }

        static String clear(PlayerRef player) {
            SocialStore.player(player.getUuid().toString()).shownTitles.clear();
            SocialStore.savePlayers();
            return Lang.text(Lang.of(player), "title.cleared");
        }
    }

    /** /achievements */
    public static final class AchievementsCmd extends AbstractPlayerCommand {
        public AchievementsCmd() {
            super("achievements", "Your achievements / Tes succès");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
            String lang = Lang.of(player);
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Achievements").sign(com.skyislands.ui.Sheet.Sign.TROPHY).hint("Each achievement gives you a title for the chat. Pick yours with My titles.").go("My titles", "title")
                    .progress(d.achievements.size(), Achievements.ALL.size());
            for (Achievements.Achievement a : Achievements.ALL.values()) {
                sheet.line(d.achievements.contains(a.id()) ? com.skyislands.ui.Sheet.Gem.GOLD : com.skyislands.ui.Sheet.Gem.OFF,
                        a.name(lang) + " - " + a.how(lang), a.title(lang));
            }
            sheet.open(player);
        }
    }

    /** /stats [player] */
    public static final class Stats extends AbstractPlayerCommand {

        public Stats() {
            super("stats", "Player stats / Statistiques du joueur");
            setPermissionGroup(GameMode.Adventure);
            com.skyislands.command.MultiWord.addTo(this, "Another player's stats", "name", 1,
                    (ctx, store, ref, player, world, text) -> other(player, text));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            Stats.send(player, player.getUuid().toString(), player.getUsername());
        }

        private static void other(PlayerRef player, String wanted) {
            for (Map.Entry<String, SocialStore.PlayerData> e : SocialStore.players().entrySet()) {
                if (e.getValue().name.equalsIgnoreCase(wanted)) {
                    Stats.send(player, e.getKey(), e.getValue().name);
                    return;
                }
            }
            line(player, SocialStore.PREFIX + (Lang.FR.equals(Lang.of(player)) ? "Joueur inconnu : " : "Unknown player: ") + wanted, Tone.NO.hex);
        }

        static void send(PlayerRef reader, String uuid, String name) {
            SocialStore.PlayerData d = SocialStore.player(uuid);
            boolean fr = Lang.FR.equals(Lang.of(reader));
            long hours = d.playedMillis / 3_600_000L;
            long mins = (d.playedMillis / 60_000L) % 60;
            boolean self = uuid.equals(reader.getUuid().toString());
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet(self ? "My stats" : "Player stats").sign(com.skyislands.ui.Sheet.Sign.STATS).head(Lang.t(reader, "stats.head", name).replaceAll(" ?:$", ""))
                    .fact(com.skyislands.ui.Sheet.Sign.LOG, (fr ? "Temps de jeu" : "Time played"), hours + " h " + mins + " min")
                    .fact(com.skyislands.ui.Sheet.Sign.MAP, (fr ? "Îles visitées" : "Islands visited"), String.valueOf(d.islandsVisited))
                    .fact(com.skyislands.ui.Sheet.Sign.HOME, (fr ? "Blocs posés" : "Blocks placed"), String.valueOf(d.blocksPlaced))
                    .fact(com.skyislands.ui.Sheet.Sign.BOUNTY, (fr ? "Boss battus" : "Bosses beaten"), String.valueOf(d.bossesBeaten))
                    .fact(com.skyislands.ui.Sheet.Sign.STAR, (fr ? "Votes reçus" : "Votes received"), String.valueOf(d.votesReceived))
                    .fact(com.skyislands.ui.Sheet.Sign.VISITOR, (fr ? "Visites reçues" : "Visits received"), String.valueOf(d.visitsReceived))
                    .fact(com.skyislands.ui.Sheet.Sign.TROPHY, (fr ? "Succès" : "Achievements"), String.valueOf(d.achievements.size() + " / " + Achievements.ALL.size()))
                    .fact(com.skyislands.ui.Sheet.Sign.CHECK, (fr ? "Jours de suite" : "Login streak"), String.valueOf(d.streak));
            String rank = com.skyislands.progress.SkyRanks.name(d, fr);
            if (!rank.isEmpty()) sheet.fact(com.skyislands.ui.Sheet.Sign.TROPHY, "Rank", rank);
            if (self) {
                int top = DailyReward.days();
                if (top > 0) sheet.hint("Your daily rewards grow with your login streak: " + Math.min(d.streak, top) + " of " + top + " days.")
                        .progress(Math.min(d.streak, top), top);
                sheet.go("Achievements", "achievements");
            }
            sheet.open(reader);
        }
    }

    /** Pull #33: /friends */
    public static final class FriendsCmd extends AbstractPlayerCommand {
        public FriendsCmd() {
            super("friends", "Your friends on this server / Tes amis sur ce serveur");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            FriendsPage.open(player, ref, store);
        }
    }

    /** /checklist */
    public static final class ChecklistCmd extends AbstractPlayerCommand {
        public ChecklistCmd() {
            super("checklist", "Your first steps / Tes premiers pas");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            Checklist.sheet(player).open(player);
        }
    }

    /** /ic: island chat on or off (or /ic <message> to send one line). */
    public static final class IslandChatCmd extends AbstractPlayerCommand {

        public IslandChatCmd() {
            super("ic", "Island chat: talk to everyone on this island / Chat d'île");
            setPermissionGroup(GameMode.Adventure);
            // batch 13: "/ic hello everyone" sends one message (this server counts each word as an argument)
            com.skyislands.command.MultiWord.addTo(this, "Send one message to island chat", "message", 20,
                    (ctx, store, ref, player, world, text) -> Chat.sendIslandChat(player, text));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            boolean on = Chat.toggleIslandChat(player);
            Lang.say(player, on ? "chat.island.on" : "chat.island.off");
        }
    }

    /** Pull #14 (item 4): /chat shows which language chats you hear; /chat en off, /chat fr on, ... */
    public static final class LanguageChatCmd extends AbstractPlayerCommand {

        public LanguageChatCmd(String name) {
            super(name, "English and French chats: /chat en off, /chat fr on / Chats anglais et français");
            setPermissionGroup(GameMode.Adventure);
            com.skyislands.command.MultiWord.addTo(this, "Turn a chat on or off: en or fr, then on or off", "words", 2,
                    (ctx, store, ref, player, world, text) -> change(player, text));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            player.sendMessage(Fr.raw(player, "[Sky Islands] " + ChatChannels.status(player.getUuid())));
        }

        private static void change(PlayerRef player, String text) {
            String[] w = text.strip().split("\\s+");
            String ch = w.length >= 1 ? ChatChannels.channelOf(w[0]) : null;
            Boolean on = null;
            if (w.length >= 2) {
                String v = lower(w[1]);
                if (v.equals("on") || v.equals("oui") || v.equals("yes")) on = true;
                if (v.equals("off") || v.equals("non") || v.equals("no")) on = false;
            }
            if (ch == null || on == null) {
                player.sendMessage(Fr.raw(player, "[Sky Islands] Use /chat en on, /chat en off, /chat fr on or /chat fr off."));
                return;
            }
            String talked = ChatChannels.talksIn(player);
            if (ChatChannels.set(player.getUuid(), ch, on)) player.sendMessage(Fr.raw(player, "[Sky Islands] " + ChatChannels.backOn(ch)));
            else player.sendMessage(Fr.raw(player, "[Sky Islands] " + ChatChannels.status(player.getUuid())));
            if (!talked.equals(ChatChannels.talksIn(player))) ChatChannels.showWhere(player);   // Pull #30: they talk in the other one now
        }
    }

    /** Pull #21: /en, /fr, /all. Alone: that is your chat now. With a message: only that line goes there. */
    public static final class TalkCmd extends AbstractPlayerCommand {
        private final String channel;

        public TalkCmd(String channel) {
            super(channel, Lang.EN.equals(channel) ? "Talk in the English chat, or /en <message> for one line / Parler dans le chat anglais"
                    : Lang.FR.equals(channel) ? "Talk in the French chat, or /fr <message> for one line / Parler dans le chat français"
                    : "Talk in both chats, or /all <message> for one line / Parler dans les deux chats");
            this.channel = channel;
            setPermissionGroup(GameMode.Adventure);
            com.skyislands.command.MultiWord.addTo(this, "Send one message to that chat", "message", 20,
                    (ctx, store, ref, player, world, text) -> {
                        if (on(player)) ChatChannels.sendOnce(player, channel, text);
                    });
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            if (on(player)) ChatChannels.switchTo(player, channel);
        }

        private static boolean on(PlayerRef player) {
            if (ChatChannels.enabled()) return true;
            player.sendMessage(Fr.raw(player, "[Sky Islands] The English and French chats are off on this server."));
            return false;
        }
    }

    static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    static Universe universe() {
        return Universe.get();
    }
}
