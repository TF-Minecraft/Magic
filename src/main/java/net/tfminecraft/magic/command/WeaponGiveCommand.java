package net.tfminecraft.magic.command;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import net.tfminecraft.magic.Cache;
import net.tfminecraft.magic.Texts;
import net.tfminecraft.magic.charge.TierBands;
import net.tfminecraft.magic.gear.*;
import net.tfminecraft.magic.model.ElementVisibility;
import net.tfminecraft.magic.registry.ElementRegistry;

/** Staff spawning uses the same builder and socket finalization as station crafting. */
public final class WeaponGiveCommand {
    private WeaponGiveCommand() {}

    static boolean allowed(CommandSender sender) {
        return !Cache.givePermission.isBlank() && sender.hasPermission(Cache.givePermission);
    }

    static boolean execute(CommandSender sender, String[] args) {
        if (!allowed(sender)) {
            Texts.error(sender, "weapon.no_permission");
            return true;
        }
        if (args.length < 7 || !"give".equalsIgnoreCase(args[1])) {
            Texts.usage(sender, "weapon.usage");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            Texts.error(sender, "weapon.not_online");
            return true;
        }
        GearType type = GearType.fromId(args[3]);
        ArchetypeDef archetype = ArchetypeRegistry.get(type);
        if (archetype == null) {
            Texts.error(sender, "weapon.unknown_archetype");
            return true;
        }
        String element = args[4].toLowerCase(Locale.ROOT);
        if (ElementRegistry.getById(element) == null || !ElementVisibility.shownOnCharge(element)) {
            Texts.error(sender, "weapon.unknown_element");
            return true;
        }
        double aura;
        try {
            aura = Double.parseDouble(args[5]);
        } catch (NumberFormatException ex) {
            Texts.error(sender, "weapon.invalid_aura");
            return true;
        }
        if (!Double.isFinite(aura) || aura <= 0 || TierBands.bandOf(element, aura) == 0) {
            Texts.error(sender, "weapon.invalid_aura");
            return true;
        }
        Map<String, PartDef> parts = new LinkedHashMap<>();
        for (int i = 6; i < args.length; i++) {
            PartDef part = PartRegistry.get(args[i]);
            if (part == null || part.isDisabled() || !part.supports(type)) {
                Texts.error(sender, "weapon.unknown_part", "part", args[i]);
                return true;
            }
            if (parts.putIfAbsent(part.getPartType(), part) != null) {
                Texts.error(sender, "weapon.one_per_category");
                return true;
            }
        }
        List<String> required = PartSlots.open(archetype, parts.get(PartSlots.CORE));
        if (!parts.keySet().equals(new HashSet<>(required))) {
            Texts.error(sender, "weapon.categories", "categories", String.join(", ", required));
            return true;
        }
        if (Arrays.stream(target.getInventory().getStorageContents()).noneMatch(slot -> slot == null || slot.getType().isAir())) {
            Texts.error(sender, "weapon.inventory_full");
            return true;
        }
        ItemStack item = GearItemBuilder.prepare(type, parts.values());
        if (item == null || item.getType().isAir() || item.getType() == Material.BARRIER) {
            Texts.error(sender, "weapon.build_failed");
            return true;
        }
        GearProvenance.stampInputs(item, Map.of());
        WeaponRequirement requirement = WeaponRequirement.fromItem(item);
        requirement.mergeAmounts(Map.of(element, aura));
        requirement.persist(item);
        item = GearItemBuilder.rewriteSockets(item, requirement.highestBand());
        target.getInventory().addItem(item);
        Texts.staff(sender, "weapon.gave", "type", type.getDisplayName(), "player", target.getName());
        return true;
    }

    static List<String> complete(CommandSender sender, String[] args) {
        if (!allowed(sender) || args.length == 1) return List.of();
        List<String> options = new ArrayList<>();
        if (args.length == 2) options.add("give");
        else if (!"give".equalsIgnoreCase(args[1])) return List.of();
        else if (args.length == 3) Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
        else if (args.length == 4) ArchetypeRegistry.getAll().keySet().forEach(t -> options.add(t.name().toLowerCase(Locale.ROOT)));
        else if (args.length == 5) ElementRegistry.getAllIds().stream().filter(ElementVisibility::shownOnCharge).forEach(options::add);
        else if (args.length >= 7) {
            GearType type = GearType.fromId(args[3]);
            ArchetypeDef archetype = ArchetypeRegistry.get(type);
            if (archetype == null) return List.of();
            Map<String, PartDef> selected = new LinkedHashMap<>();
            for (int i = 6; i < args.length - 1; i++) {
                PartDef part = PartRegistry.get(args[i]);
                if (part == null || part.isDisabled() || !part.supports(type)
                        || selected.putIfAbsent(part.getPartType(), part) != null) return List.of();
            }
            List<String> open = PartSlots.open(archetype, selected.get(PartSlots.CORE));
            if (!open.containsAll(selected.keySet())) return List.of();
            PartRegistry.matching(null, type).stream()
                    .filter(part -> open.contains(part.getPartType()) && !selected.containsKey(part.getPartType()))
                    .filter(part -> !PartSlots.CORE.equals(part.getPartType())
                            || PartSlots.open(archetype, part).containsAll(selected.keySet()))
                    .forEach(part -> options.add(part.getId()));
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).sorted().toList();
    }
}
