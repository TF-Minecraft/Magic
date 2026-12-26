package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Vector3f;

import net.tfminecraft.interactiblefurniture.InteractibleFurniture;
import net.tfminecraft.interactiblefurniture.furniture.Furniture;
import net.tfminecraft.interactiblefurniture.furniture.FurnitureType;
import net.tfminecraft.interactiblefurniture.furniture.PlacedSlot;
import net.tfminecraft.interactiblefurniture.furniture.SlotDefinition;
import net.tfminecraft.interactiblefurniture.loaders.FurnitureLoader;
import net.tfminecraft.interactiblefurniture.manager.FurnitureManager;
import net.tfminecraft.interactiblefurniture.manager.handlers.FurniturePlacementHandler;
import net.tfminecraft.interactiblefurniture.manager.handlers.InteractionHandler;
import net.tfminecraft.magic.Magic;
import net.tfminecraft.magic.meditation.MeditationCache;
import net.tfminecraft.magic.util.PedestalFx;

/**
 * The altar sets out its own meditation ring: an InteractibleFurniture pedestal on every free spot
 * (open, on solid floor) at the meditation offsets around it. Those pedestals belong to the altar:
 * nobody can pick them up, carry them off or break them, and they go when it is purified (whatever
 * sits on them drops). Spots that are taken are left for the player's own pedestals. They are all
 * placed at once, but each comes up out of the floor in turn, a little higher in pitch than the last.
 */
public final class AltarPedestals {

    /** Ticks between one pedestal rising and the next, and how long each takes to come up. */
    static final long RISE_GAP = 5;
    static final int RISE_TICKS = 8;
    private static final float RISE_DEPTH = 1f;

    /** Pedestals of purified altars that were not loaded then; they go when their chunk loads. */
    private static final Set<String> LEFTOVERS = new LinkedHashSet<>();
    private static BloodStore store;

    private AltarPedestals() {}

    public static void init(BloodStore source) {
        LEFTOVERS.clear();
        store = source;
        LEFTOVERS.addAll(source.loadLeftovers());
    }

    public static void clear() {
        LEFTOVERS.clear();
        store = null;
    }

    static Set<String> leftovers() {
        return Set.copyOf(LEFTOVERS);
    }

    /** A place for a pedestal, in blocks from the altar, and which way its back is. */
    record Spot(int x, int z, int backX, int backZ) {}

    /** Where the altar's pedestals stand: in its chamber's walls, or without a chamber in a ring around it. */
    static List<Spot> spots(BloodAltar altar) {
        List<Spot> out = new ArrayList<>();
        Block stone = altar.getGate() != null ? altar.block() : null;
        if (stone == null) {
            for (int[] offset : ring()) {
                out.add(new Spot(offset[0], offset[1], Integer.signum(offset[0]), Integer.signum(offset[1])));
            }
            return out;
        }
        for (ChamberShape.Stand stand : ChamberShape.stands(new ChamberShape.Frame(stone, altar.getGate()))) {
            out.add(new Spot(stand.block().getX() - stone.getX(), stand.block().getZ() - stone.getZ(),
                    stand.outward().getModX(), stand.outward().getModZ()));
        }
        return out;
    }

    /** Whether the piece stands where the altar's pedestals stand now (see {@link #spots}). */
    private static boolean placed(BloodAltar altar, Furniture furniture) {
        return offset(altar, furniture, spots(altar).stream().map(spot -> new int[] {spot.x(), spot.z()}).toList());
    }

    /** Whether the piece stands on the altar's floor at one of these offsets from it. */
    private static boolean offset(BloodAltar altar, Furniture furniture, List<int[]> offsets) {
        Location floor = furniture.getOriginBlockLocation().orElse(null);
        if (floor == null || !altar.getWorld().equals(floor.getWorld().getName())
                || floor.getBlockY() != altar.getY() - 1) {
            return false;
        }
        int x = floor.getBlockX() - altar.getX();
        int z = floor.getBlockZ() - altar.getZ();
        return offsets.stream().anyMatch(each -> each[0] == x && each[1] == z);
    }

    /**
     * The altar's pedestals as they stand, for a rebuild; its chunks must be loaded. One whose furniture
     * was given a new id is known by its place, but only while as many are missing: otherwise some of
     * them may be the mage's own. Null when InteractibleFurniture cannot tell.
     */
    static List<Furniture> standing(BloodAltar altar) {
        FurnitureManager manager = manager();
        if (manager == null) {
            return altar.getPedestals().isEmpty() ? List.of() : null;
        }
        Map<UUID, Furniture> placed = manager.getPlacedFurniture();
        List<Furniture> out = new ArrayList<>();
        for (String id : altar.getPedestals()) {
            Furniture furniture = find(placed, id);
            if (furniture != null) {
                out.add(furniture);
            }
        }
        int missing = altar.getPedestals().size() - out.size();
        List<Furniture> others = missing == 0 ? List.of() : placed.values().stream()
                .filter(each -> MeditationCache.pedestalId.equals(each.getId()) && !each.isCarried() && !bound(each)
                        && (placed(altar, each) || offset(altar, each, List.of(ring()))))
                .toList();
        if (others.size() <= missing) {
            out.addAll(others);
        }
        return out;
    }

    /** The barrier blocks of the pieces that stand on these spots, or of those that do not. */
    static Set<Block> barriers(List<Furniture> pieces, List<Block> spots, boolean there) {
        Set<Block> out = new HashSet<>();
        for (Furniture piece : pieces) {
            if (spots.stream().anyMatch(spot -> piece.isOriginBlock(spot.getRelative(BlockFace.DOWN))) == there) {
                out.addAll(piece.getBarrierBlocks());
            }
        }
        return out;
    }

    /** The ring's offsets, the same as the meditation circle's. */
    static int[][] ring() {
        int card = MeditationCache.cardinalOffset;
        int diag = MeditationCache.diagonalOffset;
        return new int[][] {
            {card, 0}, {-card, 0}, {0, card}, {0, -card},
            {diag, diag}, {diag, -diag}, {-diag, diag}, {-diag, -diag}
        };
    }

    /** IF's yaw for a piece placed by someone at the altar looking out toward it (north 0, east 270). */
    static float yaw(int dx, int dz) {
        double bearing = Math.toDegrees(Math.atan2(dx, -dz));
        return (float) ((360 - Math.round(bearing)) % 360 + 360) % 360;
    }

    /** InteractibleFurniture's manager, or null while the plugin is not running. */
    static FurnitureManager manager() {
        Plugin loaded = Bukkit.getPluginManager().getPlugin("InteractibleFurniture");
        if (loaded == null || !loaded.isEnabled()) {
            return null;
        }
        InteractibleFurniture plugin = InteractibleFurniture.getInstance();
        return plugin != null ? plugin.getFurnitureManager() : null;
    }

    /** Sets out pedestals around the altar and remembers them; returns how many were placed. */
    public static int place(BloodAltar altar, Block center) {
        FurnitureType type = FurnitureLoader.getByString(MeditationCache.pedestalId);
        FurnitureManager manager = type != null ? manager() : null;
        if (manager == null) {
            return 0;
        }
        Map<UUID, Furniture> placed = manager.getPlacedFurniture();
        int count = 0;
        for (Spot place : spots(altar)) {
            Block spot = center.getRelative(place.x(), 0, place.z());
            Block floor = spot.getRelative(BlockFace.DOWN);
            if (!spot.isEmpty() || !floor.getType().isSolid()) {
                continue;
            }
            float yaw = yaw(place.backX(), place.backZ());
            Location at = spot.getLocation().add(0.5, 0, 0.5);
            ItemDisplay display = FurniturePlacementHandler.spawnDisplayEntity(type, at, yaw, BlockFace.UP);
            if (display == null) {
                continue;
            }
            Furniture furniture = new Furniture(type.getId(), display.getLocation(), display.getUniqueId(),
                    floor.getLocation(), BlockFace.UP);
            furniture.setYaw(yaw);
            FurniturePlacementHandler.placeBarrierBlocks(type.getLayers(), furniture, floor, BlockFace.UP);
            placed.put(display.getUniqueId(), furniture);
            InteractionHandler.spawnInteraction(furniture);
            manager.persistFurniture(furniture);
            altar.getPedestals().add(display.getUniqueId().toString());
            rise(display, at, floor.getBlockData(), count);
            count++;
        }
        return count;
    }

    /**
     * The pedestal starts sunk in the floor and comes up after order * RISE_GAP ticks, with a scrape
     * that climbs in pitch and a little dust from the floor. Only the look moves: it is already placed.
     */
    private static void rise(ItemDisplay display, Location at, BlockData floor, int order) {
        Transformation set = display.getTransformation();
        Runnable up = () -> {
            if (!display.isValid()) {
                return;
            }
            if (set != null) {
                display.setInterpolationDelay(0);
                display.setInterpolationDuration(RISE_TICKS);
                display.setTransformation(set);
            }
            at.getWorld().playSound(at, Sound.BLOCK_ANCIENT_DEBRIS_PLACE, 0.8f, 0.6f + 0.08f * order);
            at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 0.1, 0), 10, 0.3, 0.05, 0.3, 0, floor);
        };
        if (set == null || Magic.plugin == null) {
            up.run();
            return;
        }
        display.setTransformation(new Transformation(new Vector3f(set.getTranslation()).add(0, -RISE_DEPTH, 0),
                set.getLeftRotation(), set.getScale(), set.getRightRotation()));
        // At least two ticks, so the client has the sunk pedestal before it starts to move.
        Magic.plugin.getServer().getScheduler().runTaskLater(Magic.plugin, up, 2 + RISE_GAP * order);
    }

    /**
     * Sets the item on one of the altar's loaded pedestals: the one showing the artefact with the
     * replaced id (which goes), else the first empty one. False when none is loaded and free.
     */
    public static boolean offer(BloodAltar altar, ItemStack item, String replaced) {
        return offer(altar.getPedestals(), item, replaced);
    }

    private static boolean offer(List<String> pedestals, ItemStack item, String replaced) {
        FurnitureManager manager = manager();
        if (manager == null || item == null) {
            return false;
        }
        Map<UUID, Furniture> placed = manager.getPlacedFurniture();
        Furniture chosen = null;
        for (String id : pedestals) {
            Furniture furniture = find(placed, id);
            SlotDefinition slot = furniture != null ? itemSlot(furniture) : null;
            if (slot == null || !(Bukkit.getEntity(furniture.getEntityId()) instanceof ItemDisplay)) {
                continue;
            }
            Optional<PlacedSlot> active = furniture.getActiveSlot(slot.getId());
            if (active.isEmpty()) {
                chosen = chosen != null ? chosen : furniture;
            } else if (replaced != null && replaced.equals(BloodArtefacts.id(shown(active.get())))) {
                furniture.removeActiveSlot(slot.getId());
                chosen = furniture;
                break;
            }
        }
        if (chosen == null) {
            return false;
        }
        SlotDefinition slot = itemSlot(chosen);
        ItemDisplay display = (ItemDisplay) Bukkit.getEntity(chosen.getEntityId());
        chosen.getOrCreatePlacedSlot(slot.getId()).spawnDisplayStand(chosen.getLoc(), item, display, null);
        manager.persistFurniture(chosen);
        return true;
    }

    /**
     * Sets the altar's pedestals out where they belong now. Those that already stand there stay as they
     * are; the new ones are placed first, and only then does each old one hand over what stands on it
     * and go. An item is never held longer than it takes to move that one, and what finds no place is
     * left before the altar.
     */
    static void renew(BloodAltar altar, Block center, List<Furniture> standing) {
        List<String> ids = altar.getPedestals();
        ids.clear();
        standing.forEach(piece -> ids.add(piece.getEntityId().toString()));
        place(altar, center);
        BloodAltars.save();
        List<Furniture> old = standing.stream().filter(piece -> !placed(altar, piece)).toList();
        List<String> now = new ArrayList<>(ids);
        old.forEach(piece -> now.remove(piece.getEntityId().toString()));
        for (Furniture piece : old) {
            hand(altar, piece, now);
            if (manager().removePlugin(piece)) {
                ids.remove(piece.getEntityId().toString());
            }
        }
    }

    /** Moves what stands on the piece to a free one of these pedestals, or sets it down before the altar. */
    private static void hand(BloodAltar altar, Furniture piece, List<String> to) {
        SlotDefinition slot = itemSlot(piece);
        PlacedSlot active = slot != null ? piece.getActiveSlot(slot.getId()).orElse(null) : null;
        ItemStack item = active != null ? shown(active) : null;
        if (item == null) {
            return;
        }
        ItemStack moved = item.clone();
        piece.removeActiveSlot(slot.getId());
        boolean set = false;
        try {
            set = offer(to, moved, null);
        } finally {
            if (!set) {
                altar.center().getWorld().dropItem(altar.center(), moved);
            }
        }
    }

    /** A blood artefact on one of the altar's loaded pedestals, and the point above it. */
    public record Shown(Furniture furniture, PlacedSlot slot, ItemStack item, Location point) {}

    /** The blood artefacts on the altar's loaded pedestals. */
    static List<Shown> artefacts(BloodAltar altar) {
        FurnitureManager manager = manager();
        if (manager == null) {
            return List.of();
        }
        Map<UUID, Furniture> placed = manager.getPlacedFurniture();
        List<Shown> out = new ArrayList<>();
        for (String id : altar.getPedestals()) {
            Furniture furniture = find(placed, id);
            SlotDefinition slot = furniture != null ? itemSlot(furniture) : null;
            PlacedSlot active = slot != null ? furniture.getActiveSlot(slot.getId()).orElse(null) : null;
            ItemStack item = active != null ? shown(active) : null;
            Location point = BloodArtefacts.is(item) ? PedestalFx.artifactPoint(furniture) : null;
            if (point != null) {
                out.add(new Shown(furniture, active, item, point));
            }
        }
        return out;
    }

    /** Shows each artefact on the altar's pedestals restyled (a charged one glows). */
    static void restyle(BloodAltar altar, UnaryOperator<ItemStack> style) {
        FurnitureManager manager = manager();
        for (Shown shown : artefacts(altar)) {
            shown.slot().setCurrentItem(style.apply(shown.item().clone()));
            manager.persistFurniture(shown.furniture());
        }
    }

    /** The pedestal's first slot for an item (not for nested furniture), or null. */
    private static SlotDefinition itemSlot(Furniture furniture) {
        FurnitureType type = furniture.getType();
        if (type == null) {
            return null;
        }
        for (SlotDefinition slot : type.getSlots().values()) {
            if (!slot.isFurnitureSlot()) {
                return slot;
            }
        }
        return null;
    }

    /** What a slot shows: its item, or the item on its display stand. */
    private static ItemStack shown(PlacedSlot slot) {
        if (slot.getCurrentItem() != null || slot.getDisplayStandId() == null) {
            return slot.getCurrentItem();
        }
        Entity stand = Bukkit.getEntity(slot.getDisplayStandId());
        return stand instanceof ItemDisplay display ? display.getItemStack() : null;
    }

    /**
     * Takes the altar's pedestals away; whatever sits on them drops. Pedestals that are not loaded
     * stay bound and are removed when their chunk loads (see {@link #sweep()}).
     */
    public static void remove(BloodAltar altar) {
        FurnitureManager manager = manager();
        Map<UUID, Furniture> placed = manager != null ? manager.getPlacedFurniture() : Map.of();
        boolean left = false;
        for (String id : List.copyOf(altar.getPedestals())) {
            Furniture furniture = find(placed, id);
            if (furniture != null) {
                manager.removePlugin(furniture);
            } else {
                left |= LEFTOVERS.add(id);
            }
        }
        altar.getPedestals().clear();
        if (left) {
            save();
        }
    }

    /** Removes leftover pedestals that have loaded since their altar was purified. */
    public static void sweep() {
        FurnitureManager manager = LEFTOVERS.isEmpty() ? null : manager();
        if (manager == null) {
            return;
        }
        Map<UUID, Furniture> placed = manager.getPlacedFurniture();
        boolean changed = false;
        for (String id : List.copyOf(LEFTOVERS)) {
            Furniture furniture = find(placed, id);
            if (furniture != null) {
                manager.removePlugin(furniture);
            }
            if (furniture != null || !id.matches("[0-9a-fA-F-]{36}")) {
                LEFTOVERS.remove(id);
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    private static Furniture find(Map<UUID, Furniture> placed, String id) {
        try {
            return placed.get(UUID.fromString(id));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static void save() {
        if (store != null) {
            store.saveLeftovers(LEFTOVERS);
        }
    }

    /** The altar's own pedestals, and those of purified altars still waiting to go, are not for taking. */
    public static boolean bound(Furniture furniture) {
        return owner(furniture) != null
                || (furniture != null && furniture.getEntityId() != null
                        && LEFTOVERS.contains(furniture.getEntityId().toString()));
    }

    /** The altar a piece of furniture belongs to, or null. */
    public static BloodAltar owner(Furniture furniture) {
        if (furniture == null || furniture.getEntityId() == null) {
            return null;
        }
        String id = furniture.getEntityId().toString();
        for (BloodAltar altar : new ArrayList<>(BloodAltars.all())) {
            if (altar.getPedestals().contains(id)) {
                return altar;
            }
        }
        return null;
    }
}
