package net.tfminecraft.magic.gear;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.tfminecraft.magic.Magic;
import net.tfminecraft.magic.Texts;
import net.tfminecraft.magic.util.MagicText;
import net.tfminecraft.tlibs.feedback.Message;
import net.tfminecraft.tlibs.feedback.MessageType;
import net.tfminecraft.magic.charge.Charge;
import net.tfminecraft.magic.charge.TierBands;
import net.tfminecraft.magic.gear.orb.GearOrbService;
import net.tfminecraft.magic.integration.SessionGuard;
import net.tfminecraft.magic.model.ElementDef;
import net.tfminecraft.magic.registry.ElementRegistry;
import net.tfminecraft.magic.session.ResonanceSession;

public final class GearChargeService {

    private static final Map<UUID, Confirm> CONFIRMS = new HashMap<>();

    private GearChargeService() {}

    private static final class Confirm {
        private final String stationKey;
        private final long expiresAt;
        private net.tfminecraft.magic.gear.ownership.GearIdentity.Token token;
        private UUID generation;
        private String itemHash;

        private Confirm(String stationKey, long expiresAt) {
            this.stationKey = stationKey;
            this.expiresAt = expiresAt;
        }
    }

    public static void clear(Player player) {
        CONFIRMS.remove(player.getUniqueId());
    }

    public static void tryApply(Player player, Location station, ItemStack hand) {
        Charge charge = Charge.fromItem(hand);
        if (charge == null) {
            Texts.refused(player, "gear.charge.not_charge");
            return;
        }
        if (charge.isBlank() || WeaponRequirement.highestBand(charge) <= 0) {
            Texts.refused(player, "gear.charge.blank");
            return;
        }
        var token = GearStationStore.property().identity().current(player);
        if (token.isEmpty()) {
            Texts.refused(player, "gear.charge.no_character");
            return;
        }
        GearStationStore.Occupancy occupancy = GearStationStore.get(station);
        if (occupancy == null) {
            Texts.refused(player, "gear.station.empty");
            return;
        }
        if (occupancy.isOrbSessionActive() || GearOrbService.isActive(station)) {
            Texts.refused(player, "gear.orbs.busy");
            return;
        }
        if (GearBrokenMarker.isBroken(occupancy.getItem())) {
            Texts.error(player, "gear.broken.charge");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        // Whoever charges a paid reset picks the weapon's new attunement, so only its owner may.
        if (occupancy.isReattune() && !net.tfminecraft.magic.gear.ownership.GearEffects.authorize(player, station, occupancy)) {
            Texts.error(player, "gear.reattune.not_yours");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        String stationKey = GearStationStore.key(station);
        List<Message> over = overResonance(player, charge);
        if (!over.isEmpty() && !confirmed(player, stationKey, occupancy, token.orElseThrow())) {
            Texts.warning(player, "gear.charge.warn");
            for (Message line : over) {
                line.send(player);
            }
            Texts.confirm(player, "gear.charge.warn_again");
            Confirm confirm = new Confirm(stationKey, System.currentTimeMillis() + GearCache.confirmMillis);
            confirm.token = token.orElseThrow(); confirm.generation = occupancy.generation();
            confirm.itemHash = net.tfminecraft.magic.gear.ownership.GearPropertyStore.hash(net.tfminecraft.magic.gear.ownership.GearItems.bytes(occupancy.getItem()));
            CONFIRMS.put(player.getUniqueId(), confirm);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.8f);
            return;
        }
        CONFIRMS.remove(player.getUniqueId());
        Map<String, Double> snapshot = new LinkedHashMap<>();
        for (String elementId : charge.getCappedElementIds()) {
            double fill = charge.getFill(elementId);
            if (fill > 0) {
                snapshot.put(elementId, fill);
            }
        }
        if (!net.tfminecraft.magic.gear.ownership.GearEffects.charge(player, token.orElseThrow(), station, hand, snapshot, charge.primaryElementId(), charge.getTier())) {
            Texts.refused(player, "gear.orbs.busy"); return;
        }
        Texts.info(player, "gear.charge.applied");
        player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1.2f);
    }

    private static boolean confirmed(Player player, String stationKey, GearStationStore.Occupancy occupancy, net.tfminecraft.magic.gear.ownership.GearIdentity.Token token) {
        Confirm confirm = CONFIRMS.get(player.getUniqueId());
        if (confirm == null || System.currentTimeMillis() > confirm.expiresAt) {
            return false;
        }
        return confirm.stationKey.equals(stationKey) && token.equals(confirm.token) && java.util.Objects.equals(occupancy.generation(), confirm.generation)
                && net.tfminecraft.magic.gear.ownership.GearPropertyStore.hash(net.tfminecraft.magic.gear.ownership.GearItems.bytes(occupancy.getItem())).equals(confirm.itemHash);
    }

    private static List<Message> overResonance(Player player, Charge charge) {
        List<Message> lines = new ArrayList<>();
        ResonanceSession session = Magic.plugin.getResonanceGuiManager().getSessionManager().get(player);
        for (ElementDef element : ElementRegistry.getAll()) {
            double fill = charge.getFill(element.getId());
            if (charge.getCap(element.getId()) <= 0 && fill <= 0) {
                continue;
            }
            int needed = TierBands.bandOf(element.getId(), fill);
            if (needed <= 0) {
                continue;
            }
            double actual = session == null ? 0.0 : session.getResonance(element.getId());
            int have = TierBands.bandOf(element.getId(), actual);
            if (have < needed) {
                String needNum = TierBands.numeral(needed);
                String haveNum = have <= 0 ? "-" : TierBands.numeral(have);
                lines.add(Texts.get(
                        MessageType.INFO,
                        "gear.charge.warn_line",
                        "element", Texts.coloured(MagicText.elementName(element)),
                        "need", needNum,
                        "have", haveNum));
            }
        }
        return lines;
    }

    public static void clear(Player player, net.tfminecraft.magic.gear.ownership.GearIdentity.Token outgoing) {
        Confirm confirm = CONFIRMS.get(player.getUniqueId());
        if (confirm != null && outgoing.equals(confirm.token)) clear(player);
    }
    public static void clearStale(Player player) {
        Confirm confirm = CONFIRMS.get(player.getUniqueId());
        if (confirm != null && !GearStationStore.property().identity().current(confirm.token, player)) clear(player);
    }
}
