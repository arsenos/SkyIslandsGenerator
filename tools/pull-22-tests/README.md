# Tests for the plain Java parts of Pull #22
They need no server. After `gradlew -q build`, from the repo's folder on Windows:

    javac -cp "build\classes\java\main;libs\HytaleServer.jar" -d build\pull22-tests tools\pull-22-tests\*.java
    java -cp "build\pull22-tests;build\classes\java\main;build\resources\main;libs\HytaleServer.jar" com.skyislands.social.DiscordTest

Then the same with `com.skyislands.cards.CardsTest`, `RandomizeTest` and `com.skyislands.moderation.ModTimeTest` (the 7-day limit for `/mod tempban`). They ran here without the Hytale jar (small stand-ins instead); this command itself was
not tried on Windows. DiscordTest uses a pretend Discord on this computer and never the real one.
