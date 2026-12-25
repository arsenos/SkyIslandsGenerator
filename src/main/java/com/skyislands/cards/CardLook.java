package com.skyislands.cards;

/**
 * Pull #22: how a card looks. The owner picks both from a list: the mood of an Island Card and the frame of a character.
 * The names are saved in cards.json, so never rename a value; an unknown or missing one becomes the first.
 *
 * <p>{@code label} and {@code about} are the English texts of the menu (French in fr-ui.txt). {@code color} is the look's
 * main colour, for the plain box that is used if Hytale can't show the frame pictures.
 */
public final class CardLook {

    /** NONE = plain navy and gold. */
    public enum Mood {
        NONE("No mood", "Plain navy and gold", 0xE2B65B),
        COZY("Cozy", "Orange, with a lantern and bricks", 0xF2A541),
        SPOOKY("Spooky", "Purple, with a bat and spider webs", 0xA97BFF),
        WILD("Wild", "Green, with a leaf and vines", 0x5CCB7F),
        MYSTERIOUS("Mysterious", "Blue, with an eye and mist", 0x4FA3FF),
        CHEERFUL("Cheerful", "Yellow, with a sun and confetti", 0xFFD23F),
        DREAMY("Dreamy", "Pink, with a moon and clouds", 0xFF93C9),
        GRIM("Grim", "Dark red, with a skull and cracks", 0xC23B3B),
        PEACEFUL("Peaceful", "Sea green, with a lotus and small waves", 0x4FD0C5),
        LONELY("Lonely", "Gray blue, with a drop and rain", 0x9FB0C8),
        FROSTY("Frosty", "Ice blue, with a snowflake and icicles", 0xA8E6FF),
        REGAL("Regal", "Cream and wine, with a crown and diamonds", 0xF3E2B0),
        ROWDY("Rowdy", "Copper, with a mug and wide stripes", 0xE8743B);

        public final String label, about;
        public final int color;

        Mood(String label, String about, int color) {
            this.label = label;
            this.about = about;
            this.color = color;
        }
    }

    public enum Frame {
        GOLDEN("Golden", 0xE2B65B),
        WOODEN("Wooden", 0x8E5E34),
        STONE("Stone", 0x8B93A3),
        LEAFY("Leafy", 0x4C9A55),
        CRYSTAL("Crystal", 0x6FC9F2),
        CLOUDY("Cloudy", 0xDCE9F5);

        public final String label;
        public final int color;

        Frame(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    private CardLook() {
    }

    /** The mood with this saved name, else NONE. */
    public static Mood mood(String name) {
        for (Mood m : Mood.values()) if (m.name().equals(name)) return m;
        return Mood.NONE;
    }

    /** The frame with this saved name, else GOLDEN. */
    public static Frame frame(String name) {
        for (Frame f : Frame.values()) if (f.name().equals(name)) return f;
        return Frame.GOLDEN;
    }
}
