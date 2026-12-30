package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.tfminecraft.magic.Magic;

/**
 * What the voices gave a mage finds its way back: a knife or stone the mage still needs and has not had on
 * them (or in their ender chest) for gifts.return_hours is given again. Also tells them, once, that the
 * stone is ready for the next animal, wherever they are.
 */
final class BloodGifts {

    static LongSupplier clock = System::currentTimeMillis;

    private BloodGifts() {}

    /** Once a minute for every online mage the voices speak to. */
    static void tick(Player player, BloodRecord record) {
        if (player.isDead()) {
            return;
        }
        boolean changed = BloodConfig.giftReturnMillis() > 0 && look(player, record);
        if (record.getStage() == BloodStage.ANIMAL && record.getLastAnimalAt() != record.getThirstToldFor()
                && !AnimalRiteService.resting(record)) {
            record.setThirstToldFor(record.getLastAnimalAt());
            if (AnimalConfig.cooldownMillis() > 0) {
                WhisperService.tell(player, "blood.animal.thirsty");
            }
            changed = true;
        }
        if (changed) {
            BloodRecords.save(record);
        }
    }

    private static boolean look(Player player, BloodRecord record) {
        Set<BloodItemKind> needed = needed(record);
        Set<BloodItemKind> had = had(player, record.getCharacterId());
        boolean changed = false;
        for (BloodItemKind kind : BloodItemKind.values()) {
            if (!needed.contains(kind) || had.contains(kind)) {
                changed |= record.getMissing().remove(kind.key()) != null;
                continue;
            }
            long now = clock.getAsLong();
            Long since = record.getMissing().putIfAbsent(kind.key(), now);
            changed |= since == null;
            // With full hands it waits until there is room: it must not lie around for others.
            if (since != null && now - since >= BloodConfig.giftReturnMillis() && player.getInventory().firstEmpty() >= 0) {
                record.getMissing().remove(kind.key());
                WhisperService.give(player, BloodItems.create(kind, record.getCharacterId()));
                WhisperService.tell(player, "blood.gift_returns." + kind.key());
                Magic.plugin.getLogger().info("[Magic] Character " + record.getCharacterId() + " was given another "
                        + kind.key());
                changed = true;
            }
        }
        return changed;
    }

    private static Set<BloodItemKind> needed(BloodRecord record) {
        Set<BloodItemKind> needed = EnumSet.noneOf(BloodItemKind.class);
        if (record.getStage().atLeast(BloodStage.ANIMAL)) {
            needed.add(record.getStage() == BloodStage.ANIMAL ? BloodItemKind.RITUAL_KNIFE : BloodItemKind.BLOOD_KNIFE);
            if (BloodAltars.ofCharacter(record.getCharacterId()) == null) {
                needed.add(BloodItemKind.ALTAR);
            }
        }
        return needed;
    }

    private static Set<BloodItemKind> had(Player player, String character) {
        List<ItemStack> items = new ArrayList<>(Arrays.asList(player.getInventory().getContents()));
        items.addAll(Arrays.asList(player.getEnderChest().getContents()));
        items.add(player.getItemOnCursor());
        Set<BloodItemKind> had = EnumSet.noneOf(BloodItemKind.class);
        for (ItemStack item : items) {
            BloodItemKind kind = BloodItems.kind(item);
            if (kind != null && character.equalsIgnoreCase(BloodItems.owner(item))) {
                had.add(kind);
            }
        }
        return had;
    }
}
