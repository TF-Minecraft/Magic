package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import net.tfminecraft.magic.Magic;

/**
 * After the stone refuses a place, or shows its mage a look for the chamber, the chamber's edges glow
 * through the rock for a few seconds, with the block in its way if one is to blame and the way in if that
 * is known. Only the mage sees them.
 */
final class AltarOutline {

    private static final long SHOWN_TICKS = 160L;
    private static final float THICKNESS = 0.05f;
    private static final Color EDGE = Color.fromRGB(0xD10202);
    private static final Color CAUSE = Color.fromRGB(0xFFD27F);
    private static final Color GATE = Color.fromRGB(0xF2E6D8);
    private static final Map<UUID, List<Entity>> SHOWN = new HashMap<>();

    private AltarOutline() {}

    static void show(Player player, Block target, Block cause, BlockFace gate) {
        hide(player.getUniqueId());
        List<Entity> parts = new ArrayList<>();
        float side = AltarRoom.size();
        float height = BloodConfig.roomHeight();
        Location middle = target.getLocation().clone().add(0.5, height / 2.0, 0.5);
        for (int a = -1; a <= 1; a += 2) {
            for (int b = -1; b <= 1; b += 2) {
                parts.add(part(player, middle.clone().add(0, a * height / 2, b * side / 2),
                        new Vector3f(side, THICKNESS, THICKNESS), Material.RED_CONCRETE, EDGE));
                parts.add(part(player, middle.clone().add(a * side / 2, b * height / 2, 0),
                        new Vector3f(THICKNESS, THICKNESS, side), Material.RED_CONCRETE, EDGE));
                parts.add(part(player, middle.clone().add(a * side / 2, 0, b * side / 2),
                        new Vector3f(THICKNESS, height, THICKNESS), Material.RED_CONCRETE, EDGE));
            }
        }
        if (cause != null) {
            parts.add(part(player, cause.getLocation().clone().add(0.5, 0.5, 0.5), new Vector3f(1.02f, 1.02f, 1.02f),
                    Material.ORANGE_STAINED_GLASS, CAUSE));
        }
        if (gate != null) {
            gate(player, middle, gate, side, height, parts);
        }
        SHOWN.put(player.getUniqueId(), parts);
        Bukkit.getScheduler().runTaskLater(Magic.plugin, () -> {
            // A newer outline has taken this one's place and runs on its own time.
            if (SHOWN.get(player.getUniqueId()) == parts) {
                hide(player.getUniqueId());
            }
        }, SHOWN_TICKS);
    }

    /** Two posts and a lintel around the way in, a hair outside the chamber's edges. */
    private static void gate(Player player, Location middle, BlockFace gate, float side, float height,
            List<Entity> parts) {
        double out = side / 2 + THICKNESS;
        float wide = ChamberShape.GATE_HALF * 2 + 1;
        Location sill = middle.clone().add(gate.getModX() * out, 0, gate.getModZ() * out);
        for (int a = -1; a <= 1; a += 2) {
            parts.add(part(player, sill.clone().add(gate.getModZ() * a * wide / 2, 0, gate.getModX() * a * wide / 2),
                    new Vector3f(THICKNESS, height, THICKNESS), Material.WHITE_CONCRETE, GATE));
        }
        parts.add(part(player, sill.clone().add(0, height / 2, 0),
                new Vector3f(gate.getModX() == 0 ? wide : THICKNESS, THICKNESS, gate.getModZ() == 0 ? wide : THICKNESS),
                Material.WHITE_CONCRETE, GATE));
    }

    private static Entity part(Player player, Location at, Vector3f scale, Material look, Color glow) {
        ItemDisplay display = at.getWorld().spawn(at, ItemDisplay.class, made -> {
            made.setVisibleByDefault(false);
            made.setPersistent(false);
            made.setItemStack(new ItemStack(look));
            made.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), scale, new AxisAngle4f()));
            made.setGlowing(true);
            made.setGlowColorOverride(glow);
        });
        player.showEntity(Magic.plugin, display);
        return display;
    }

    static void hide(UUID player) {
        List<Entity> parts = SHOWN.remove(player);
        if (parts != null) {
            parts.forEach(Entity::remove);
        }
    }

    static void clear() {
        for (UUID player : List.copyOf(SHOWN.keySet())) {
            hide(player);
        }
    }

    static int parts(UUID player) {
        return SHOWN.getOrDefault(player, List.of()).size();
    }
}
