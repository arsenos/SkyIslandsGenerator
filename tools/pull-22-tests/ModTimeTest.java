package com.skyislands.moderation;

/**
 * Pull #22, item 8: the time a Moderator may give for /mod tempban. Run like the others (see README).
 * Checks the parser and the 7-day limit only; no server needed.
 */
public final class ModTimeTest {

    private static int failures;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check("10m is 10 minutes", ModCommand.banMillis("10m") == 10 * 60_000L);
        check("2h is 2 hours", ModCommand.banMillis("2h") == 2 * 3_600_000L);
        check("7d is exactly the limit", ModCommand.banMillis("7d") == ModCommand.MAX_TEMP_BAN_MS);
        check("1w is 7 days (the limit)", ModCommand.banMillis("1w") == ModCommand.MAX_TEMP_BAN_MS);
        check("8d is over the limit", ModCommand.banMillis("8d") > ModCommand.MAX_TEMP_BAN_MS);
        check("30d is over the limit", ModCommand.banMillis("30d") > ModCommand.MAX_TEMP_BAN_MS);
        check("1mo is refused (not a form we read)", ModCommand.banMillis("1mo") == -1);
        check("1y is refused", ModCommand.banMillis("1y") == -1);
        check("empty is refused", ModCommand.banMillis("") == -1);
        check("letters only are refused", ModCommand.banMillis("forever") == -1);
        check("upper case is read", ModCommand.banMillis("7D") == ModCommand.MAX_TEMP_BAN_MS);
        check("spaces around are read", ModCommand.banMillis(" 1h ") == 3_600_000L);
        check("a 5 digit number is refused", ModCommand.banMillis("99999d") == -1);
        System.out.println(failures == 0 ? "all ok" : failures + " failed");
        if (failures != 0) System.exit(1);
    }
}
