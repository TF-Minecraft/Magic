package net.tfminecraft.magic.blood;

import java.util.List;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Stairs;

/**
 * The shape of an altar's chamber, always the same around the altar and turned so its way in faces the
 * gate side. Seen from the altar, u runs along the gate wall and v toward it; dy counts from the altar's
 * own height. Nine by nine inside, with nothing on the floor but the altar and a square ring around it: the
 * three closed walls are rows of five bays, one block deep, each between two columns, in turn a pedestal
 * and a niche with candles, eight and seven in all. The ceiling is one block higher over the middle, and the gate is
 * five wide with a short passage cleared behind it.
 */
final class ChamberShape {

    /** Blocks from the altar to the walls' inner side. */
    private static final int HALF = 4;
    /** The ring in the floor lies this far from the altar. */
    private static final int RING = 3;
    /** Half the gate's width. */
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
        CANDLE("candle", Material.RED_CANDLE),
        /** Laid only where the passage's floor has a hole. */
        FLOOR_PATCH("floor", FLOOR),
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
            return this == OPEN || this == CANDLE || this == VAULT;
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

    /** What a bay in the closed walls holds. */
    private enum Bay {
        PEDESTAL,
        CANDLE,
        COLUMN
    }

    private ChamberShape() {}

    /** Blocks from the altar to the walls' inner side. */
    static int half() {
        return HALF;
    }

    static int wall() {
        return HALF + 1;
    }

    /**
     * What belongs at this spot, or null where the chamber changes nothing. The passage behind the gate
     * runs from u = from to u = to.
     */
    static Part part(int u, int v, int dy, int from, int to) {
        int height = BloodConfig.roomHeight();
        int wall = wall();
        int across = Math.abs(u);
        int along = Math.abs(v);
        int reach = Math.max(across, along);
        if (reach < wall) {
            return inside(across, along, dy, height);
        }
        if (v > wall) {
            if (u < from || u > to || dy >= height) {
                return null;
            }
            return dy < 0 ? Part.FLOOR_PATCH : Part.OPEN;
        }
        if (v == wall && across <= GATE_HALF) {
            return gate(across, dy, height);
        }
        if (dy >= height) {
            return null;
        }
        if (v == wall || across == along) {
            // Beside the gate, and the corners: the outermost bays have a column on that side too.
            return dy < 0 || reach > wall ? null
                    : across == GATE_HALF + 1 || across == wall ? column(dy, height) : solid(dy, height);
        }
        Bay bay = across > along ? bay(true, v) : bay(false, u);
        boolean open = dy >= (bay == Bay.CANDLE ? 1 : 0) && dy < height - 1;
        if (reach > wall) {
            // The back of a bay: the chamber's own blocks, so it turns with the rest of the room.
            return bay != Bay.COLUMN && open ? Part.WALL : null;
        }
        if (dy < 0) {
            return bay == Bay.PEDESTAL ? Part.RING : null;
        }
        if (dy == height - 1) {
            return Part.CORNICE;
        }
        return switch (bay) {
            case PEDESTAL -> Part.OPEN;
            case CANDLE -> dy == 0 ? Part.BASE : dy == 1 ? Part.CANDLE : Part.OPEN;
            case COLUMN -> column(dy, height);
        };
    }

    /** The bay this far along a closed wall from its middle: a side wall's, or the one across from the gate. */
    private static Bay bay(boolean side, int at) {
        if (at % 2 != 0) {
            return Bay.COLUMN;
        }
        return at % 4 == 0 == side ? Bay.PEDESTAL : Bay.CANDLE;
    }

    private static Part solid(int dy, int height) {
        return dy == 0 ? Part.BASE : dy == height - 1 ? Part.CORNICE : Part.WALL;
    }

    private static Part column(int dy, int height) {
        return dy == 0 ? Part.PILLAR_END : dy == height - 1 ? Part.CORNICE : Part.PILLAR;
    }

    /** How the ceiling's stairs at this spot turn: around the corner where two of its sides meet. */
    static Stairs.Shape bend(int u, int v) {
        if (Math.abs(u) != Math.abs(v)) {
            return Stairs.Shape.STRAIGHT;
        }
        return u > 0 == v > 0 ? Stairs.Shape.INNER_RIGHT : Stairs.Shape.INNER_LEFT;
    }

    private static Part inside(int u, int v, int dy, int height) {
        int half = HALF;
        int reach = Math.max(u, v);
        if (dy == -1) {
            return reach == RING || reach <= 1 ? Part.RING : Part.FLOOR;
        }
        if (dy < height) {
            return Part.OPEN;
        }
        if (dy == height) {
            if (reach == half) {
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

    /** The seven niches' candles, in the order they are lit: from the one across from the gate forward, side by side. */
    static List<Block> niches(Frame frame) {
        int wall = wall();
        return List.of(frame.at(0, -wall, 1), frame.at(4, -wall, 1), frame.at(-4, -wall, 1), frame.at(wall, -2, 1),
                frame.at(-wall, -2, 1), frame.at(wall, 2, 1), frame.at(-wall, 2, 1));
    }

    /** Where a pedestal stands, and the side of it the wall is on. */
    record Stand(Block block, BlockFace outward) {}

    /** The eight pedestals' places, around the room from one side of the gate to the other. */
    static List<Stand> stands(Frame frame) {
        int wall = wall();
        return List.of(stand(frame, wall, 4), stand(frame, wall, 0), stand(frame, wall, -4), stand(frame, 2, -wall),
                stand(frame, -2, -wall), stand(frame, -wall, -4), stand(frame, -wall, 0), stand(frame, -wall, 4));
    }

    private static Stand stand(Frame frame, int u, int v) {
        return new Stand(frame.at(u, v, 0), frame.outward(u, v));
    }
}
