package com.skyislands.arrival;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.social.DiscordInvite;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.skyislands.welcome.WelcomeService;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * The Welcome page after the arrival (and /welcome): three short panels (what the server is, things to
 * do, the rules from rules.txt), then "Create my island", which opens the island creator exactly like
 * /island create.
 */
public final class WelcomePage extends InteractiveCustomUIPage<WelcomePage.Data> {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PAGE_UI = "Pages/SkyIslands/WelcomePage.ui";
    private static final int PANELS = 3;

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "next", "back", "create", "later". */
        String action;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private int panel;
    private String status = "";

    private WelcomePage(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
    }

    /** World thread. Opens the page (falls back to a chat line if the page can't be shown). */
    public static void open(@Nullable IslandService service, @Nonnull PlayerRef player) {
        if (service == null) return;
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) return;
            Store<EntityStore> store = ref.getStore();
            Player p = store.getComponent(ref, Player.getComponentType());
            if (p == null) return;
            com.skyislands.ui.OpenPages.show(store, ref, new WelcomePage(service, player));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not open the Welcome page for " + player.getUsername());
            player.sendMessage(com.skyislands.social.Fr.raw(player, ArrivalService.PREFIX + "Welcome! Read the rules with /i rules, then take your "
                    + "Island licence in your hand and right click to make your island."));
        }
    }

    // ------------------------------------------------------------------ content

    private static String heading(int panel, String lang) {
        if ("fr".equals(lang)) {
            return switch (panel) {
                case 0 -> "Ta propre île dans le ciel";
                case 1 -> "Choses à faire";
                default -> "Règles du serveur";
            };
        }
        return switch (panel) {
            case 0 -> "Your own island in the sky";
            case 1 -> "Things to do";
            default -> "Server rules";
        };
    }

    private static List<String> lines(int panel, String lang) {
        List<String> out = new ArrayList<>();
        if ("fr".equals(lang)) {
            switch (panel) {
                case 0 -> {
                    out.add("The Floating Isles est un monde d'îles flottantes bien au-dessus des nuages.");
                    out.add("Crée ta propre île et regarde-la se construire. Elle est à toi : seuls toi et les amis "
                            + "à qui tu fais confiance pouvez y construire.");
                    out.add("Visite les îles des autres joueurs avec la carte des îles ou /i visit, et vote pour "
                            + "ta préférée chaque semaine.");
                    out.add("Tu es sur l'île de départ. /i lobby te ramène toujours ici.");
                }
                case 1 -> {
                    out.add("Portail de survie hebdomadaire : un portail sur l'île de départ mène à un monde de survie "
                            + "avec des boss. Il se réinitialise chaque semaine.");
                    out.add("Marché des joueurs : sur l'île du marché, les joueurs tiennent leurs propres kiosques.");
                    out.add("Monte des baleines célestes et des montgolfières, plane sur les vents et relève les "
                            + "primes de la semaine (/i bounties).");
                }
                default -> {
                    out.addAll(WelcomeService.mainRules("fr"));
                    out.add("/i rules montre toutes les règles, y compris celles des îles, du marché et du monde de survie.");
                }
            }
            out.replaceAll(com.skyislands.command.FrenchCommands::in);
            return out;
        }
        switch (panel) {
            case 0 -> {
                out.add("The Floating Isles is a world of floating islands high above the clouds.");
                out.add("Design your own island and watch it being built. It's yours: only you and the friends you "
                        + "trust can build on it.");
                out.add("Visit other players' islands from the island map or with /i visit, and vote for your "
                        + "favourite each week.");
                out.add("You're standing on the Starter Lobby. /i lobby always brings you back here.");
            }
            case 1 -> {
                out.add("Weekly survival portal: a portal on the Starter Lobby leads to a survival world with bosses. "
                        + "It resets every week.");
                out.add("Player market: on the market island, players run their own stalls and trade with each other.");
                out.add("Ride sky whales and hot-air balloons, glide on the winds and take on the weekly bounties "
                        + "(/i bounties).");
            }
            default -> {
                out.addAll(WelcomeService.mainRules("en"));
                out.add("/i rules shows all the rules, including the ones for islands, the market and the survival world.");
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ build

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        // Pull #15 (item 21): title and buttons in French for French players
        com.skyislands.social.Fr.ui(cmd, player, "#PageTitle.Text", "Welcome to Sky Islands", "#Back.Text", "Back",
                "#Later.Text", "Later", "#Next.Text", "Next", "#Create.Text", "Create my island", "#Discord.Text", "Our Discord");
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        panel = Math.clamp(panel, 0, PANELS - 1);
        boolean last = panel == PANELS - 1;
        boolean canCreate = service.canCreateAnother(player);
        cmd.set("#StepLabel.Text", (panel + 1) + " / " + PANELS);
        String lang = com.skyislands.social.Lang.of(player);
        cmd.set("#HeadingPlate #Title.Text", heading(panel, lang));
        for (int i = 0; i < PANELS; i++) {
            cmd.set("#On" + i + ".Visible", i == panel);
            cmd.set("#Off" + i + ".Visible", i != panel);
        }
        cmd.clear("#Rows");
        List<String> rows = lines(panel, lang);
        for (int i = 0; i < rows.size(); i++) {
            com.skyislands.ui.Paragraph.add(cmd, "#Rows", i, rows.get(i), 880);
        }
        cmd.set("#Back.Visible", panel > 0);
        com.skyislands.ui.OpenPages.closeKey(events);
        cmd.set("#Next.Visible", !last);
        cmd.set("#Create.Visible", last && canCreate);
        cmd.set("#Later.Visible", last);
        // Pull #22, item 4: our Discord, only while EssentialsPlus has an invite link
        boolean discord = DiscordInvite.link() != null;
        cmd.set("#Discord.Visible", discord);
        if (discord) events.addEventBinding(CustomUIEventBindingType.Activating, "#Discord",
                new EventData().append(Data.KEY_ACTION, "discord"), false);
        cmd.set("#StatusText.Text", com.skyislands.social.Fr.text(player, status));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Back",
                new EventData().append(Data.KEY_ACTION, "back"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Next",
                new EventData().append(Data.KEY_ACTION, "next"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Create",
                new EventData().append(Data.KEY_ACTION, "create"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Later",
                new EventData().append(Data.KEY_ACTION, "later"), false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        switch (a) {
            case "discord" -> {
                // the same command as /i discord, as the player who pressed it
                CommandManager.get().handleCommand(player, "island discord");
                return;
            }
            case "close" -> {
                close();
                return;
            }
            case "menu" -> {
                com.skyislands.ui.OpenPages.menu(player, this);
                return;
            }
            case "later" -> {
                close();
                player.sendMessage(com.skyislands.social.Fr.raw(player, ArrivalService.PREFIX + "Whenever you're ready, take your Island licence in your hand and "
                        + "right click to make your island. /welcome shows this again."));
                return;
            }
            case "create" -> {
                World world = store.getExternalData().getWorld();
                if (!service.canCreateAnother(player)) {
                    status = "You can't create another island right now. /i list shows yours.";
                    break;
                }
                com.skyislands.ui.IslandCreatorPage.openFromButton(service, player, ref, store, world);
                return;
            }
            case "next" -> panel++;
            case "back" -> panel--;
            default -> {
                return;
            }
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }
}
