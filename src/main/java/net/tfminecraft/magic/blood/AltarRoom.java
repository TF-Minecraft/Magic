package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.type.Candle;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Gate;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import net.tfminecraft.interactiblefurniture.furniture.Furniture;
import net.tfminecraft.magic.blood.ChamberShape.Frame;
import net.tfminecraft.magic.blood.ChamberShape.Part;
import net.tfminecraft.magic.blood.RoomTemplate.Style;

/**
 * The altar is sat on to meditate, with its eight pedestals in the walls around it. Placing it builds its chamber around it (see {@link ChamberShape}):
 * the same room for everyone in the look they chose, closed on every side but the gate. The gate opens on the side with the
 * biggest way in, or without one behind the mage, and a short passage is cleared behind it. Something
 * built that must not move, water or lava in or against the room, claimed ground or opening the rock to
 * the sky refuses the stone instead. Afterwards the chamber and the ground around it are locked: only
 * staff may change its blocks.
 */
public final class AltarRoom {

    private static final BlockFace[] FACES = {
        BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };
    static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
    /** Blocks under the altar's floor that still count as its chamber (see {@link #chamberOf}). */
    private static final int CHAMBER_BELOW = 3;

    public enum Verdict {
        OK,
        /** Water or lava in or against the room. */
        LIQUID,
        /** A container, a door, a sign, furniture or anything else built that will not move. */
        FIXTURE,
        /** Bedrock. */
        BEDROCK,
        /** Another altar, the ground it holds, or ground one has changed. */
        ALTAR,
        /** A protected region. */
        REGION,
        SHALLOW
    }

    /**
     * What placing the altar would change: blocks cleared to air, blocks laid, the glow just above the
     * altar (or null) and the side its gate is on (null without a chamber). A refusal may name the block
     * that caused it.
     */
    public record Plan(Verdict verdict, List<Block> carve, Map<Block, BlockData> lay, Block glow, Block cause,
            BlockFace gate) {
        static Plan refused(Verdict verdict, Block cause) {
            return new Plan(verdict, List.of(), Map.of(), null, cause, null);
        }

        public void apply() {
            for (Block block : carve) {
                if (!block.isEmpty()) {
                    block.setType(Material.AIR, false);
                }
            }
            for (Map.Entry<Block, BlockData> entry : lay.entrySet()) {
                entry.getKey().setBlockData(entry.getValue(), false);
            }
            if (glow != null) {
                glow.setType(Material.LIGHT, false);
                Levelled data = (Levelled) glow.getBlockData();
                data.setLevel(RoomTemplate.altarLight());
                glow.setBlockData(data, false);
            }
        }

        /**
         * Nobody is left inside the new stone: whoever stands where it closed is set down before the
         * altar, and so is the mage who placed it if they are not in the open part of the chamber.
         */
        void settle(Block target, Player placer) {
            if (gate == null) {
                return;
            }
            // Out to the outer edge of the farthest block it lays, the passage's floor and a high ceiling included.
            int reach = ChamberShape.wall() + ChamberShape.PASSAGE + 1;
            int high = BloodConfig.roomHeight() + 2;
            Location inside = target.getRelative(gate, 2).getLocation().clone().add(0.5, 0, 0.5);
            for (Entity entity : target.getWorld().getNearbyEntities(target.getLocation().clone().add(0.5, 0.5, 0.5),
                    reach, high, reach)) {
                Block feet = entity.getLocation().getBlock();
                boolean shut = lay.containsKey(feet) || lay.containsKey(feet.getRelative(BlockFace.UP));
                if (entity instanceof LivingEntity && (shut || entity.equals(placer) && !carve.contains(feet))) {
                    Location spot = inside.clone();
                    spot.setYaw(entity.getLocation().getYaw());
                    spot.setPitch(entity.getLocation().getPitch());
                    entity.teleport(spot);
                }
            }
        }
    }

    /** The way in: its side, and how far the passage behind it reaches along the wall. */
    private record Opening(BlockFace side, int score, int from, int to) {}

    private AltarRoom() {}

    /** Blocks from the altar to the room's edge. */
    public static int halfWidth() {
        return ChamberShape.half();
    }

    /** The room's side, altar in the middle. */
    public static int size() {
        return halfWidth() * 2 + 1;
    }

    /** Whether every chunk the chamber reaches into is loaded, and with it the furniture there. */
    static boolean loaded(Block target) {
        int reach = ChamberShape.wall() + ChamberShape.PASSAGE;
        for (int x = target.getX() - reach >> 4; x <= target.getX() + reach >> 4; x++) {
            for (int z = target.getZ() - reach >> 4; z <= target.getZ() + reach >> 4; z++) {
                if (!target.getWorld().isChunkLoaded(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The plan for an altar at target whose mage stands on this side of it, in the first style. */
    static Plan plan(Block target, BlockFace behind) {
        return plan(target, behind, RoomTemplate.style(null));
    }

    static Plan plan(Block target, BlockFace behind, Style style) {
        return plan(target, behind, style, null, List.of());
    }

    /**
     * The same for an altar that already stands there (self) with these pedestals: its own work is no
     * obstacle. Pedestals that already stand where they belong are left alone.
     */
    static Plan plan(Block target, BlockFace behind, Style style, BloodAltar self, List<Furniture> pedestals) {
        if (!BloodConfig.roomEnabled()) {
            return new Plan(Verdict.OK, List.of(), Map.of(), null, null, null);
        }
        Opening opening = opening(target, behind);
        Frame frame = new Frame(target, opening.side());
        int wall = ChamberShape.wall();
        int height = BloodConfig.roomHeight();
        List<Block> stands = ChamberShape.stands(frame).stream().map(ChamberShape.Stand::block).toList();
        Set<Block> staying = AltarPedestals.barriers(pedestals, stands, true);
        Set<Block> going = AltarPedestals.barriers(pedestals, stands, false);
        Block shared = AltarPedestals.shared(pedestals, going);
        if (shared != null) {
            return Plan.refused(Verdict.FIXTURE, shared);
        }
        long seed = target.getX() * 341873128712L + target.getY() * 132897987541L + target.getZ();
        List<Block> carve = new ArrayList<>();
        Map<Block, BlockData> lay = new LinkedHashMap<>();
        int thin = 0;
        for (int u = -wall - 1; u <= wall + 1; u++) {
            for (int v = -wall - 1; v <= wall + ChamberShape.PASSAGE; v++) {
                if (ChamberShape.part(u, v, 1, opening.from(), opening.to()) == null) {
                    continue;
                }
                Block ground = frame.at(u, v, -1);
                if (AltarRegions.blocked(ground.getLocation())) {
                    return Plan.refused(Verdict.REGION, ground);
                }
                for (int dy = -1; dy <= height + 1; dy++) {
                    Part part = ChamberShape.part(u, v, dy, opening.from(), opening.to());
                    Block block = frame.at(u, v, dy);
                    if (part == null || block.equals(target) || settled(part, block) || staying.contains(block)) {
                        continue;
                    }
                    boolean own = block.getType() == Material.BARRIER && going.contains(block);
                    Verdict refusal = own ? Verdict.OK : obstacle(part, block, v >= wall, self);
                    if (refusal != Verdict.OK) {
                        return Plan.refused(refusal, block);
                    }
                    // A region can begin above the floor.
                    if (AltarRegions.blocked(block.getLocation())) {
                        return Plan.refused(Verdict.REGION, block);
                    }
                    if (part == Part.OPEN) {
                        carve.add(block);
                    } else {
                        // Worn blocks lie alike on the left and the right.
                        int along = v >= wall ? 0 : v;
                        lay.put(block, RoomTemplate.block(style, part, frame.outward(u, along), ChamberShape.bend(u, along),
                                seed + Math.abs(u) * 10_007L + v * 499_979L + dy * 7_368_787L));
                    }
                }
                if (Math.max(Math.abs(u), Math.abs(v)) < wall && BloodConfig.requireUnderground()) {
                    // A narrow shaft down into the room is closed again; a wide one opens the rock.
                    Block over = frame.at(u, v, height + 1);
                    if (!AltarPlacement.covered(over.getWorld(), over.getX(), over.getY(), over.getZ())
                            && ++thin > BloodConfig.shaftColumns()) {
                        return Plan.refused(Verdict.SHALLOW, over);
                    }
                }
            }
        }
        Block glow = RoomTemplate.altarLight() > 0 ? target.getRelative(BlockFace.UP) : null;
        return new Plan(Verdict.OK, List.copyOf(carve), Collections.unmodifiableMap(lay), glow, null, opening.side());
    }

    /**
     * The side with the biggest way in: the one whose openings reach furthest out from the wall, then the
     * one with the widest, then the one behind the mage.
     */
    private static Opening opening(Block target, BlockFace behind) {
        Opening best = null;
        for (BlockFace side : SIDES) {
            Frame frame = new Frame(target, side);
            int furthest = 0;
            int columns = 0;
            int from = 0;
            int to = 0;
            for (int u = -halfWidth(); u <= halfWidth(); u++) {
                int open = 0;
                while (open <= ChamberShape.PASSAGE && passable(frame.at(u, ChamberShape.wall() + open, 0))
                        && passable(frame.at(u, ChamberShape.wall() + open, 1))) {
                    open++;
                }
                if (open > furthest) {
                    furthest = open;
                    columns = 1;
                    from = u;
                    to = u;
                } else if (open > 0 && open == furthest) {
                    columns++;
                    to = u;
                }
            }
            int score = furthest * 100 + columns * 2 + (side == behind ? 1 : 0);
            if (best == null || score > best.score()) {
                best = new Opening(side, score, Math.min(from, -ChamberShape.GATE_HALF),
                        Math.max(to, ChamberShape.GATE_HALF));
            }
        }
        return best;
    }

    /** A spot that already is as it should be: the passage's floor, bedrock in the walls. */
    private static boolean settled(Part part, Block block) {
        Material type = block.getType();
        return part == Part.FLOOR_PATCH && type.isSolid()
                || type == Material.BEDROCK && !part.hollow();
    }

    /** Why this block cannot make way for the chamber, or OK. */
    private static Verdict obstacle(Part part, Block block, boolean way, BloodAltar self) {
        if (block.isLiquid() || way && part == Part.OPEN && !block.isEmpty() && touchesLiquid(block)) {
            // The way in must not let water or lava in either.
            return Verdict.LIQUID;
        }
        BloodAltar changed = AltarCorruption.changedBy(block);
        BloodAltar locked = lockedBy(block);
        if (changed != null && changed != self || locked != null && locked != self) {
            return Verdict.ALTAR;
        }
        if (block.getType() == Material.BEDROCK) {
            return Verdict.BEDROCK;
        }
        return movable(block) ? Verdict.OK : Verdict.FIXTURE;
    }

    /** Not unbreakable, a container or other block entity, nor a door, gate or trapdoor somebody hung. */
    static boolean movable(Block block) {
        Material type = block.getType();
        BlockData data = block.getBlockData();
        return type == Material.LIGHT || type.getHardness() >= 0 && !(block.getState() instanceof TileState)
                && !(data instanceof Door || data instanceof Gate || data instanceof TrapDoor);
    }

    /** The four outer corners of the locked ground at the altar's height, for the claim check. */
    static List<Block> corners(Block target, BlockFace gate) {
        int side = BloodConfig.lockSides();
        int out = BloodConfig.lockGate();
        if (gate == null) {
            return List.of(target.getRelative(out, 0, out), target.getRelative(out, 0, -out),
                    target.getRelative(-out, 0, out), target.getRelative(-out, 0, -out));
        }
        Frame frame = new Frame(target, gate);
        return List.of(frame.at(side, out, 0), frame.at(-side, out, 0), frame.at(side, -side, 0),
                frame.at(-side, -side, 0));
    }

    static boolean touchesLiquid(Block block) {
        for (BlockFace face : FACES) {
            if (block.getRelative(face).isLiquid()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The altar whose locked ground holds this block, or null: the chamber with a thick coat of rock on
     * every side (placement.room.lock), less deep on the gate side so its passage leads out of it. An
     * altar from before gates were recorded holds that lesser depth all round.
     */
    public static BloodAltar lockedBy(Block block) {
        for (BloodAltar altar : BloodAltars.all()) {
            int dy = block.getY() - altar.getY();
            if (altar.getWorld().equals(block.getWorld().getName())
                    && dy >= -BloodConfig.lockBelow() && dy <= BloodConfig.lockAbove() && locks(altar, block)) {
                return altar;
            }
        }
        return null;
    }

    private static boolean locks(BloodAltar altar, Block block) {
        int dx = block.getX() - altar.getX();
        int dz = block.getZ() - altar.getZ();
        int out = BloodConfig.lockGate();
        BlockFace gate = altar.getGate();
        if (gate == null) {
            return Math.max(Math.abs(dx), Math.abs(dz)) <= out;
        }
        int side = BloodConfig.lockSides();
        int forward = dx * gate.getModX() + dz * gate.getModZ();
        int aside = Math.abs(dx * gate.getModZ() - dz * gate.getModX());
        return aside <= side && forward <= out && forward >= -side;
    }

    /** The altar whose chamber (its rooms and walls, not the rock locked around them) holds this block, or null. */
    public static BloodAltar chamberOf(Block block) {
        int radius = Math.max(ChamberShape.wall(), CorruptionConfig.maxRadius());
        for (BloodAltar altar : BloodAltars.all()) {
            int dy = block.getY() - altar.getY();
            if (altar.getWorld().equals(block.getWorld().getName())
                    && Math.abs(block.getX() - altar.getX()) <= radius && Math.abs(block.getZ() - altar.getZ()) <= radius
                    && dy >= -CHAMBER_BELOW && dy <= BloodConfig.roomHeight() + 1) {
                return altar;
            }
        }
        return null;
    }

    /** Lights this many of the altar's niche candles and puts the others out. */
    static void light(BloodAltar altar, int lit) {
        Block target = altar.block();
        if (target == null || altar.getGate() == null) {
            return;
        }
        int order = 0;
        for (Block block : ChamberShape.niches(new Frame(target, altar.getGate()))) {
            boolean burning = order++ < lit;
            if (block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                    && block.getBlockData() instanceof Candle candle && RoomTemplate.burn(candle, burning)) {
                block.setBlockData(candle, false);
            }
        }
    }

    /**
     * Open air or the like, or a door, gate or trapdoor that opens by hand: a way in. Iron ones do not
     * open by hand, and a barrel is Openable but no way anywhere.
     */
    static boolean passable(Block block) {
        Material type = block.getType();
        if (!type.isSolid()) {
            return true;
        }
        BlockData data = block.getBlockData();
        return type != Material.IRON_DOOR && type != Material.IRON_TRAPDOOR
                && (data instanceof Door || data instanceof Gate || data instanceof TrapDoor);
    }
}
