package tk.glucodata;

/** Shared by the legacy canvas and mobile Kotlin widget renderers. */
public final class WidgetAppearance {
    private WidgetAppearance() {}

    public static int resolve(String skin, String key, int saved) {
        switch (key) {
            case "opacity":
                if ("CONTRAST".equals(skin) || "AMOLED".equals(skin)) return 100;
                if ("GLASS".equals(skin)) return Math.min(60, saved);
                break;
            case "cornerRadiusDp":
                switch (skin) {
                    case "YOU": return 24;
                    case "AMOLED": return 16;
                    case "EXPRESSIVE": return 36;
                    case "MINIMAL": return 6;
                    case "GLASS": return 28;
                }
                break;
            case "primaryFontWeight":
                if ("CONTRAST".equals(skin) || "EXPRESSIVE".equals(skin)) return Math.max(700, saved);
                break;
            case "secondaryFontWeight":
                if ("CONTRAST".equals(skin)) return Math.max(600, saved);
                break;
        }
        return saved;
    }
}
