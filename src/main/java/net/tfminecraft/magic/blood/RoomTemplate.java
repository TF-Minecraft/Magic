package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.logging.Logger;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Candle;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.configuration.ConfigurationSection;

import net.tfminecraft.magic.blood.ChamberShape.Part;

/**
 * The blocks every altar's chamber is laid in (placement.room.design), the same for everyone: a list per
 * part of the {@link ChamberShape}, an entry repeated weighing more. A missing or empty list means the
 * built-in blocks.
 */
public final class RoomTemplate {

    private static final int ALTAR_LIGHT = 7;
    private static final int CANDLES = 3;

    private static final Map<Part, List<Material>> BLOCKS = new EnumMap<>(Part.class);
    private static int altarLight = ALTAR_LIGHT;

    private RoomTemplate() {}

    static void reset() {
        BLOCKS.clear();
        altarLight = ALTAR_LIGHT;
    }

    static void load(ConfigurationSection section, Logger log) {
        reset();
        if (section == null) {
            return;
        }
        altarLight = Math.max(0, Math.min(15, section.getInt("altar_light", ALTAR_LIGHT)));
        for (Part part : Part.values()) {
            List<Material> listed = part.key != null ? solids(section.getStringList(part.key), part, log) : List.of();
            if (!listed.isEmpty()) {
                BLOCKS.put(part, listed);
            }
        }
    }

    /** Light level glowing from the altar (an unseen light just above it); 0 for none. */
    static int altarLight() {
        return altarLight;
    }

    /** Whether the chamber's floor, walls, pillars or ceiling are laid in this block. */
    static boolean lays(Material type) {
        for (Part part : Part.values()) {
            if (!part.hollow() && BLOCKS.getOrDefault(part, part.blocks).contains(type)) {
                return true;
            }
        }
        return false;
    }

    private static List<Material> solids(List<String> raw, Part part, Logger log) {
        List<Material> out = new ArrayList<>();
        for (String name : raw) {
            Material material = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
            boolean small = part == Part.CANDLE || part == Part.LANTERN;
            if (material == null || !material.isBlock() || !small && !material.isSolid()) {
                log.warning("[Magic] blood magic config placement.room.design." + part.key + ": '" + name
                        + "' is not a block that can stand there");
                continue;
            }
            out.add(material);
        }
        return List.copyOf(out);
    }

    /** A block for this part, turned as it stands in the chamber: outward is the way away from the altar. */
    static BlockData block(Part part, BlockFace outward, Random random) {
        List<Material> from = BLOCKS.getOrDefault(part, part.blocks);
        return turned(from.get(random.nextInt(from.size())).createBlockData(), outward);
    }

    static BlockData turned(BlockData data, BlockFace outward) {
        if (data instanceof Stairs stairs) {
            stairs.setHalf(Bisected.Half.TOP);
            stairs.setFacing(outward);
        } else if (data instanceof Lantern lantern) {
            lantern.setHanging(true);
        } else if (data instanceof Candle candle) {
            candle.setCandles(CANDLES);
        }
        return data;
    }
}
