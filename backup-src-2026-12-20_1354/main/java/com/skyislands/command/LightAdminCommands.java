package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.build.LightTools;

import javax.annotation.Nonnull;

/** /islandadmin lightprobe|relight &lt;world&gt; &lt;x&gt; &lt;z&gt; ... - check and fix sky light (works from the console). */
public final class LightAdminCommands {

    private LightAdminCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull com.skyislands.IslandService service) {
        admin.addSubCommand(new Probe(service));
        admin.addSubCommand(new Relight());
        admin.addSubCommand(new TestIsland(service));
        admin.addSubCommand(new Rebuild(service));
        admin.addSubCommand(new CloudFillCmd(service));
    }

    /** /islandadmin rebuild <islandId> - run the builder again (for fresh islands with missing chunks; overwrites terrain). */
    /** /islandadmin cloudfill <world> <margin>: one-time cloud bed fill into old chunks around every island. */
    static final class CloudFillCmd extends CommandBase {
        private final com.skyislands.IslandService service;
        private final RequiredArg<String> worldArg;
        private final RequiredArg<Integer> marginArg;

        CloudFillCmd(com.skyislands.IslandService service) {
            super("cloudfill", "Fill the cloud bed into already generated chunks around every island: <world> <margin>");
            this.service = service;
            worldArg = withRequiredArg("world", "sky world name", ArgTypes.STRING);
            marginArg = withRequiredArg("margin", "blocks around each island", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            World w = world(ctx, ctx.get(worldArg));
            if (w == null) return;
            int margin = Math.clamp(ctx.get(marginArg), 0, 1500);
            IslandCommand.say(ctx, com.skyislands.build.CloudFill.start(service, w, margin));
        }
    }

    static final class Rebuild extends CommandBase {
        private final com.skyislands.IslandService service;
        private final RequiredArg<String> idArg;

        Rebuild(com.skyislands.IslandService service) {
            super("rebuild", "Run the island builder again over an island (fills empty chunks; overwrites terrain blocks)");
            this.service = service;
            idArg = withRequiredArg("island", "island id", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String id = ctx.get(idArg).trim();
            com.skyislands.grid.IslandPlot plot = null;
            for (var p : service.registry().allPlots()) if (p.id().equals(id)) { plot = p; break; }
            if (plot == null) { IslandCommand.say(ctx, "No island " + id); return; }
            World w = skyWorld(ctx);
            if (w == null) return;
            final World world = w;
            final com.skyislands.grid.IslandPlot target = plot;
            world.execute(() -> service.rebuild(world, target));
            IslandCommand.say(ctx, "Rebuilding " + id + " at " + plot.centerWorldX() + ", " + plot.centerWorldZ());
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] Rebuild queued for " + id);
        }
    }

    /** /islandadmin testisland <biome> <width> <x> <z> <ownerName> - a random island of one biome near a spot (console ok). */
    static final class TestIsland extends CommandBase {
        private final com.skyislands.IslandService service;
        private final RequiredArg<String> biomeArg;
        private final RequiredArg<Integer> widthArg;
        private final RequiredArg<Integer> xArg;
        private final RequiredArg<Integer> zArg;
        private final RequiredArg<String> ownerArg;

        TestIsland(com.skyislands.IslandService service) {
            super("testisland", "Build a random island of one biome near a spot: <biome> <width> <x> <z> <ownerName>");
            this.service = service;
            biomeArg = withRequiredArg("biome", "e.g. EMERALD_FOREST", ArgTypes.STRING);
            widthArg = withRequiredArg("width", "blocks", ArgTypes.INTEGER);
            xArg = withRequiredArg("x", "block x", ArgTypes.INTEGER);
            zArg = withRequiredArg("z", "block z", ArgTypes.INTEGER);
            ownerArg = withRequiredArg("owner", "online or known player name (owns the island)", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            com.skyislands.grid.CuratedBiome biome;
            try {
                biome = com.skyislands.grid.CuratedBiome.valueOf(ctx.get(biomeArg).trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                IslandCommand.say(ctx, "Unknown biome. Use one of " + java.util.Arrays.toString(com.skyislands.grid.CuratedBiome.values()));
                return;
            }
            World w = skyWorld(ctx);
            if (w == null) return;
            String ownerName = ctx.get(ownerArg);
            String ownerUuid = null;
            for (var p : service.registry().allPlots()) if (p.ownerName().equalsIgnoreCase(ownerName)) { ownerUuid = p.ownerUuid(); ownerName = p.ownerName(); break; }
            if (ownerUuid == null) { IslandCommand.say(ctx, "No island owner named " + ownerName + " found."); return; }
            int width = Math.clamp(ctx.get(widthArg), com.skyislands.grid.SkyGrid.MIN_ISLAND_WIDTH, com.skyislands.grid.SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
            long seed = java.util.concurrent.ThreadLocalRandom.current().nextLong();
            var b = com.skyislands.grid.IslandSettings.random(new java.util.Random(seed), width, width).toBuilder();
            b.width = width;
            b.primaryBiome = biome;
            var s = b.build().normalized();
            int x0 = ctx.get(xArg), z0 = ctx.get(zArg);
            String id = "island-" + ownerUuid.substring(0, 8) + "-" + Long.toString(System.currentTimeMillis(), 36);
            com.skyislands.grid.IslandPlot plot = null;
            outer:
            for (int ring = 0; ring <= 30; ring++) {
                for (int i = -ring; i <= ring; i++) {
                    for (int j = -ring; j <= ring; j++) {
                        if (Math.max(Math.abs(i), Math.abs(j)) != ring) continue;
                        plot = service.registry().createAndRegisterPlotAtBlock(id, ownerUuid, ownerName, seed, s, x0 + i * 100, z0 + j * 100);
                        if (plot != null) break outer;
                    }
                }
            }
            if (plot == null) { IslandCommand.say(ctx, "No free spot found near " + x0 + ", " + z0); return; }
            final World world = w;
            final com.skyislands.grid.IslandPlot built = plot;
            world.execute(() -> service.resumeBuildIfNeeded(world, built, false));
            String msg = "Test island " + id + " (" + biome + ", " + width + " wide, shape " + s.shape() + ", seed " + seed
                    + ") building at " + plot.centerWorldX() + ", " + plot.centerWorldZ() + " top Y " + s.topElevationY();
            IslandCommand.say(ctx, msg);
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] " + msg);
        }
    }

    /** The sky world players are in (several old sky worlds may be loaded); falls back to SkyIslandsClaude01. */
    private static World skyWorld(CommandContext ctx) {
        World cur = com.skyislands.IslandService.currentSkyWorld();
        if (cur != null) { IslandCommand.say(ctx, "Using world " + cur.getName()); return cur; }
        World best = null;
        int bestPlayers = -1;
        for (World cand : Universe.get().getWorlds().values()) {
            if (!com.skyislands.IslandService.isSkyWorld(cand)) continue;
            int n = cand.getPlayerCount();
            if (n > bestPlayers || (n == bestPlayers && cand.getName().equalsIgnoreCase("SkyIslandsClaude01"))) { best = cand; bestPlayers = n; }
        }
        if (best == null) IslandCommand.say(ctx, "No sky world loaded.");
        else IslandCommand.say(ctx, "Using world " + best.getName());
        return best;
    }

    private static World world(CommandContext ctx, String name) {
        World w = Universe.get().getWorld(name);
        if (w == null) IslandCommand.say(ctx, "No loaded world named " + name);
        return w;
    }

    static final class Probe extends CommandBase {
        private final RequiredArg<String> worldArg;
        private final RequiredArg<Integer> xArg;
        private final RequiredArg<Integer> zArg;

        private final com.skyislands.IslandService service;

        Probe(com.skyislands.IslandService service) {
            super("lightprobe", "Print heightmap and sky light at a column: <world> <x> <z>");
            worldArg = withRequiredArg("world", "world name", ArgTypes.STRING);
            xArg = withRequiredArg("x", "block x", ArgTypes.INTEGER);
            zArg = withRequiredArg("z", "block z", ArgTypes.INTEGER);
            this.service = service;
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            World w = world(ctx, ctx.get(worldArg));
            if (w == null) return;
            int x = ctx.get(xArg), z = ctx.get(zArg);
            for (var p : service.registry().plotsTouching(x, z, x, z)) {
                var sh = com.skyislands.worldgen.ShaperCache.get(p);
                var col = sh.column(x, z);
                String exp = col == null ? "no column" : "Y " + col.minY + ".." + col.maxY;
                int topId = 0, topY = -1;
                if (col != null) for (int y = col.maxY; y >= col.minY; y--) { int id = sh.blockAt(x, y, z, col); if (id > 0) { topId = id; topY = y; break; } }
                String line = "expected from " + p.id() + " (ready " + sh.isReady() + "): " + exp + ", top block id " + topId + " at Y " + topY;
                IslandCommand.say(ctx, line);
                com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] lightprobe " + line);
            }
            w.execute(() -> LightTools.probe(w, x, z, line -> {
                IslandCommand.say(ctx, line);
                com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] lightprobe " + line);
            }));
        }
    }

    static final class Relight extends CommandBase {
        private final RequiredArg<String> worldArg;
        private final RequiredArg<Integer> xArg;
        private final RequiredArg<Integer> zArg;
        private final RequiredArg<Integer> rArg;

        Relight() {
            super("relight", "Rebuild heightmaps and light around a spot: <world> <x> <z> <radius>");
            worldArg = withRequiredArg("world", "world name", ArgTypes.STRING);
            xArg = withRequiredArg("x", "block x", ArgTypes.INTEGER);
            zArg = withRequiredArg("z", "block z", ArgTypes.INTEGER);
            rArg = withRequiredArg("radius", "blocks", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            World w = world(ctx, ctx.get(worldArg));
            if (w == null) return;
            int x = ctx.get(xArg), z = ctx.get(zArg), r = Math.max(1, Math.min(1500, ctx.get(rArg)));
            w.execute(() -> {
                int n = LightTools.relightArea(w, x - r, z - r, x + r, z + r);
                String msg = "Relit " + n + " loaded chunk(s) around " + x + ", " + z + " in " + w.getName();
                IslandCommand.say(ctx, msg);
                com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] " + msg);
            });
        }
    }
}
