package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

/** A placed altar. Saved in data/bloodmagic/altars.json. */
public final class BloodAltar {

    private String id;
    private String ownerCharacter;
    private String ownerUuid;
    private String world;
    /** The block the altar was placed as; null on altars saved before this was recorded. */
    private String blockType;
    private int x;
    private int y;
    private int z;
    private float yaw;
    private int level;
    private String displayId;
    private long placedAt;
    private long lastSpreadAt;
    /** The side its chamber's way in is on; null on altars from before chambers had a gate. */
    private String gate;
    /** The look of its chamber (placement.room.styles); null on altars from before there was a choice. */
    private String style;
    /** When its keeper last gave the chamber another look; 0 for never. */
    private long styledAt;
    /** Blocks the altar changed, oldest first, so purification can put them back. */
    private List<CorruptedBlock> corrupted = new ArrayList<>();
    /** Furniture ids of the pedestals the altar set out around itself. */
    private List<String> pedestals = new ArrayList<>();

    /** One block the altar changed: where, what it was, and what the altar made it. */
    public record CorruptedBlock(int x, int y, int z, String original, String placed) {}

    public BloodAltar() {}

    public static BloodAltar create(String ownerCharacter, String ownerUuid, Block block, float yaw, long now) {
        BloodAltar altar = new BloodAltar();
        altar.id = UUID.randomUUID().toString();
        altar.ownerCharacter = ownerCharacter;
        altar.ownerUuid = ownerUuid;
        altar.world = block.getWorld().getName();
        altar.x = block.getX();
        altar.y = block.getY();
        altar.z = block.getZ();
        altar.yaw = yaw;
        altar.placedAt = now;
        return altar;
    }

    /** False when a hand edit left the file without the fields an altar needs. */
    public boolean isValid() {
        return id != null && !id.isBlank() && ownerCharacter != null && !ownerCharacter.isBlank()
                && world != null && !world.isBlank();
    }

    public String getId() {
        return id;
    }

    public String getOwnerCharacter() {
        return ownerCharacter;
    }

    public String getOwnerUuid() {
        return ownerUuid;
    }

    public String getBlockType() {
        return blockType;
    }

    public void setBlockType(String blockType) {
        this.blockType = blockType;
    }

    public String getWorld() {
        return world;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getZ() {
        return z;
    }

    public float getYaw() {
        return yaw;
    }

    /** Turns the altar square to its chamber, its front to this side. */
    void face(BlockFace side) {
        yaw = (AltarRoom.SIDES.indexOf(side) - 2) * 90f;
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = Math.max(0, level);
    }

    public UUID getDisplayId() {
        if (displayId == null) {
            return null;
        }
        try {
            return UUID.fromString(displayId);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public void setDisplayId(UUID displayId) {
        this.displayId = displayId != null ? displayId.toString() : null;
    }

    public long getPlacedAt() {
        return placedAt;
    }

    public long getLastSpreadAt() {
        return lastSpreadAt;
    }

    public void setLastSpreadAt(long lastSpreadAt) {
        this.lastSpreadAt = lastSpreadAt;
    }

    /** The side the chamber's gate is on, or null when it has none recorded. */
    public BlockFace getGate() {
        for (BlockFace side : AltarRoom.SIDES) {
            if (side.name().equals(gate)) {
                return side;
            }
        }
        return null;
    }

    public void setGate(BlockFace gate) {
        this.gate = gate != null ? gate.name() : null;
    }

    String getStyle() {
        return style;
    }

    void setStyle(String style) {
        this.style = style;
    }

    long getStyledAt() {
        return styledAt;
    }

    void setStyledAt(long styledAt) {
        this.styledAt = styledAt;
    }

    public List<CorruptedBlock> getCorrupted() {
        if (corrupted == null) {
            corrupted = new ArrayList<>();
        }
        return corrupted;
    }

    public List<String> getPedestals() {
        if (pedestals == null) {
            pedestals = new ArrayList<>();
        }
        return pedestals;
    }

    public String blockKey() {
        return key(world, x, y, z);
    }

    public String chunkKey() {
        return chunk(world, x >> 4, z >> 4);
    }

    /** The altar block, or null when its world is not loaded. */
    public Block block() {
        World loaded = Bukkit.getWorld(world);
        return loaded != null ? loaded.getBlockAt(x, y, z) : null;
    }

    /** Centre of the altar block, or null when its world is not loaded. */
    public Location center() {
        Block block = block();
        return block != null ? block.getLocation().clone().add(0.5, 0.5, 0.5) : null;
    }

    public static String key(String world, int x, int y, int z) {
        return world + "," + x + "," + y + "," + z;
    }

    public static String key(Block block) {
        return key(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    public static String chunk(String world, int chunkX, int chunkZ) {
        return world + "," + chunkX + "," + chunkZ;
    }
}
