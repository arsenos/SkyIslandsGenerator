#!/bin/bash
# tests.sh [class ...]   Runs tools/pull-22-tests, side by side. Build first.
. "$(dirname "$0")/_jdk.sh"
M="build/classes/java/main;libs/HytaleServer.jar"
mkdir -p build/pull22-tests
rm -rf build/pull22-tests; mkdir -p build/pull22-tests   # else a test that doesn't compile runs its old version
"$J/bin/javac" -nowarn -cp "$M" -d build/pull22-tests tools/pull-22-tests/*.java > "$OUT/skytest-javac.txt" 2>&1 || { grep -A2 'error' "$OUT/skytest-javac.txt"; echo "FAIL: the tests don't compile, none were run"; exit 1; }
[ $# -gt 0 ] || set -- com.skyislands.command.CommandsTest com.skyislands.command.FrenchCommandsTest com.skyislands.social.FrenchTest AssetsTest com.skyislands.worldgen.TerrainTest \
  com.skyislands.portals.LogicTest com.skyislands.social.DiscordTest com.skyislands.cards.CardsTest com.skyislands.cards.PicturesTest RandomizeTest \
  com.skyislands.moderation.ModTimeTest com.skyislands.moderation.ModMuteTest com.skyislands.market.MarketMoneyTest com.skyislands.checklist.ChecklistTest MenuFrenchTest com.skyislands.social.NextMenuTest com.skyislands.social.BorderTest com.skyislands.command.GuideTest com.skyislands.ride.HopTest com.skyislands.cards.AvatarTest com.skyislands.hub.SpotsTest com.skyislands.social.FriendsTest com.skyislands.lobby.BoardsTest com.skyislands.build.PaceTest com.skyislands.moderation.TicketsTest com.skyislands.vote.ContestTest com.skyislands.film.FilmTest com.skyislands.social.GuestBookTest com.skyislands.social.BestVotedTest com.skyislands.social.ChatKeysTest com.skyislands.moderation.SwitchTest com.skyislands.prompts.PromptsTest com.skyislands.music.TurnsTest com.skyislands.music.LoudnessTest
for c in "$@"; do ( s=$SECONDS;
  timeout 240 "$J/bin/java" -cp "build/pull22-tests;build/resources/main;$M" "$c" > "$OUT/skytest-$c.txt" 2>&1; code=$?
  echo "$c: exit $code, $(grep -c '^ok' "$OUT/skytest-$c.txt") ok, $(grep -c '^FAIL' "$OUT/skytest-$c.txt") FAIL, $((SECONDS-s)) s"
  grep '^FAIL\|^Exception' "$OUT/skytest-$c.txt" | head -10
) & done; wait
