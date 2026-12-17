package net.tfminecraft.magic.util;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import net.tfminecraft.magic.Texts;
import net.tfminecraft.tlibs.TLibs;
import net.tfminecraft.tlibs.feedback.Message;
import net.tfminecraft.tlibs.feedback.MessageType;
import net.tfminecraft.tlibs.objects.api.subapi.StringFormatter;

public final class CostFormatter {

    private CostFormatter() {}

    public static void appendInput(List<String> lore, Map<String, Integer> costs) {
        if (lore == null || costs == null || costs.isEmpty()) {
            return;
        }
        lore.add("");
        lore.add(Texts.line("menu.materials"));
        lines(costs).forEach(line -> lore.add(line.legacy()));
    }

    public static List<Message> lines(Map<String, Integer> map) {
        List<Message> result = new ArrayList<>();
        if (map == null || map.isEmpty()) {
            return result;
        }
        TreeSet<String> paths = new TreeSet<>(Comparator.nullsLast(Comparator.naturalOrder()));
        paths.addAll(map.keySet());
        for (String path : paths) {
            Integer amount = map.get(path);
            if (path == null || amount == null) {
                continue;
            }
            result.add(Texts.get(MessageType.INFO, "menu.material",
                    "item", Texts.coloured(displayName(path)), "amount", amount));
        }
        return result;
    }

    private static String displayName(String path) {
        try {
            ItemStack item = TLibs.getItemAPI().getCreator().getItemFromPath(path);
            if (item != null && item.getType() != Material.AIR) {
                String name = StringFormatter.getName(item);
                if (name != null && !name.isBlank()) {
                    return name;
                }
            }
        } catch (Exception ignored) {
            // fall through to path
        }
        return path;
    }
}
