package tk.glucodata;

/** Shared by the legacy canvas and mobile Kotlin widget renderers. */
public final class WidgetAppearance {
    private WidgetAppearance() {}

    public static String skin(android.content.Context context) {
        var prefs = context.getSharedPreferences("glucokin_design", android.content.Context.MODE_PRIVATE);
        String style = text(prefs, "WIDGETS", text(prefs, "APP", "CLASSIC"));
        if ("AMOLED".equals(style)) style = "CLASSIC";
        return renderSkin(style, useBlackSurface(context));
    }

    public static String renderSkin(String style, boolean black) {
        return black && ("CLASSIC".equals(style) || "OCEAN".equals(style) || "CORAL".equals(style))
                ? "AMOLED" : style;
    }

    private static String text(android.content.SharedPreferences prefs, String key, String fallback) {
        try {
            String value = prefs.getString(key, fallback);
            return value == null ? fallback : value;
        } catch (ClassCastException invalidPreference) {
            return fallback;
        }
    }

    public static boolean useBlackSurface(android.content.Context context) {
        var prefs = context.getSharedPreferences("glucokin_design", android.content.Context.MODE_PRIVATE);
        try {
            if (!prefs.getBoolean("amoled", "AMOLED".equals(text(prefs, "APP", "CLASSIC")))) return false;
        } catch (ClassCastException invalidPreference) {
            return false;
        }
        String mode = text(context.getSharedPreferences(context.getPackageName() + "_preferences", 0),
                "theme_mode", "SYSTEM");
        if ("LIGHT".equals(mode)) return false;
        if ("DARK".equals(mode)) return true;
        return (context.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    public static int surface(String skin, boolean night) {
        if ("AMOLED".equals(skin)) return 0xFF000000;
        if ("CONTRAST".equals(skin)) return night ? 0xFF000000 : 0xFFFFFFFF;
        if ("OCEAN".equals(skin)) return night ? 0xFF102631 : 0xFFE1F4FA;
        if ("CORAL".equals(skin)) return night ? 0xFF332221 : 0xFFFFEFEB;
        return night ? 0xFF1C1B1F : 0xFFF7F2FA;
    }

    public static int foreground(String skin, boolean night, int fallback) {
        if ("AMOLED".equals(skin)) return 0xFFFFFFFF;
        if ("CONTRAST".equals(skin)) return night ? 0xFFFFFFFF : 0xFF000000;
        return fallback;
    }

    public static final int WEIGHT = 1;
    public static final int RADIUS = 2;
    public static final int OPACITY = 4;

    /** Older configs stored every field, without recording which sliders were changed. */
    public static int overrides(org.json.JSONObject json) {
        if (json == null) return 0;
        if (json.has("appearanceOverrides")) return json.optInt("appearanceOverrides", 0) & 7;
        int mask = 0;
        if (json.optInt("primaryFontWeight", json.optInt("fontWeight", 400)) != 400) mask |= WEIGHT;
        if (json.optInt("cornerRadiusDp", 0) != 0) mask |= RADIUS;
        if (json.optInt("opacity", 65) != 65) mask |= OPACITY;
        return mask;
    }

    public static int resolve(String skin, String key, int saved, int overrides) {
        switch (key) {
            case "opacity": if ((overrides & OPACITY) != 0) return saved; break;
            case "cornerRadiusDp": if ((overrides & RADIUS) != 0) return saved; break;
            case "primaryFontWeight":
            case "secondaryFontWeight": if ((overrides & WEIGHT) != 0) return saved; break;
        }
        return resolve(skin, key, saved);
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
                    case "EXPRESSIVE": return 24;
                    case "MINIMAL": return 6;
                    case "GLASS": return 24;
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
