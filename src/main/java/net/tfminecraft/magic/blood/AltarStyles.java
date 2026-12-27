package net.tfminecraft.magic.blood;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.tfminecraft.magic.Magic;
import net.tfminecraft.magic.Messages;
import net.tfminecraft.magic.blood.RoomTemplate.Style;

/**
 * Choosing the look of an altar's chamber (placement.room.styles). Crouching, a mage has the stone in their
 * hand, or their own altar under an empty one, show them one look after the other. The stone builds the one
 * it showed last once it is laid down; a standing altar's chamber takes it when its keeper touches the altar
 * upright within a few seconds, once a day at most.
 */
final class AltarStyles {

    /** How long a look shown at the altar waits to be taken, and a crouched click still asks for the next. */
    private static final long PICK_MILLIS = 10_000L;
    /** A held button repeats faster than this: all of it counts as one click. */
    private static final long HELD_MILLIS = 300L;
    private static final String STONE = "stone";

    /** The look a mage was shown last, by the stone they carry or by the altar with this id. */
    private record Pick(String where, Style style, long at) {}

    private static final Map<UUID, Pick> PICKS = new HashMap<>();
    private static final Map<UUID, Long> CLICKS = new HashMap<>();
    private static final Set<UUID> HINTED = new HashSet<>();
    static LongSupplier clock = System::currentTimeMillis;

    private AltarStyles() {}

    /** Whether there is anything to choose from. */
    static boolean offered() {
        return BloodConfig.isEnabled() && BloodConfig.roomEnabled() && RoomTemplate.keys().size() > 1;
    }

    /** The carried stone shows its look, the next one when asked again, and its outline at target (or null). */
    static void turn(Player player, ItemStack stone, Block target) {
        if (held(player)) {
            return;
        }
        String denied = AltarService.denied(player, stone);
        if (denied != null) {
            player.sendMessage(Messages.get(denied));
            return;
        }
        Style style = RoomTemplate.style(BloodItems.style(stone));
        if (pick(player, STONE) != null) {
            style = RoomTemplate.next(style);
        }
        BloodItems.setStyle(stone, style.key());
        PICKS.put(player.getUniqueId(), new Pick(STONE, style, clock.getAsLong()));
        WhisperService.tell(player, "blood.altar.room.carried", "room", style.name());
        if (target != null && AltarPlacement.check(target) == AltarPlacement.Result.OK) {
            AltarRoom.Plan room = AltarRoom.plan(target,
                    AltarService.side(player.getLocation().getYaw() + 180f), style);
            AltarOutline.show(player, target, room.cause(), room.gate());
        }
    }

    /** The keeper's empty hand on their altar. False when that is only a touch. */
    static boolean touched(Player player, BloodAltar altar) {
        Pick pick = pick(player, altar.getId());
        if (!offered() || !player.isSneaking() && pick == null) {
            return false;
        }
        if (held(player)) {
            return true;
        }
        long left = altar.getStyledAt() + BloodConfig.roomChangeMillis() - clock.getAsLong();
        if (busy(player)) {
            WhisperService.tell(player, "blood.altar.room.busy");
        } else if (left > 0) {
            WhisperService.tell(player, "blood.altar.room.wait", "wait", AnimalRiteService.words(left));
        } else if (player.isSneaking()) {
            show(player, altar, pick);
        } else {
            change(player, altar, pick.style());
        }
        return true;
    }

    private static void show(Player player, BloodAltar altar, Pick last) {
        Style current = RoomTemplate.find(altar.getStyle());
        Style style = RoomTemplate.next(last != null ? last.style() : current);
        if (style.equals(current)) {
            style = RoomTemplate.next(style);
        }
        AltarRoom.Plan room = possible(player, altar, style);
        if (room == null) {
            return;
        }
        PICKS.put(player.getUniqueId(), new Pick(altar.getId(), style, clock.getAsLong()));
        WhisperService.tell(player, "blood.altar.room.shown", "room", style.name());
        AltarOutline.show(player, altar.block(), null, room.gate());
    }

    private static void change(Player player, BloodAltar altar, Style style) {
        PICKS.remove(player.getUniqueId());
        AltarRoom.Plan room = possible(player, altar, style);
        if (room == null) {
            return;
        }
        if (AltarService.claimed(player, altar.block(), room.gate(), altar)) {
            WhisperService.tell(player, "blood.altar.room.claimed");
            return;
        }
        // The claim plugins just asked may have changed something, so the rebuild can still refuse.
        long before = altar.getStyledAt();
        altar.setStyledAt(clock.getAsLong());
        if (told(player, altar, AltarService.rebuild(altar, style)) == null) {
            altar.setStyledAt(before);
            return;
        }
        AltarOutline.hide(player.getUniqueId());
        BloodFx.play("altar_placed", altar.center(), player);
        WhisperService.tell(player, "blood.altar.room.done", "room", style.name());
        Magic.plugin.getLogger().info("[Magic] Blood altar " + altar.getId() + ": " + player.getName()
                + " chose the chamber " + style.key());
    }

    /** What the change would do, or null after telling the mage why it cannot be. */
    private static AltarRoom.Plan possible(Player player, BloodAltar altar, Style style) {
        return told(player, altar, AltarService.draft(altar, style));
    }

    /** The plan if it can be built, or null after telling the mage why it cannot. */
    private static AltarRoom.Plan told(Player player, BloodAltar altar, AltarRoom.Plan room) {
        if (room == null) {
            WhisperService.tell(player, "blood.altar.room.unavailable");
            return null;
        }
        if (room.verdict() == AltarRoom.Verdict.OK) {
            return room;
        }
        PICKS.remove(player.getUniqueId());
        AltarService.logRefusal(player, altar.block(), "chamber", room.verdict().name().toLowerCase(Locale.ROOT));
        AltarOutline.show(player, altar.block(), room.cause(), null);
        WhisperService.tell(player, "blood.altar.room."
                + (room.verdict() == AltarRoom.Verdict.REGION ? "claimed" : "blocked"));
        return null;
    }

    /** Something lies on the altar, or its keeper's mind is elsewhere: no time to move the walls. */
    private static boolean busy(Player player) {
        UUID id = player.getUniqueId();
        return AnimalRiteService.bindingOf(id) != null || CharacterRiteService.hasRite(id) || QuestionService.asking(id)
                || BloodMeditation.isMeditating(id) || CarryService.carried(player) != null;
    }

    /** Tells the keeper of a chamber from before there was a choice about it, once each time they come online. */
    static void hint(Player player, BloodAltar altar) {
        if (offered() && altar.getStyle() == null && HINTED.add(player.getUniqueId())) {
            WhisperService.tell(player, "blood.altar.room.hint");
        }
    }

    private static Pick pick(Player player, String where) {
        Pick pick = PICKS.get(player.getUniqueId());
        return pick != null && pick.where().equals(where) && clock.getAsLong() - pick.at() <= PICK_MILLIS ? pick : null;
    }

    private static boolean held(Player player) {
        long now = clock.getAsLong();
        Long last = CLICKS.put(player.getUniqueId(), now);
        return last != null && now - last < HELD_MILLIS;
    }

    static void forget(UUID player) {
        PICKS.remove(player);
        CLICKS.remove(player);
        HINTED.remove(player);
    }

    static void clear() {
        PICKS.clear();
        CLICKS.clear();
        HINTED.clear();
    }
}
