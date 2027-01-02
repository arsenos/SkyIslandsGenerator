package com.skyislands.hub;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.packets.worldmap.MapMarker;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapManager;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MapMarkerBuilder;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.portals.PortalService;
import com.skyislands.social.Fr;
import com.skyislands.social.SocialConfig;
import com.skyislands.worldgen.ShaperCache;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #26: gear markers on Hytale's own map (M) and compass: the Starter Lobby, the Market Island, the survival gate and the
 * player's own islands. {@code mapMarkers: false} in social.json takes them away.
 *
 * <p>The map asks often, once per player, so each player's list is made again at most every five seconds.
 */
final class SkyMarkers implements WorldMapManager.MarkerProvider {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String KEY = "skyislands";
    private static final long KEEP_MS = 5_000L;

    private record Kept(String world, long until, List<MapMarker> markers) {
    }

    private static boolean zoomFailed;
    private final IslandService service;
    private final Map<UUID, Kept> kept = new ConcurrentHashMap<>();
    private final Map<IslandPlot, double[]> spots = new ConcurrentHashMap<>();

    SkyMarkers(@Nonnull IslandService service) {
        this.service = service;
    }

    /** Every hub tick: a sky world that was loaded later gets the markers too. */
    void tick(@Nonnull List<World> skyWorlds) {
        long now = System.currentTimeMillis();
        kept.values().removeIf(k -> k.until < now);
        for (World w : skyWorlds) {
            WorldMapManager map = w.getWorldMapManager();
            if (map != null && map.getMarkerProviders().get(KEY) != this) map.addMarkerProvider(KEY, this);
            if (map != null) zoomOut(map);
        }
    }

    /**
     * Hytale's map (M) lets players zoom out to scale 32; a smaller number shows more of the sky at once. It stands in the settings every player gets on joining,
     * so it is changed there, and sent once more to who is on already.
     */
    private static void zoomOut(WorldMapManager map) {
        double want = SocialConfig.get().mapZoomOut;
        if (want <= 0) return;
        try {
            var packet = map.getWorldMapSettings().getSettingsPacket();
            float min = (float) Math.clamp(want, 8, 32);
            if (packet == null || packet.minScale == min || packet.maxScale <= min) return;   // the smallest must stay under the largest
            packet.minScale = min;
            map.sendSettings();
            LOG.at(Level.INFO).log("[SkyIslands] Hytale's map: players can zoom out to " + min + " now.");
        } catch (RuntimeException | LinkageError e) {
            if (!zoomFailed) LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Hytale's map keeps its own zoom (further errors hidden)");
            zoomFailed = true;
        }
    }

    @Override
    public void update(World world, Player player, MarkersCollector out) {
        if (!SocialConfig.get().mapMarkers) return;
        try {
            PlayerRef p = player.getPlayerRef();
            long now = System.currentTimeMillis();
            Kept k = kept.get(p.getUuid());
            if (k == null || k.until < now || !k.world.equals(world.getName())) {
                k = new Kept(world.getName(), now + KEEP_MS, markers(world, p));
                kept.put(p.getUuid(), k);
            }
            for (MapMarker m : k.markers) out.addIgnoreViewDistance(m);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Map markers skipped");
        }
    }

    private List<MapMarker> markers(World world, PlayerRef p) {
        List<MapMarker> out = new ArrayList<>();
        IslandPlot lobby = service.registry().starter(), market = HubService.tradingPlot();
        if (lobby != null) out.add(marker(p, "Lobby", "Lobby", "Starter Lobby", Spots.at(Spots.Kind.LOBBY)));
        if (market != null && market.built() || Spots.get(Spots.Kind.MARKET) != null) out.add(marker(p, "Market", "Market", "Sky Market", Spots.at(Spots.Kind.MARKET)));
        int[] gate = PortalService.lobbyGate(world);
        if (gate != null) out.add(marker(p, "Gate", "Gate", "Survival gate", new double[]{gate[0] + 0.5, gate[1], gate[2] + 0.5}));
        // the island this player marked on the world map, until they are there
        Compass.Marked marked = Compass.of(p.getUuid());
        if (marked != null) {
            IslandPlot to = service.registry().findById(marked.id()).orElse(null);
            org.joml.Vector3d at = p.getTransform() == null ? null : new org.joml.Vector3d(p.getTransform().getPosition());
            if (to == null || at != null && Math.hypot(at.x - marked.x(), at.z - marked.z()) < to.islandWidth() / 2.0 + 30) Compass.mark(p.getUuid(), null, "", 0, 0);
            else out.add(marker(p, "Marked", "Home", marked.name(), spot(to)));
        }
        String me = p.getUuid().toString();
        for (IslandPlot plot : service.registry().allPlots()) {
            if (!me.equals(plot.ownerUuid()) || !plot.built()) continue;
            out.add(marker(p, "Home-" + plot.id(), "Home", "Your island", spot(plot)));
        }
        return out;
    }

    private double[] spot(IslandPlot plot) {
        return spots.computeIfAbsent(plot, k -> ShaperCache.get(plot).spawnPoint());
    }

    private static MapMarker marker(PlayerRef p, String id, String picture, String name, double[] at) {
        return new MapMarkerBuilder("SkyIslands-" + id, "SkyIslands_" + picture + ".png", new Transform(at[0], at[1], at[2]))
                .withName(Fr.raw(p, name)).build();
    }
}
