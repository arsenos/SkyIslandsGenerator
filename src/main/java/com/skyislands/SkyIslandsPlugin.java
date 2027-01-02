package com.skyislands;

import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.IWorldGenProvider;
import com.skyislands.build.IslandBuilder;
import com.skyislands.command.CreateIslandCommand;
import com.skyislands.command.IslandAdminCommand;
import com.skyislands.command.IslandCommand;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.IslandRegistryHolder;
import com.skyislands.grid.IslandStorage;
import com.skyislands.grid.PlayerLimits;
import com.skyislands.grid.SkyConfig;
import com.skyislands.grid.SkyGrid;
import com.skyislands.worldgen.SkyIslandsWorldGenProvider;

import javax.annotation.Nonnull;
import java.util.List;

public class SkyIslandsPlugin extends JavaPlugin {

    /** Shown in the server log at startup, so you can tell which jar is running. Keep in step with manifest.json. */
    public static final String VERSION = "0.42.0 (Pull #62)";

    private IslandService service;
    private IslandBuilder builder;

    public SkyIslandsPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        getLogger().atInfo().log("Loading SkyIslandsGenerator " + VERSION + "...");

        // 0. Settings (config.json), before anything reads them.
        try {
            SkyConfig.load(getDataDirectory().resolve("config.json"));
            getLogger().atInfo().log("Random island width " + SkyGrid.RANDOM_WIDTH_MIN + "-" + SkyGrid.RANDOM_WIDTH_MAX
                    + ", max " + SkyGrid.MAX_PLAYER_ISLAND_WIDTH + ", " + SkyGrid.MAX_ISLANDS_PER_PLAYER + " islands per player");
        } catch (Exception e) {
            throw new IllegalStateException("Could not read config.json. Fix or move the file and restart.", e);
        }

        // 1. Load saved islands before any world (and so the generator) starts.
        IslandRegistry registry = IslandRegistryHolder.get();
        IslandStorage storage = new IslandStorage(getDataDirectory().resolve("islands.json"));
        try {
            List<IslandPlot> loaded = storage.load();
            registry.loadAll(loaded);
            getLogger().atInfo().log("Loaded " + loaded.size() + " islands from " + storage.file());
        } catch (Exception e) {
            // Don't start with an empty list: new islands could be placed on top of existing ones.
            throw new IllegalStateException("Could not read " + storage.file() + ". Fix or move the file and restart.", e);
        }
        registry.ensureStarterPlot();
        com.skyislands.grid.Realms.init(getDataDirectory(), registry.allPlots());
        try {
            com.skyislands.protect.IslandFlags.load(getDataDirectory().resolve("island-flags.json"))
                    .keepOldDefaults(registry.allPlots().stream().map(com.skyislands.grid.IslandPlot::id).toList());
        } catch (Exception e) {
            throw new IllegalStateException("Could not read island-flags.json. Fix or move the file and restart.", e);
        }
        com.skyislands.protect.ProtectionConfig.load(getDataDirectory().resolve("protection.json"));
        com.skyislands.protect.Partners.load(getDataDirectory(), registry);
        com.skyislands.protect.ProtectionSystems.registerAll(getEntityStoreRegistry(),
                new com.skyislands.protect.IslandProtection(registry));

        PlayerLimits limits = new PlayerLimits(getDataDirectory().resolve("player-limits.json"));
        try {
            limits.load();
        } catch (Exception e) {
            throw new IllegalStateException("Could not read player-limits.json. Fix or move the file and restart.", e);
        }

        builder = new IslandBuilder();
        service = new IslandService(registry, storage, builder, limits);
        // Pull #21: "Use my last island" in the creator
        com.skyislands.grid.LastIslands lastIslands = new com.skyislands.grid.LastIslands(getDataDirectory().resolve("last-islands.json"));
        try {
            lastIslands.load();
        } catch (Exception e) {
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("[SkyIslands] Could not read last-islands.json; players' last islands start over.");
        }
        service.setLastIslands(lastIslands);
        registry.setChangeListener(service::save);
        service.save();
        com.skyislands.social.Fr.install(this);                 // batch 13: French for chat messages
        com.skyislands.welcome.WelcomeService.install(this);   // first-join welcome, starter kit, /rules
        com.skyislands.moderation.ChatFilter.install(this);    // chat word filter, anti-spam, mutes
        com.skyislands.moderation.ModBans.install(getDataDirectory());   // Pull #22, item 7: a Moderator's temporary bans
        com.skyislands.economy.Bounties.install(this);         // weekly Sky Bounties
        com.skyislands.season.Seasons.load(getDataDirectory());   // Pull #62, before the vote: it asks for the themes
        com.skyislands.vote.VoteService.install(this, service);
        com.skyislands.lore.ShrineService.install(this, service);
        com.skyislands.events.SkyEvents.install(this, service);
        com.skyislands.licence.IslandLicences.install(this, service, getEntityStoreRegistry());   // Pull #17: island licence
        com.skyislands.eggs.AnimalEggs.install(this, service);   // Pull #21
        com.skyislands.ride.RideService.install(this, service);
        com.skyislands.command.OwnCommands.whenAllReady(this);
        com.skyislands.hub.Spots.install(getDataDirectory(), service);   // Pull #31: lobby, market and landing picked in the game
        com.skyislands.film.Films.install(this, service);   // Pull #39: films with the game's own camera
        com.skyislands.arrival.ArrivalService.install(this, service);   // first-join flying-boat arrival + Welcome page
        com.skyislands.checklist.ChecklistService.install(this, service);   // staff only: /testlist, the Testing Checklist; for everybody: the bug report key
        com.skyislands.social.SocialService.install(this, service);    // batch 11: languages, stats, AFK, tips, restart...
        com.skyislands.moderation.Moderation.install(this, service);    // grief log, trust levels, bans, reports
        com.skyislands.cards.Cards.install(this, service);              // Pull #22: Character Cards and Island Cards
        com.skyislands.social.VoiceChat.turnOn();                       // Pull #22: Hytale's nearby voice chat stays on
        com.skyislands.build.OldWater.install(getDataDirectory(), service);   // Pull #35: lava left in the sky by islands deleted long ago
        com.skyislands.whales.SkyWhales.install(this, service);
        com.skyislands.balloons.BalloonService.install(this, service);
        com.skyislands.hub.HubService.install(this, service);
        // Pull #37: every island's shape is calculated in the background when the server is up, not while somebody plays
        getEventRegistry().register(com.hypixel.hytale.server.core.event.events.BootEvent.class, event -> com.skyislands.worldgen.ShaperCache.warm(service.registry().allPlots()));
        com.skyislands.lobby.LobbyBoards.install(this, service);        // batch 12: landing circle + lobby boards
        com.skyislands.social.NoticeBoard.start(getDataDirectory());   // job 100: before the boards make their pictures at the start
        com.skyislands.market.MarketService.install(this, service);     // player market stalls
        com.skyislands.market.MarketService.registerSystems(getEntityStoreRegistry());
        com.skyislands.market.StallSetup.install(this);                 // batch 12: stalls set up by hand + rent signs
        com.skyislands.events.WorldEventGuard.install(this);            // batch 13: no raids in the island world
        com.skyislands.market.StallSetup.registerSystems(getEntityStoreRegistry());
        com.skyislands.clouds.CloudService.install(this, service);
        com.skyislands.wind.WindService.install(this, service);
        com.skyislands.ambient.FireflyService.install(this, service);
        com.skyislands.ghosts.WildGhosts.install(getDataDirectory());
        com.skyislands.lobby.LobbyClock.install(getDataDirectory());
        com.skyislands.lobby.LobbyPieces.install(getDataDirectory());
        com.skyislands.portals.WorldPortal.install(getDataDirectory());
        com.skyislands.ambient.DayLife.install();                        // Pull #39: leaves and butterflies
        com.skyislands.music.IslandMusic.install(this);                 // Pull #39
        com.skyislands.prompts.ActionPrompts.install();                 // Pull #45: key hints at the bottom right
        com.skyislands.social.BestVoted.install(getDataDirectory());    // Pull #39: the best voted islands on Discord
        com.skyislands.portals.PortalService.install(this, service);
        com.skyislands.mounts.Mounts.install(this, service);   // the 6 flying mounts
        com.skyislands.portals.BossLoot.install(this);
        com.skyislands.lore.ShrineService.hintProvider = i -> {
            var s = service.registry().starter();
            return s == null ? null : com.skyislands.portals.PortalHints.hintFor(i, null, s.centerWorldX(), s.centerWorldZ());
        };

        // 2. World generator, selectable in a world's config as "SkyIslands".
        IWorldGenProvider.CODEC.register(
                SkyIslandsWorldGenProvider.TYPE_ID,
                SkyIslandsWorldGenProvider.class,
                SkyIslandsWorldGenProvider.CODEC
        );

        // 3. Commands and events.
        // Pull #22: through OwnCommands, so a name that another command takes later can be taken back in start()
        own(() -> new IslandCommand(service));
        own(() -> new IslandCommand(service, "i", "Short for /island"));   // a second copy of the same command tree
        com.skyislands.command.MenuKey.install(this, service);              // Pull #30: the I key, the same as /i
        own(() -> new CreateIslandCommand(service));
        own(() -> new IslandAdminCommand(service));
        own(com.skyislands.market.MarketCommand::new);
        own(() -> new com.skyislands.command.UnstuckCommand(service));
        own(com.skyislands.social.LangCommand::new);
        own(com.skyislands.social.PlayerCommands.Title::new);
        own(com.skyislands.social.PlayerCommands.AchievementsCmd::new);
        own(com.skyislands.social.PlayerCommands.Stats::new);
        own(com.skyislands.social.PlayerCommands.ChecklistCmd::new);
        own(com.skyislands.social.PlayerCommands.FriendsCmd::new);   // Pull #33
        own(com.skyislands.social.PlayerCommands.IslandChatCmd::new);
        own(() -> new com.skyislands.social.PlayerCommands.LanguageChatCmd("chat"));   // Pull #14
        for (String chat : new String[]{"en", "fr", "all"}) own(() -> new com.skyislands.social.PlayerCommands.TalkCmd(chat));   // Pull #21
        own(com.skyislands.social.ChatKeys.DmCmd::new);       // Pull #49: private messages
        own(com.skyislands.social.ChatKeys.WindowCmd::new);   // Pull #49: the chat window
        com.skyislands.social.ChatKeys.install(this);
        own(com.skyislands.moderation.ReportCommands.Report::new);
        own(com.skyislands.moderation.ReportCommands.Bug::new);   // Pull #38
        own(com.skyislands.moderation.ReportCommands.ReportsCmd::new);
        own(com.skyislands.moderation.ModCommand::new);   // Pull #22
        own(com.skyislands.mounts.MountCommand::new);
        PlayerJoinListener joinListener = new PlayerJoinListener(service);
        getEventRegistry().registerGlobal(PlayerReadyEvent.class, joinListener::onPlayerReady);
    }

    private void own(java.util.function.Supplier<com.hypixel.hytale.server.core.command.system.AbstractCommand> command) {
        com.skyislands.command.OwnCommands.register(this, command);
    }

    @Override
    protected void start() {
        com.skyislands.command.OwnCommands.takeBack(this);
        com.skyislands.licence.IslandLicences.itemsLoaded();
        builder.start();
        com.skyislands.worldgen.IslandWorldMaker.install(service);   // Pull #14 (item 20): no island world? make one
        getLogger().atInfo().log("SkyIslandsGenerator " + VERSION + " is running.");
    }

    @Override
    protected void shutdown() {
        com.skyislands.worldgen.IslandWorldMaker.stop();
        com.skyislands.prompts.ActionPrompts.stop();
        com.skyislands.vote.VoteService.stop();
        com.skyislands.lore.ShrineService.stop();
        com.skyislands.events.SkyEvents.stop();
        com.skyislands.licence.IslandLicences.stop();
        com.skyislands.checklist.ErrorTail.stop();
        com.skyislands.whales.SkyWhales.stop();
        com.skyislands.balloons.BalloonService.stop();
        com.skyislands.clouds.CloudService.stop();
        com.skyislands.hub.HubService.stop();
        com.skyislands.lobby.LobbyBoards.stop();
        com.skyislands.portals.BossLoot.stop();
        com.skyislands.portals.PortalService.stop();
        com.skyislands.market.MarketService.stop();
        com.skyislands.market.StallSetup.stop();
        com.skyislands.events.WorldEventGuard.stop();
        com.skyislands.cards.Cards.stop();
        com.skyislands.build.OldWater.stop();
        com.skyislands.social.SocialService.stop();
        com.skyislands.moderation.Moderation.stop();
        com.skyislands.arrival.ArrivalService.stop();
        com.skyislands.film.Films.stop();
        com.skyislands.music.IslandMusic.stop();
        com.skyislands.ambient.DayLife.stop();
        com.skyislands.social.BestVoted.stop();
        com.skyislands.ghosts.WildGhosts.stop();
        com.skyislands.lobby.LobbyClock.stop();
        com.skyislands.portals.WorldPortal.stop();
        com.skyislands.mounts.Mounts.stop();   // before the rides: its riders get off first
        com.skyislands.ride.RideService.stop();
        if (builder != null) {
            builder.shutdown();
        }
        if (service != null) {
            service.save();
        }
    }
}
