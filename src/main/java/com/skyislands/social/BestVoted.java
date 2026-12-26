package com.skyislands.social;

import com.skyislands.cards.Cards;
import com.skyislands.lobby.LobbyBoards;
import com.skyislands.vote.VoteService;

import javax.annotation.Nonnull;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Pull #39: every ten minutes, tells {@link BestVotedPost} how the vote stands. On a thread of its own, so a slow Discord holds nothing up. */
public final class BestVoted {

    private static ScheduledExecutorService worker;

    private BestVoted() {
    }

    public static synchronized void install(@Nonnull Path dataDir) {
        if (worker != null) return;
        BestVotedPost post = new BestVotedPost(dataDir.resolve(BestVotedPost.LINK_FILE), line -> SocialStore.LOG.at(Level.INFO).log("[SkyIslands] " + line), FeaturePosts.WEBHOOK);
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-BestVoted");
            t.setDaemon(true);
            return t;
        });
        worker.scheduleWithFixedDelay(() -> {
            try {
                List<BestVotedPost.Place> best = new ArrayList<>();
                for (VoteService.Entry e : VoteService.ranking()) {
                    if (best.size() == 3) break;
                    Path f = Cards.pictureOf(e.plot().id());
                    best.add(new BestVotedPost.Place(LobbyBoards.islandName(e.plot(), 0, false), LobbyBoards.islandName(e.plot(), 0, true), e.plot().ownerName(), e.votes(),
                            f == null ? null : Files.readAllBytes(f)));
                }
                post.sync(best, VoteService.theme().name(false), VoteService.theme().name(true));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception | LinkageError e) {
                SocialStore.LOG.at(Level.WARNING).log("[SkyIslands] The best voted islands could not go to Discord (" + e.getClass().getSimpleName() + ")");
            }
        }, 60, 600, TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
    }
}
