package tk.glucodata;

/** Shared by the legacy canvas and mobile Kotlin widget renderers. */
public final class WidgetAppearance {
    private WidgetAppearance() {}

    public static String skin(android.content.Context context) {
        var prefs = context.getSharedPreferences("glucokin_design", android.content.Context.MODE_PRIVATE);
        return prefs.getString("WIDGETS", prefs.getString("APP", "CLASSIC"));
    }

    public static int surface(String skin, boolean night) {
        if ("AMOLED".equals(skin)) return 0xFF000000;
        if ("CONTRAST".equals(skin)) return night ? 0xFF000000 : 0xFFFFFFFF;
        return night ? 0xFF1C1B1F : 0xFFF7F2FA;
    }

    public static int foreground(String skin, boolean night, int fallback) {
        if ("AMOLED".equals(skin)) return 0xFFFFFFFF;
        if ("CONTRAST".equals(skin)) return night ? 0xFFFFFFFF : 0xFF000000;
        return fallback;
    }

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
