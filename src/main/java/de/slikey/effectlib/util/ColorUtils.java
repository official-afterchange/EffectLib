package de.slikey.effectlib.util;

import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Color;
import org.bukkit.configuration.ConfigurationSection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads colors from effect configurations. A color can be written as:
 * <ul>
 *     <li>a name: {@code white}, {@code silver}, {@code gray}, {@code black}, {@code red}, {@code maroon},
 *     {@code yellow}, {@code olive}, {@code lime}, {@code green}, {@code aqua}, {@code teal}, {@code blue},
 *     {@code navy}, {@code fuchsia}, {@code purple}, {@code orange};</li>
 *     <li>{@code random} (opaque) or {@code arandom} (random transparency too);</li>
 *     <li>hexadecimal {@code RRGGBB} or {@code AARRGGBB}, with or without {@code #} (shorter values are
 *     zero-padded RGB);</li>
 *     <li>decimal {@code red,green,blue} or {@code red,green,blue,alpha}, each from 0 to 255;</li>
 *     <li>a section with {@code red}, {@code green}, {@code blue} and optionally {@code alpha}.</li>
 * </ul>
 */
public final class ColorUtils {

    private static final Map<String, Color> NAMED_COLORS = Map.ofEntries(
        Map.entry("white", Color.WHITE),
        Map.entry("silver", Color.SILVER),
        Map.entry("gray", Color.GRAY),
        Map.entry("black", Color.BLACK),
        Map.entry("red", Color.RED),
        Map.entry("maroon", Color.MAROON),
        Map.entry("yellow", Color.YELLOW),
        Map.entry("olive", Color.OLIVE),
        Map.entry("lime", Color.LIME),
        Map.entry("green", Color.GREEN),
        Map.entry("aqua", Color.AQUA),
        Map.entry("teal", Color.TEAL),
        Map.entry("blue", Color.BLUE),
        Map.entry("navy", Color.NAVY),
        Map.entry("fuchsia", Color.FUCHSIA),
        Map.entry("purple", Color.PURPLE),
        Map.entry("orange", Color.ORANGE)
    );

    private ColorUtils() {
    }

    /**
     * @return the color, or null if the value is null or blank
     * @throws IllegalArgumentException if the value is not a valid color
     */
    @Nullable
    public static Color parse(@Nullable String value) {
        if (value == null) return null;

        value = value.trim();
        if (value.isEmpty()) return null;

        String lower = value.toLowerCase(Locale.ROOT);
        Color named = NAMED_COLORS.get(lower);
        if (named != null) return named;

        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (lower.equals("random")) return Color.fromRGB(random.nextInt(0x1000000));
        if (lower.equals("arandom")) return Color.fromARGB(random.nextInt());

        if (value.contains(",")) {
            String[] parts = value.split(",");
            if (parts.length != 3 && parts.length != 4)
                throw new IllegalArgumentException("expected red,green,blue or red,green,blue,alpha");

            int red = parseComponent(parts[0]);
            int green = parseComponent(parts[1]);
            int blue = parseComponent(parts[2]);
            int alpha = parts.length == 4 ? parseComponent(parts[3]) : 255;
            return Color.fromARGB(alpha, red, green, blue);
        }

        String hex = value.startsWith("#") ? value.substring(1) : value;
        try {
            // Shorter values are accepted as before: YAML reads "color: 000000" as the number 0.
            if (hex.isEmpty() || hex.length() > 8)
                throw new IllegalArgumentException("expected a name, RRGGBB, AARRGGBB or red,green,blue");

            int argb = Integer.parseUnsignedInt(hex, 16);
            return hex.length() > 6 ? Color.fromARGB(argb) : Color.fromRGB(argb);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a color name nor a hexadecimal color");
        }
    }

    /**
     * Reads a color written as a string or as a section with red, green, blue and alpha.
     *
     * @return the color, or null if there is none
     * @throws IllegalArgumentException if the value is not a valid color
     */
    @Nullable
    public static Color parse(@NotNull ConfigurationSection config, @NotNull String key) {
        ConfigurationSection section = config.getConfigurationSection(key);
        if (section == null) return parse(config.getString(key));

        return Color.fromARGB(
            section.getInt("alpha", 255),
            section.getInt("red"),
            section.getInt("green"),
            section.getInt("blue")
        );
    }

    /**
     * Reads a list of colors separated by commas, or by semicolons when the colors themselves are written
     * {@code red,green,blue}. Invalid colors are passed to {@code onError} and skipped.
     */
    @NotNull
    public static List<Color> parseList(@NotNull String value, @NotNull Consumer<String> onError) {
        List<Color> colors = new ArrayList<>();

        String separator = value.contains(";") ? ";" : ",";
        for (String part : value.split(separator)) {
            try {
                Color color = parse(part);
                if (color != null) colors.add(color);
            } catch (IllegalArgumentException e) {
                onError.accept("Invalid color '" + part.trim() + "': " + e.getMessage());
            }
        }

        return colors;
    }

    private static int parseComponent(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + value.trim() + "' is not a number from 0 to 255");
        }
    }

}
