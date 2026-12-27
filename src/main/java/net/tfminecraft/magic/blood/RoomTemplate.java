package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.logging.Logger;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Candle;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.configuration.ConfigurationSection;

import net.tfminecraft.magic.blood.ChamberShape.Part;

/**
 * The blocks an altar's chamber is laid in: a list per part of the {@link ChamberShape}, an entry repeated
 * weighing more. placement.room.design holds the plain ones (a missing or empty list means the built-in
 * blocks), placement.room.styles the looks a mage chooses from, each naming only the parts it lays in
 * something else. Without any styles every chamber is laid in the design.
 */
public final class RoomTemplate {

    private static final int ALTAR_LIGHT = 14;
    /** How many candles burn in a niche, and how many wait there unlit: both stand evenly in it. */
    private static final int LIT_CANDLES = 4;
    private static final int UNLIT_CANDLES = 1;

    /** One look of the chamber: its key in the config and in saves, what mages see it called, its blocks. */
    record Style(String key, String name, Map<Part, List<Material>> blocks) {
        List<Material> of(Part part) {
            return blocks.getOrDefault(part, part.blocks);
        }
    }

    private static final Style PLAIN = new Style("plain", "Chamber", Map.of());

    private static List<Style> styles = List.of(PLAIN);
    private static int altarLight = ALTAR_LIGHT;

    private RoomTemplate() {}

    static void reset() {
        styles = List.of(PLAIN);
        altarLight = ALTAR_LIGHT;
    }

    static void load(ConfigurationSection design, ConfigurationSection looks, Logger log) {
        reset();
        Map<Part, List<Material>> plain = Map.of();
        if (design != null) {
            altarLight = Math.max(0, Math.min(15, design.getInt("altar_light", ALTAR_LIGHT)));
            plain = blocks(design, Map.of(), log);
        }
        List<Style> found = new ArrayList<>();
        for (String key : looks != null ? looks.getKeys(false) : List.<String>of()) {
            ConfigurationSection look = looks.getConfigurationSection(key);
            if (look == null) {
                log.warning("[Magic] blood magic config " + looks.getCurrentPath() + "." + key + " is not a section");
                continue;
            }
            found.add(new Style(key, look.getString("name", key), blocks(look, plain, log)));
        }
        styles = found.isEmpty() ? List.of(new Style(PLAIN.key(), PLAIN.name(), plain)) : List.copyOf(found);
    }

    private static Map<Part, List<Material>> blocks(ConfigurationSection section, Map<Part, List<Material>> base,
            Logger log) {
        Map<Part, List<Material>> out = new EnumMap<>(Part.class);
        out.putAll(base);
        for (Part part : Part.values()) {
            List<Material> listed = part.key != null ? solids(section, part, log) : List.of();
            if (!listed.isEmpty()) {
                out.put(part, listed);
            }
        }
        return out;
    }

    /** The style with this key, or null. */
    static Style find(String key) {
        return styles.stream().filter(style -> style.key().equals(key)).findFirst().orElse(null);
    }

    /** The style with this key; the first one when there is none (never chosen, or gone from the config). */
    static Style style(String key) {
        Style found = find(key);
        return found != null ? found : styles.get(0);
    }

    /** The one after this style, around again after the last; the first after null. */
    static Style next(Style style) {
        return styles.get(style == null ? 0 : (styles.indexOf(style) + 1) % styles.size());
    }

    static List<String> keys() {
        return styles.stream().map(Style::key).toList();
    }

    /** Light level glowing from the altar (an unseen light just above it); 0 for none. */
    static int altarLight() {
        return altarLight;
    }

    /** Whether the floor, walls, pillars or ceiling of any style's chamber are laid in this block. */
    static boolean lays(Material type) {
        for (Part part : Part.values()) {
            if (!part.hollow() && styles.stream().anyMatch(style -> style.of(part).contains(type))) {
                return true;
            }
        }
        return false;
    }

    private static List<Material> solids(ConfigurationSection section, Part part, Logger log) {
        List<Material> out = new ArrayList<>();
        for (String name : section.getStringList(part.key)) {
            Material material = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
            boolean small = part == Part.CANDLE;
            if (material == null || !material.isBlock() || !small && !material.isSolid()) {
                log.warning("[Magic] blood magic config " + section.getCurrentPath() + "." + part.key + ": '" + name
                        + "' is not a block that can stand there");
                continue;
            }
            out.add(material);
        }
        return List.copyOf(out);
    }

    /**
     * A block for this part, turned as it stands in the chamber: outward is the way away from the altar.
     * The same spot always gets the same of the part's blocks.
     */
    static BlockData block(Style style, Part part, BlockFace outward, Stairs.Shape bend, long spot) {
        List<Material> from = style.of(part);
        BlockData data = from.get(new SplittableRandom(spot).nextInt(from.size())).createBlockData();
        if (data instanceof Stairs stairs) {
            stairs.setHalf(Bisected.Half.TOP);
            stairs.setFacing(outward);
            stairs.setShape(bend);
        } else if (data instanceof Candle candle) {
            burn(candle, false);
        }
        return data;
    }

    /** A niche's candles, burning or not. True when that changed something. */
    static boolean burn(Candle candle, boolean burning) {
        int count = burning ? LIT_CANDLES : UNLIT_CANDLES;
        if (candle.isLit() == burning && candle.getCandles() == count) {
            return false;
        }
        candle.setCandles(count);
        candle.setLit(burning);
        return true;
    }
}
