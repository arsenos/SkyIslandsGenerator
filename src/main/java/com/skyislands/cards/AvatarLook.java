package com.skyislands.cards;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.PlayerSkin;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.cosmetics.CosmeticRegistry;
import com.hypixel.hytale.server.core.cosmetics.CosmeticsModule;
import com.hypixel.hytale.server.core.cosmetics.PlayerSkinGradientSet;
import com.hypixel.hytale.server.core.cosmetics.PlayerSkinPart;
import com.hypixel.hytale.server.core.cosmetics.PlayerSkinPartTexture;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Pull #31: what a player wears, as pieces for {@link AvatarPainter}. */
final class AvatarLook {
    private AvatarLook() {
    }

    /** Draws an online player; null when they aren't here or the game's files can't be read. Waits for the world: never on a world thread. */
    @Nullable
    static BufferedImage paint(@Nonnull UUID player, int size) {
        try {
            PlayerSkin skin = skin(player);
            CosmeticsModule cosmetics = CosmeticsModule.get();
            return skin == null || cosmetics == null ? null : AvatarPainter.paint(parts(skin, cosmetics.getRegistry()), AvatarLook::file, size);
        } catch (Exception | LinkageError e) {
            Cards.LOG.at(java.util.logging.Level.WARNING).withCause(e).log("[SkyIslands] The avatar of " + player + " can't be drawn.");
            return null;
        }
    }

    private static PlayerSkin skin(UUID player) throws Exception {
        PlayerRef p = Universe.get().getPlayer(player);
        World world = p == null || p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
        if (world == null) return null;
        CompletableFuture<PlayerSkin> out = new CompletableFuture<>();
        world.execute(() -> {
            try {
                Ref<EntityStore> ref = p.getReference();
                PlayerSkinComponent c = ref == null || !ref.isValid() ? null
                        : (PlayerSkinComponent) ref.getStore().getComponent(ref, PlayerSkinComponent.getComponentType());
                out.complete(c == null ? null : c.getPlayerSkin());
            } catch (RuntimeException e) {
                out.complete(null);
            }
        });
        return out.get(5, TimeUnit.SECONDS);
    }

    /** Whether a player can be drawn on this server: tries it on one that Hytale makes up. */
    static boolean works() {
        try {
            CosmeticsModule c = CosmeticsModule.get();
            return c != null && AvatarPainter.paint(parts(c.generateRandomSkin(new java.util.Random()), c.getRegistry()), AvatarLook::file, 32) != null;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    static byte[] file(String name) {
        CommonAsset a = CommonAssetRegistry.getByName(name);
        return a == null ? null : (byte[]) a.getBlob().join();
    }

    /** The body first, then everything on it, from the skin outward. */
    @Nonnull
    static List<AvatarPainter.Part> parts(@Nonnull PlayerSkin s, @Nonnull CosmeticRegistry r) {
        List<AvatarPainter.Part> out = new ArrayList<>();
        String[] body = s.bodyCharacteristic == null ? new String[0] : s.bodyCharacteristic.split("\\.", -1);
        String tone = body.length > 1 ? body[1] : null;
        add(out, r, r.getBodyCharacteristics(), s.bodyCharacteristic, tone);
        if (out.isEmpty()) return out;
        add(out, r, r.getFaces(), s.face, tone);
        add(out, r, r.getEars(), s.ears, tone);
        add(out, r, r.getMouths(), s.mouth, tone);
        add(out, r, r.getSkinFeatures(), s.skinFeature, tone);
        add(out, r, r.getEyes(), s.eyes, tone);
        add(out, r, r.getEyebrows(), s.eyebrows, tone);
        add(out, r, r.getUnderwear(), s.underwear, tone);
        add(out, r, r.getPants(), s.pants, tone);
        add(out, r, r.getUndertops(), s.undertop, tone);
        add(out, r, r.getOverpants(), s.overpants, tone);
        add(out, r, r.getGloves(), s.gloves, tone);
        add(out, r, r.getOvertops(), s.overtop, tone);
        add(out, r, r.getCapes(), s.cape, tone);
        add(out, r, r.getFacialHairs(), s.facialHair, tone);
        add(out, r, r.getHaircuts(), haircut(s, r), tone);
        add(out, r, r.getEarAccessories(), s.earAccessory, tone);
        add(out, r, r.getFaceAccessories(), s.faceAccessory, tone);
        add(out, r, r.getHeadAccessories(), s.headAccessory, tone);
        return out;
    }

    /** Under a hat the game shows flatter hair, or none at all. */
    private static String haircut(PlayerSkin s, CosmeticRegistry r) {
        if (s.haircut == null || s.headAccessory == null) return s.haircut;
        PlayerSkinPart hat = (PlayerSkinPart) r.getHeadAccessories().get(s.headAccessory.split("\\.", -1)[0]);
        if (hat == null) return s.haircut;
        String[] id = s.haircut.split("\\.", -1);
        PlayerSkinPart hair = (PlayerSkinPart) r.getHaircuts().get(id[0]);
        return switch (hat.getHeadAccessoryType()) {
            case FullyCovering -> null;
            case HalfCovering -> hair != null && hair.doesRequireGenericHaircut() && id.length > 1 ? "Generic" + hair.getHairType() + "." + id[1] : s.haircut;
            default -> s.haircut;
        };
    }

    /** {@code id}: "Piece.Color" or "Piece.Color.Variant"; a face, ears or a mouth is only "Piece" and has the color of the skin. */
    private static void add(List<AvatarPainter.Part> out, CosmeticRegistry r, Map<?, ?> all, String id, String tone) {
        if (id == null) return;
        String[] p = id.split("\\.", -1);
        PlayerSkinPart part = (PlayerSkinPart) all.get(p[0]);
        if (part == null) return;
        String color = p.length > 1 && !p[1].isEmpty() ? p[1] : tone;
        String model = part.getModel(), gray = part.getGreyscaleTexture();
        Map<?, ?> own = part.getTextures();
        if (part.getVariants() != null) {
            PlayerSkinPart.Variant v = (PlayerSkinPart.Variant) part.getVariants().get(p.length > 2 ? p[2] : null);
            if (v == null) return;
            model = v.getModel();
            gray = v.getGreyscaleTexture();
            own = v.getTextures();
        }
        PlayerSkinPartTexture texture = own == null || color == null ? null : (PlayerSkinPartTexture) own.get(color);
        PlayerSkinGradientSet set = part.getGradientSet() == null ? null : (PlayerSkinGradientSet) r.getGradientSets().get(part.getGradientSet());
        PlayerSkinPartTexture row = set == null || color == null ? null : (PlayerSkinPartTexture) set.getGradients().get(color);
        if (model == null) return;
        if (texture != null) out.add(new AvatarPainter.Part(model, texture.getTexture(), null));
        else if (gray != null) out.add(new AvatarPainter.Part(model, gray, row == null ? null : row.getTexture()));
    }
}
