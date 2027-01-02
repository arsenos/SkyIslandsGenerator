package com.skyislands.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.hub.Spots;
import com.skyislands.vote.VoteService;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * /island list: every built island with Visit, Vote and (own islands) Delete buttons, and this week's vote counts.
 * Batch 13: two tabs (your islands / other players' islands), sort by votes or A to Z, numbered pages.
 */
public final class IslandListPage extends InteractiveCustomUIPage<IslandListPage.Data> implements com.skyislands.ui.OpenPages.Steps {
    static final String PAGE_UI = "Pages/SkyIslands/IslandListPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandListRow.ui";
    static final int PER_PAGE = 12;

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "close", "prev", "next", "visit:<id>", "vote:<id>", "delete:<id>", "confirmDelete", "cancelDelete". */
        String action;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private int page;
    private String status = "";
    /** Batch 13 (item 23): the two tabs (your islands / other players' islands) and the sort order. */
    private boolean mineTab;
    /** Pull #14 (item 12): a third tab, every island ranked together, yours included and marked. */
    private boolean allTab;
    private boolean alphabetical;
    /** Island id waiting for the player to confirm its deletion, or null. */
    private String pendingDelete;

    private IslandListPage(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
    }

    public static void open(@Nonnull IslandService service, @Nonnull PlayerRef player,
                            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        IslandListPage page = new IslandListPage(service, player);
        page.mineTab = !service.registry().findAllByOwner(String.valueOf(player.getUuid())).isEmpty() || !Spots.forAdmins(player).isEmpty();   // own islands first
        IslandMapPage.show(store, ref, page);
    }

    @Override
    public String step() {
        return (allTab ? "all" : mineTab ? "mine" : "others") + ":" + alphabetical + ":" + page;
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        String[] s = step.split(":");
        allTab = s[0].equals("all");
        mineTab = s[0].equals("mine");
        alphabetical = Boolean.parseBoolean(s[1]);
        page = Integer.parseInt(s[2]);
        status = "";
        pendingDelete = null;
        redraw();
    }

    private void redraw() {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    private List<IslandPlot> islands() {
        List<IslandPlot> out = new ArrayList<>();
        for (IslandPlot p : service.registry().allPlots()) {
            if (p.isStarter() || !p.built() || com.skyislands.grid.IslandRegistry.DELETING.contains(p.id()) || com.skyislands.grid.Realms.shared(p) || !com.skyislands.grid.Realms.current(p)) continue;
            boolean own = p.ownerUuid().equals(String.valueOf(player.getUuid()));
            if (!allTab && own != mineTab) continue;
            out.add(p);
        }
        Comparator<IslandPlot> byName = Comparator.comparing((IslandPlot p) -> displayName(p).toLowerCase(Locale.ROOT));
        out.sort(alphabetical
                ? byName.thenComparingLong(IslandPlot::createdAtMillis)
                : Comparator.comparingInt((IslandPlot p) -> -VoteService.votesFor(p.id()))
                        .thenComparing(byName)
                        .thenComparingLong(IslandPlot::createdAtMillis));
        if (!allTab && mineTab) out.addAll(0, Spots.forAdmins(player));   // Pull #59: the lobby and the market, always on top
        return out;
    }

    private static String nice(Object e) {
        if (e == null) return "";
        String s = e.toString().toLowerCase(Locale.ROOT).replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        // Pull #15 (item 21): French for French players
        com.skyislands.social.Fr.ui(cmd, player, "#PageTitle.Text", "Islands of the sky", "#ColIsland.Text", "Island",
                "#ColBiome.Text", "Biome / width", "#ColVotes.Text", "Votes", "#ConfirmCancel.Text", "Cancel",
                "#ConfirmDelete.Text", "Delete");
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        List<IslandPlot> all = islands();
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.clamp(page, 0, pages - 1);
        String me = String.valueOf(player.getUuid());
        String mine = VoteService.votedPlotId(me);
        boolean fr = com.skyislands.social.Fr.isFrench(player);
        cmd.set("#WeekLabel.Text", fr
                ? "Semaine de vote " + VoteService.week() + " : un vote par joueur, modifiable à tout moment. "
                + all.size() + (allTab ? " île(s) en tout." : mineTab ? " de tes îles." : " île(s) d'autres joueurs.")
                : "Vote week " + VoteService.week() + ": one vote per player, change it any time. "
                + all.size() + (allTab ? " island(s) in all." : mineTab ? " of your islands." : " island(s) by other players."));
        String last = VoteService.lastWinnerText();
        cmd.set("#WinnerLabel.Text", last == null
                ? (fr ? "Pas encore de gagnant : le premier trophée ira à la favorite de cette semaine." : "No winner yet: the first trophy goes to this week's favourite.")
                : (fr ? "Trophée : " : "Trophy: ") + com.skyislands.social.Fr.text(player, last));
        cmd.set("#PageLabel.Text", "Page " + (page + 1) + " / " + pages);
        // Pull #23: the picked tab and page are gold keys (a second button with "On" behind its name)
        Clock.tab(cmd, "#TabMine", fr ? "Tes îles" : "Your islands", !allTab && mineTab);
        Clock.tab(cmd, "#TabOthers", fr ? "Îles des autres joueurs" : "Other players' islands", !allTab && !mineTab);
        Clock.tab(cmd, "#TabAll", fr ? "Toutes les îles" : "All islands", allTab);
        cmd.set("#Sort.Text", alphabetical ? (fr ? "Tri : A à Z" : "Sort: A to Z") : (fr ? "Tri : plus de votes" : "Sort: most votes"));
        // numbered page buttons: up to 5 around the current page, the arrows move one page
        int first = Math.max(0, Math.min(page - 2, pages - 5));
        for (int b = 0; b < 5; b++) {
            int pg = first + b;
            key(cmd, "#P" + b, String.valueOf(pg + 1), pg < pages, pg == page);
            if (pg < pages) {
                events.addEventBinding(CustomUIEventBindingType.Activating, "#P" + b,
                        new EventData().append(Data.KEY_ACTION, "page:" + pg), false);
            }
        }
        cmd.set("#Prev.Visible", page > 0);
        cmd.set("#Next.Visible", page < pages - 1);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#TabMine",
                new EventData().append(Data.KEY_ACTION, "tab:mine"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#TabOthers",
                new EventData().append(Data.KEY_ACTION, "tab:others"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#TabAll",
                new EventData().append(Data.KEY_ACTION, "tab:all"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Sort",
                new EventData().append(Data.KEY_ACTION, "sort"), false);
        cmd.set("#StatusText.Text", com.skyislands.social.Fr.text(player, status));
        cmd.clear("#Rows");
        com.skyislands.ui.OpenPages.keys(cmd, events, player);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Prev",
                new EventData().append(Data.KEY_ACTION, "prev"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Next",
                new EventData().append(Data.KEY_ACTION, "next"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#ConfirmDelete",
                new EventData().append(Data.KEY_ACTION, "confirmDelete"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#ConfirmCancel",
                new EventData().append(Data.KEY_ACTION, "cancelDelete"), false);

        IslandPlot confirming = pendingDelete == null ? null
                : service.registry().findById(pendingDelete).orElse(null);
        if (confirming == null) pendingDelete = null;
        cmd.set("#ConfirmBox.Visible", confirming != null);
        cmd.set("#Rows.Visible", confirming == null);
        cmd.set("#Footer.Visible", confirming == null);
        if (confirming != null) {
            cmd.set("#ConfirmText.Text", fr ? "Vraiment supprimer " + com.skyislands.social.Fr.text(player, displayName(confirming)) + " ? C'est définitif."
                    : "Really delete " + displayName(confirming) + "? This cannot be undone.");
        }

        int from = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < all.size(); i++) {
            IslandPlot p = all.get(from + i);
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            int votes = VoteService.votesFor(p.id());
            boolean server = !allTab && mineTab && !p.ownerUuid().equals(me);
            boolean own = p.ownerUuid().equals(me);
            boolean votedHere = p.id().equals(mine);
            // Pull #14: on the All islands tab, the rank in front and your own islands marked
            String rank = allTab && !alphabetical ? "#" + (from + i + 1) + "  " : "";
            cmd.set(row + " #Name.Text", rank + com.skyislands.social.Fr.text(player, displayName(p)) + (allTab && own ? (fr ? "  (à toi)" : "  (yours)") : "")
                    + (votedHere ? (fr ? "  (ton vote)" : "  (your vote)") : ""));
            cmd.set(row + " #Info.Text", com.skyislands.social.Fr.text(player, nice(p.primaryBiome())) + ", " + p.islandWidth() + (fr ? " de large" : " wide"));
            com.skyislands.social.Fr.ui(cmd, player, row + " #Visit.Text", "Visit", row + " #Vote.Text", "Vote", row + " #Delete.Text", "Delete");
            cmd.set(row + " #Votes.Text", String.valueOf(votes));
            if (server) {   // Pull #59: no votes and no Delete
                cmd.set(row + " #Name.Text", com.skyislands.social.Fr.text(player, Spots.nameOf(p)));
                cmd.set(row + " #Info.Text", com.skyislands.social.Fr.text(player, "Server island"));
                com.skyislands.social.Fr.ui(cmd, player, row + " #Tune.Text", "Island music");
                cmd.set(row + " #Votes.Text", "");
                cmd.set(row + " #Vote.Visible", false);
                cmd.set(row + " #Delete.Visible", false);
                cmd.set(row + " #Tune.Visible", true);
                Clock.gear(cmd, row, true);
                events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Visit", new EventData().append(Data.KEY_ACTION, "go:" + p.id()), false);
                events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Tune", new EventData().append(Data.KEY_ACTION, "tune:" + p.id()), false);
                continue;
            }
            // Pull #23: a green gear while the owner is online, a dark one while away; your own islands stand out
            Clock.gear(cmd, row, Clock.online(p.ownerUuid()));
            cmd.set(row + " #Mine.Visible", own);
            cmd.set(row + " #Plain.Visible", !own);
            cmd.set(row + " #Vote.Visible", !own && !votedHere);
            events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Visit",
                    new EventData().append(Data.KEY_ACTION, "visit:" + p.id()), false);
            events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Vote",
                    new EventData().append(Data.KEY_ACTION, "vote:" + p.id()), false);
            cmd.set(row + " #Delete.Visible", own);
            if (own) {
                events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Delete",
                        new EventData().append(Data.KEY_ACTION, "delete:" + p.id()), false);
            }
        }
    }

    /** Two buttons in one place: the purple one, and the gold one that shows when it is the picked one. */
    private static void key(UICommandBuilder cmd, String id, String text, boolean shown, boolean picked) {
        cmd.set(id + ".Visible", shown && !picked);
        cmd.set(id + "On.Visible", shown && picked);
        cmd.set(id + (picked ? "On" : "") + ".Text", text);
    }

    private static String displayName(IslandPlot p) {
        return com.skyislands.social.Visits.labelOr(p, p.ownerName() + "'s island #" + Math.max(1, VoteService.numberOf(p)));
    }

    /** Same checks and service call as /island delete. Returns the status line to show. */
    private String deleteNow(Store<EntityStore> store, String plotId) {
        IslandPlot p = service.registry().findById(plotId).orElse(null);
        if (p == null || com.skyislands.grid.IslandRegistry.DELETING.contains(p.id())) return "That island is already gone or being deleted.";
        World world = store.getExternalData().getWorld();
        if (!IslandService.isSkyWorld(world)) return "Go to the sky world first, then delete your island from there.";
        String name = displayName(p);
        try {
            service.deleteIsland(player, world, p);
        } catch (IllegalArgumentException e) {
            return "You can only delete your own island.";
        }
        return "Deleting " + name + ". Use /i create to make a new one.";
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (com.skyislands.ui.OpenPages.nav(player, this, a)) return;
        String was = step();
        if (a.startsWith("go:") || a.startsWith("tune:")) {
            IslandPlot p = Spots.forAdmin(player, a.substring(a.indexOf(':') + 1));
            if (p == null) redraw();
            else if (a.startsWith("tune:")) com.skyislands.music.MusicPage.island(player, p, ref, store);
            else OpenPages.run(player, player, this, Spots.isOn(Spots.Kind.LOBBY, p) ? "island lobby" : "island market");
            return;
        }
        if (a.startsWith("delete:")) {
            pendingDelete = a.substring(7);
            status = "";
        } else if (a.equals("cancelDelete")) {
            pendingDelete = null;
            status = "";
        } else if (a.equals("confirmDelete")) {
            String id = pendingDelete;
            pendingDelete = null;
            status = id == null ? "" : deleteNow(store, id);
        } else if (a.equals("tab:mine") || a.equals("tab:others") || a.equals("tab:all")) {
            allTab = a.equals("tab:all");
            mineTab = a.equals("tab:mine");
            page = 0;
            status = "";
        } else if (a.equals("sort")) {
            alphabetical = !alphabetical;
            page = 0;
        } else if (a.startsWith("page:")) {
            try {
                page = Integer.parseInt(a.substring(5));
            } catch (NumberFormatException ignored) {
                // keep the page
            }
        } else if (a.equals("prev")) page--;
        else if (a.equals("next")) page++;
        else if (a.startsWith("visit:")) {
            IslandPlot p = service.registry().findById(a.substring(6)).orElse(null);
            if (p != null && p.built()) {
                String refused = com.skyislands.moderation.VisitGuard.refuseVisit(player, p);
                if (refused != null) {
                    status = refused.replace("[Sky Islands] ", "");
                } else {
                    close();
                    com.skyislands.social.Visits.go(service, player, p, displayName(p));
                    return;
                }
            } else {
                status = "That island is gone.";
            }
        } else if (a.startsWith("vote:")) {
            IslandPlot p = service.registry().findById(a.substring(5)).orElse(null);
            if (p == null) {
                status = "That island is gone.";
            } else {
                String refusal = VoteService.castVote(String.valueOf(player.getUuid()), p);
                status = refusal != null ? refusal : "Your vote this week goes to " + p.ownerName() + "'s island.";
                if (refusal == null) VoteService.thank(player);   // draft 21
            }
        }
        redraw();   // it also keeps the page number inside the list
        OpenPages.stepped(this, was);
    }
}
