package net.tfminecraft.magic.gear;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import io.lumine.mythic.lib.api.item.NBTItem;
import net.tfminecraft.magic.charge.TierBands;
import net.tfminecraft.magic.model.ElementDef;
import net.tfminecraft.magic.model.ElementVisibility;
import net.tfminecraft.magic.registry.ElementRegistry;
import net.tfminecraft.magic.util.MagicText;

public final class WeaponLore {

    private static final String BEGIN = "\u00A70\u00A71\u00A74\u00A7r";

    // TFMCCore's item tag with the lines stones have added, one per line.
    private static final String STONE_TEXT = "TFMCCORE_STONE_TEXT";
    private static final NamespacedKey STONE_COUNT = new NamespacedKey("tfmccore", "lorestone_lines");
    // The block's label and the lines that can follow it, also known to TFMCCore's StoneLines.
    private static final Pattern LABEL = Pattern.compile("Resonance|Unattuned");
    private static final Pattern BLOCK_LINE = Pattern.compile("|.+ (-|[IVXLCDM]+)|Rift \\d+%|Damaged"
            + "|Apply a charged charge at the station|Missing parts: .+|Holding \\d+ loose runes?"
            + "|Right-click an empty station to reclaim");

    private WeaponLore() {}

    public static ItemStack updateItem(ItemStack stack) {
        apply(stack);
        return stack;
    }

    // Keep the existing legacy text representation, formatting, and exact-string comparisons.
    @SuppressWarnings("deprecation")
    public static void apply(ItemStack stack) {
        if (!GearProvenance.isGear(stack)) {
            return;
        }
        GearProvenance.applyMajority(stack, GearProvenance.resolveParts(stack));
        WeaponRequirement requirement = WeaponRequirement.fromItem(stack);
        ItemMeta meta = stack.getItemMeta();
        List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        List<String> stoneLines = takeStoneLines(stack, lore);
        lore = stripBlock(lore);
        List<String> block = new ArrayList<>();
        int majority = GearProvenance.majorityOf(stack);
        if (majority > 0) {
            block.add(MagicText.format("{color:label_muted}Tier "
                    + MajorityTierResolver.toRoman(majority)));
        }
        if (!requirement.hasStored()) {
            block.add(MagicText.format("{color:label_muted}Unattuned"));
            block.add(MagicText.format("{color:label_muted}Apply a charged charge at the station"));
        } else {
            block.add(MagicText.format("{color:label_muted}Resonance"));
            for (ElementDef element : ElementRegistry.getAll()) {
                if (!ElementVisibility.shownOnCharge(element.getId())) {
                    continue;
                }
                double fill = requirement.aura().getFill(element.getId());
                if (requirement.aura().getCap(element.getId()) <= 0 && fill <= 0) {
                    continue;
                }
                String numeral = TierBands.numeralFor(element.getId(), fill);
                block.add(MagicText.elementName(element)
                        + MagicText.format(" {color:label_muted}" + (numeral.isEmpty() ? "-" : numeral)));
            }
        }
        int rift = WeaponRift.get(stack);
        if (rift > 0) {
            block.add(MagicText.format("{color:corruption}Rift {color:label_muted}" + rift + "%"));
        }
        if (GearBrokenMarker.isBroken(stack)) {
            block.add("");
            block.add(MagicText.format("{color:corruption}Damaged"));
            List<String> missing = GearProvenance.missingPartIds(stack);
            if (!missing.isEmpty()) {
                block.add(MagicText.format("{color:label_muted}Missing parts: " + String.join(", ", missing)));
            }
            int held = GearBrokenMarker.orphans(stack).size();
            if (held > 0) {
                block.add(MagicText.format("{color:label_muted}Holding " + held
                        + (held == 1 ? " loose rune" : " loose runes")));
            }
            block.add(MagicText.format("{color:label_muted}Right-click an empty station to reclaim"));
        }
        block.set(0, BEGIN + block.get(0));
        lore.addAll(block);
        lore.addAll(stoneLines);
        meta.setLore(lore);
        stack.setItemMeta(meta);
        requirement.persist(stack);
    }

    /**
     * Takes the lines a player wrote with a Lorestone out of the lore. They stand below the block, and
     * everything from the block on is written again. The tag holds them as TFMCCore wrote them; lines
     * that are no longer on the weapon do not come back. Older lines only have a count.
     */
    private static List<String> takeStoneLines(ItemStack stack, List<String> lore) {
        List<String> taken = new ArrayList<>();
        String tag = GearItemBuilder.mmoItemsPresent() ? NBTItem.get(stack).getString(STONE_TEXT) : null;
        if (tag == null || tag.isEmpty()) {
            return countedLines(stack, lore);
        }
        for (String line : tag.split("\n")) {
            String text = ChatColor.stripColor(line);
            for (int i = lore.size() - 1; i >= 0; i--) {
                if (text.equals(ChatColor.stripColor(lore.get(i)))) {
                    lore.remove(i);
                    taken.add(line);
                    break;
                }
            }
        }
        return taken;
    }

    /** The last lines below the block, at most as many as the weapon counts. */
    private static List<String> countedLines(ItemStack stack, List<String> lore) {
        int count = stack.getItemMeta().getPersistentDataContainer()
                .getOrDefault(STONE_COUNT, PersistentDataType.INTEGER, 0);
        int end = lore.size();
        while (end > 0 && !LABEL.matcher(plain(lore.get(end - 1))).matches()) {
            end--;
        }
        if (count <= 0 || end == 0) {
            return new ArrayList<>();
        }
        while (end < lore.size() && BLOCK_LINE.matcher(plain(lore.get(end))).matches()) {
            end++;
        }
        return new ArrayList<>(lore.subList(Math.max(end, lore.size() - count), lore.size()));
    }

    private static List<String> stripBlock(List<String> lore) {
        for (int i = 0; i < lore.size(); i++) {
            String line = lore.get(i);
            if (line != null && (line.contains(BEGIN) || line.contains("\u00A70\u00A71\u00A74"))) {
                return new ArrayList<>(lore.subList(0, i));
            }
        }
        for (int i = 0; i < lore.size(); i++) {
            String p = plain(lore.get(i)).toLowerCase(Locale.ROOT);
            if ("resonance".equals(p) || "unattuned".equals(p) || p.startsWith("tier ")) {
                return new ArrayList<>(lore.subList(0, i));
            }
        }
        return lore;
    }

    // Keep the existing legacy text representation, formatting, and exact-string comparisons.
    @SuppressWarnings("deprecation")
    private static String plain(String line) {
        if (line == null || line.isEmpty()) {
            return "";
        }
        String stripped = ChatColor.stripColor(line);
        stripped = stripped.replaceAll("(?i)#[0-9a-f]{6}", "");
        return stripped.replaceAll("\\s+", " ").trim();
    }
}
