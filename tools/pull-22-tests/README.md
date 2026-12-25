# Tests for the plain Java parts of Pull #22
They need no server. After `gradlew -q build`, from the repo's folder on Windows:

    javac -cp "build\classes\java\main;libs\HytaleServer.jar" -d build\pull22-tests tools\pull-22-tests\*.java
    java -cp "build\pull22-tests;build\classes\java\main;build\resources\main;libs\HytaleServer.jar" com.skyislands.social.DiscordTest

Then the same with `com.skyislands.cards.CardsTest`, `com.skyislands.cards.PicturesTest`, `RandomizeTest` and `com.skyislands.moderation.ModTimeTest` (the 7-day limit for `/mod tempban`). They ran here without the Hytale jar (small stand-ins instead); this command itself was
not tried on Windows. DiscordTest uses a pretend Discord on this computer and never the real one.

Round 3 (fixes): `com.skyislands.market.MarketMoneyTest` (the EssentialsPlus money adapter, with `FakeEconomyProvider` standing in for
EssentialsPlus: a slow answer is kept, a refusal is a failure, nothing blocks) and `com.skyislands.moderation.ModMuteTest` (names,
the reason clean-up, the chat mute that the voice follows, and the Moderator's saved temporary bans across a restart). Both print
"all ok". Run them with the same two commands as above, with the class names changed. The purchase and payout steps of
`MarketService` need the server and are not covered here.
