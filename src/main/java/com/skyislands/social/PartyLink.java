package com.skyislands.social;

import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Pull #49: who is in a player's party. The parties belong to the PartyPro mod. Only the name of its door is known ({@code PartyProAPI.getPartyMembers}), so
 * it's looked up by name in that mod; when it isn't found, the PARTY tab says so and nothing else changes. <b>Not tried with the real mod.</b>
 */
final class PartyLink {

    private static volatile boolean looked;
    private static volatile Method members;
    private static volatile Object on;

    private PartyLink() {
    }

    /** False: no PartyPro here, or another version of it. */
    static boolean there() {
        look();
        return members != null;
    }

    /** Everybody in the party, the player too. Empty: in no party. */
    @Nonnull
    static Set<UUID> of(@Nonnull PlayerRef p) {
        Set<UUID> out = new LinkedHashSet<>();
        if (!there()) return out;
        try {
            Object arg = members.getParameterTypes()[0] == UUID.class ? p.getUuid() : members.getParameterTypes()[0] == String.class ? p.getUuid().toString() : p;
            Object got = members.invoke(on, arg);
            if (got instanceof java.util.Optional<?> o) got = o.orElse(null);
            if (got instanceof Object[] a) got = java.util.Arrays.asList(a);
            if (got instanceof Iterable<?> all) for (Object m : all) {
                UUID id = m instanceof UUID u ? u : m instanceof PlayerRef r ? r.getUuid() : m instanceof String s ? id(s) : null;
                if (id != null) out.add(id);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] PartyPro didn't say who is in the party");
        }
        return out;
    }

    @Nullable
    private static UUID id(String s) {
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static synchronized void look() {
        if (looked) return;
        looked = true;
        try {
            for (PluginBase mod : HytaleServer.get().getPluginManager().getPlugins()) {
                if (!mod.getName().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z]", "").contains("partypro")) continue;
                String pack = mod.getClass().getPackageName();
                while (true) {
                    for (String in : new String[]{"", ".api", ".API"}) if (found(mod, pack + in + ".PartyProAPI")) return;
                    int dot = pack.lastIndexOf('.');
                    if (dot < 0) break;
                    pack = pack.substring(0, dot);
                }
                SocialStore.LOG.at(Level.INFO).log("[SkyIslands] PartyPro is here, but not the part that tells who is in a party. The PARTY chat stays off.");
            }
        } catch (RuntimeException | LinkageError e) {
            SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] No party mod");
        }
    }

    private static boolean found(PluginBase mod, String name) {
        try {
            Class<?> c = Class.forName(name, true, mod.getClass().getClassLoader());
            for (Method m : c.getMethods()) {
                if (!m.getName().equals("getPartyMembers") || m.getParameterCount() != 1) continue;
                Class<?> arg = m.getParameterTypes()[0];
                if (arg != UUID.class && arg != String.class && !arg.isAssignableFrom(PlayerRef.class)) continue;
                if (!Modifier.isStatic(m.getModifiers())) {
                    for (String get : new String[]{"getInstance", "get"}) {
                        try {
                            on = c.getMethod(get).invoke(null);
                            break;
                        } catch (ReflectiveOperationException e) {
                            // the other name
                        }
                    }
                    if (on == null) continue;
                }
                members = m;
                SocialStore.LOG.at(Level.INFO).log("[SkyIslands] The PARTY chat uses PartyPro.");
                return true;
            }
        } catch (ClassNotFoundException e) {
            // not there
        }
        return false;
    }
}
