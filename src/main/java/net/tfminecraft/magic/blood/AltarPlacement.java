package net.tfminecraft.magic.blood;

import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;

/** Where an altar may stand: free space on a solid floor, deep enough underground, outside regions. */
public final class AltarPlacement {

    public enum Result {
        OK,
        WORLD,
        OCCUPIED,
        NO_FLOOR,
        /** Under the open sky. */
        SKY,
        /** Underground, but daylight still reaches it. */
        DAYLIGHT,
        SHALLOW,
        /** Deep enough around, with nothing but air overhead: a wide pit or cavern under a thin roof. */
        HOLLOW,
        REGION
    }

    private static final int FULL_DAYLIGHT = 15;

    private AltarPlacement() {}

    public static Result check(Block target) {
        if (!BloodConfig.worldAllowed(target.getWorld().getName())) {
            return Result.WORLD;
        }
        if (!replaceable(target)) {
            return Result.OCCUPIED;
        }
        if (BloodAltars.at(target) != null) {
            return Result.OCCUPIED;
        }
        if (!target.getRelative(0, -1, 0).getType().isSolid()) {
            return Result.NO_FLOOR;
        }
        if (BloodConfig.requireUnderground()) {
            int daylight = target.getLightFromSky();
            if (daylight > 0) {
                return daylight >= FULL_DAYLIGHT ? Result.SKY : Result.DAYLIGHT;
            }
            if (!deep(target)) {
                return cover(target) == 0 ? Result.HOLLOW : Result.SHALLOW;
            }
        }
        if (AltarRegions.blocked(target.getLocation())) {
            return Result.REGION;
        }
        return Result.OK;
    }

    /** Air, or something placing a block would replace, like grass or snow layers. */
    public static boolean replaceable(Block block) {
        return block.isEmpty() || Tag.REPLACEABLE.isTagged(block.getType());
    }

    /**
     * Whether enough rock lies over the place. With a chamber, over its floor as a whole: a narrow shaft
     * the mage came down by (up to placement.shaft_columns of its columns) does not count against it.
     */
    static boolean deep(Block target) {
        if (covered(target.getWorld(), target.getX(), target.getY(), target.getZ())) {
            return true;
        }
        if (!BloodConfig.roomEnabled()) {
            return false;
        }
        int half = AltarRoom.halfWidth();
        int thin = 0;
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                if (!covered(target.getWorld(), target.getX() + dx, target.getY(), target.getZ() + dz)
                        && ++thin > BloodConfig.shaftColumns()) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether min_cover solid, light-blocking blocks lie above y here; stops looking once they are found. */
    static boolean covered(World world, int x, int y, int z) {
        int need = BloodConfig.minCover();
        int top = Math.min(world.getMaxHeight() - 1, y + BloodConfig.coverScanHeight());
        for (int at = y + 1; need > 0 && at <= top; at++) {
            if (world.getBlockAt(x, at, z).getType().isOccluding()) {
                need--;
            }
        }
        return need <= 0;
    }

    /** Solid, light-blocking blocks above the target, up to the scan height or the world top. */
    static int cover(Block target) {
        int top = Math.min(target.getWorld().getMaxHeight() - 1, target.getY() + BloodConfig.coverScanHeight());
        int count = 0;
        for (int y = target.getY() + 1; y <= top; y++) {
            if (target.getWorld().getBlockAt(target.getX(), y, target.getZ()).getType().isOccluding()) {
                count++;
            }
        }
        return count;
    }
}
