package com.skyislands.moderation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * File helpers for the moderation files. Every write runs on one background thread, so commands and
 * ECS systems (often on the world thread) never wait for the disk. Writes are tmp-file + atomic move.
 */
final class ModIO {

    static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    static final String PREFIX = "[Sky Islands] ";

    private static ExecutorService writer = newWriter();

    private ModIO() {
    }

    private static ExecutorService newWriter() {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Moderation-IO");
            t.setDaemon(true);
            return t;
        });
    }

    /** Runs a task on the background writer thread (never throws to the caller). */
    static synchronized void async(@Nonnull Runnable task) {
        if (writer.isShutdown()) writer = newWriter();
        writer.execute(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Moderation file task failed");
            }
        });
    }

    /** Saves the JSON the supplier builds (built on the caller's thread, written in the background). */
    static void saveJsonAsync(@Nullable Path file, @Nonnull Supplier<JsonElement> json) {
        if (file == null) return;
        String text = GSON.toJson(json.get());
        async(() -> writeAtomic(file, text));
    }

    static void writeAtomic(@Nonnull Path file, @Nonnull String text) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save " + file.getFileName());
        }
    }

    static void appendLinesAsync(@Nullable Path file, @Nonnull List<String> lines) {
        if (file == null || lines.isEmpty()) return;
        List<String> copy = List.copyOf(lines);
        async(() -> {
            try {
                Files.createDirectories(file.getParent());
                Files.write(file, copy, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write " + file.getFileName());
            }
        });
    }

    /** Reads a JSON object file; null if missing. A broken file is logged and treated as empty. */
    @Nullable
    static JsonObject readObject(@Nullable Path file) {
        if (file == null || !Files.exists(file)) return null;
        try {
            JsonElement el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + file.getFileName()
                    + "; starting with it empty (the broken file is kept as .broken).");
            try {
                Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // best effort
            }
            return null;
        }
    }

    /** Waits a little for pending writes (plugin shutdown). */
    static synchronized void flush() {
        writer.shutdown();
        try {
            writer.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ small helpers

    static String ago(long millis) {
        long s = Math.max(0, (System.currentTimeMillis() - millis) / 1000);
        if (s < 60) return s + "s ago";
        if (s < 3600) return (s / 60) + "m ago";
        if (s < 86_400) return (s / 3600) + "h ago";
        return (s / 86_400) + "d ago";
    }

    /** Uppercase-insensitive UUID parse, or null. */
    @Nullable
    static String uuidOrNull(@Nonnull String s) {
        try {
            return java.util.UUID.fromString(s.trim()).toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
