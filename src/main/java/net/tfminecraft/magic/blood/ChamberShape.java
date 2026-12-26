package net.tfminecraft.magic.blood;

import java.util.List;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

import net.tfminecraft.magic.meditation.MeditationCache;

/**
 * The shape of an altar's chamber, always the same around the altar and turned so its way in faces the
 * gate side. Seen from the altar, u runs along the gate wall and v toward it; dy counts from the altar's
 * own height. Nine by nine inside: pillars in the corners, a ring in the floor joining the pedestals, a
 * vaulted ceiling one block higher over the middle, seven candle niches in the three closed walls, and
 * a gate five wide with a short passage cleared behind it.
 */
final class ChamberShape {

    /** Half the gate's width, without its middle: a pedestal stands behind that, with a lane either side. */
    static final int GATE_HALF = 2;
    /** How many blocks behind the gate are cleared, so it always leads out of the locked ground. */
    static final int PASSAGE = 3;

    /** A piece of the chamber: its key in placement.room.design and the blocks it is laid in by default. */
    enum Part {
        FLOOR("floor", Material.DEEPSLATE_TILES, Material.DEEPSLATE_TILES, Material.DEEPSLATE_TILES,
                Material.CRACKED_DEEPSLATE_TILES),
        RING("ring", Material.POLISHED_BLACKSTONE),
        BASE("base", Material.POLISHED_DEEPSLATE),
        WALL("walls", Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICKS,
                Material.CRACKED_DEEPSLATE_BRICKS),
        CORNICE("cornice", Material.DEEPSLATE_TILES),
        CEILING("ceiling", Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICKS,
                Material.CRACKED_DEEPSLATE_BRICKS),
        KEYSTONE("keystone", Material.CHISELED_DEEPSLATE),
        PILLAR("pillar", Material.POLISHED_BASALT),
        PILLAR_END("pillar_end", Material.CHISELED_DEEPSLATE),
        /** Upside-down stairs where the ceiling steps up and in the gate's top corners. */
        VAULT("vault", Material.DEEPSLATE_BRICK_STAIRS),
        LANTERN("lantern", Material.LANTERN),
        CANDLE("candle", Material.CANDLE),
        /** Laid only where the passage's floor has a hole. */
        FLOOR_PATCH("floor", FLOOR),
        /** Laid only where the back of a niche is open. */
        WALL_PATCH("walls", WALL),
        OPEN(null);

        final String key;
        final List<Material> blocks;

        Part(String key, Material... blocks) {
            this.key = key;
            this.blocks = List.of(blocks);
        }

        Part(String key, Part like) {
            this.key = key;
            this.blocks = like.blocks;
        }

        /** Whether something else than a full block belongs here, so what stands there must go. */
        boolean hollow() {
            return this == OPEN || this == CANDLE || this == LANTERN || this == VAULT;
        }
    }

    /** The altar and the side its gate is on. */
    record Frame(Block target, BlockFace gate) {
        Block at(int u, int v, int dy) {
            int x = gate.getModX();
            int z = gate.getModZ();
            return target.getRelative(v * x - u * z, dy, v * z + u * x);
        }

        /** Which way a spot on the wall side of (u, v) faces, away from the altar. */
        BlockFace outward(int u, int v) {
            if (Math.abs(v) >= Math.abs(u)) {
                return v > 0 ? gate : gate.getOppositeFace();
            }
            BlockFace right = switch (gate) {
                case NORTH -> BlockFace.EAST;
                case EAST -> BlockFace.SOUTH;
                case SOUTH -> BlockFace.WEST;
                default -> BlockFace.NORTH;
            };
            return u > 0 ? right : right.getOppositeFace();
        }
    }

    private ChamberShape() {}

    /** Blocks from the altar to the walls' inner side: the farthest pedestal. */
    static int half() {
        return Math.max(MeditationCache.cardinalOffset, MeditationCache.diagonalOffset);
    }

    static int wall() {
        return half() + 1;
    }

    /**
     * What belongs at this spot, or null where the chamber changes nothing. The passage behind the gate
     * runs from u = from to u = to.
     */
    static Part part(int u, int v, int dy, int from, int to) {
        int height = BloodConfig.roomHeight();
        int wall = wall();
        int reach = Math.max(Math.abs(u), Math.abs(v));
        if (reach < wall) {
            return inside(Math.abs(u), Math.abs(v), dy, height);
        }
        if (v > wall) {
            if (u < from || u > to || dy >= height) {
                return null;
            }
            return dy < 0 ? Part.FLOOR_PATCH : Part.OPEN;
        }
        boolean niche = Math.abs(u) >= wall ? Math.abs(v) == 2 : v < 0 && (u == 0 || Math.abs(u) == 2);
        boolean nicheHeight = dy == 1 || dy == 2;
        if (reach > wall) {
            return niche && nicheHeight ? Part.WALL_PATCH : null;
        }
        if (Math.abs(u) == Math.abs(v)) {
            return null;
        }
        if (v == wall && Math.abs(u) <= GATE_HALF) {
            return gate(Math.abs(u), dy, height);
        }
        if (dy < 0 || dy >= height) {
            return null;
        }
        if (v == wall && Math.abs(u) == GATE_HALF + 1) {
            return pillar(dy, height);
        }
        if (niche && nicheHeight) {
            return dy == 1 ? Part.CANDLE : Part.OPEN;
        }
        return dy == 0 ? Part.BASE : dy == height - 1 ? Part.CORNICE : Part.WALL;
    }

    private static Part inside(int u, int v, int dy, int height) {
        int half = half();
        int reach = Math.max(u, v);
        if (dy == -1) {
            double away = Math.sqrt(u * u + v * v);
            boolean ring = away >= MeditationCache.cardinalOffset && away < MeditationCache.cardinalOffset + 0.6;
            return ring || reach <= 1 ? Part.RING : Part.FLOOR;
        }
        if (dy < height) {
            if (u == half && v == half) {
                return pillar(dy, height);
            }
            return u == half - 1 && v == half - 1 && dy == height - 1 ? Part.LANTERN : Part.OPEN;
        }
        if (dy == height) {
            if (reach == half || u == v && u == half - 1) {
                return Part.CEILING;
            }
            return reach == half - 1 ? Part.VAULT : Part.OPEN;
        }
        if (reach == half) {
            return null;
        }
        return reach == 0 ? Part.KEYSTONE : Part.CEILING;
    }

    private static Part gate(int u, int dy, int height) {
        if (dy == -1) {
            return Part.RING;
        }
        if (dy >= height) {
            return dy == height ? Part.CORNICE : null;
        }
        return u == GATE_HALF && dy == height - 1 ? Part.VAULT : Part.OPEN;
    }

    private static Part pillar(int dy, int height) {
        return dy == 0 || dy == height - 1 ? Part.PILLAR_END : Part.PILLAR;
    }

    /** The seven niches' candles, in the order they are lit: around the room from one side of the gate to the other. */
    static List<Block> niches(Frame frame) {
        int wall = wall();
        return List.of(frame.at(wall, 2, 1), frame.at(wall, -2, 1), frame.at(2, -wall, 1), frame.at(0, -wall, 1),
                frame.at(-2, -wall, 1), frame.at(-wall, -2, 1), frame.at(-wall, 2, 1));
    }
}
