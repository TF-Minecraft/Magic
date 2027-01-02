package net.tfminecraft.magic.listener;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

import io.lumine.mythic.lib.api.event.skill.PlayerCastSkillEvent;
import io.lumine.mythic.lib.skill.Skill;
import net.tfminecraft.magic.util.MagicText;
import net.tfminecraft.magic.Cache;
import net.tfminecraft.magic.Magic;
import net.tfminecraft.magic.Texts;
import net.tfminecraft.magic.charge.TierBands;
import net.tfminecraft.magic.gear.GearBrokenMarker;
import net.tfminecraft.magic.gear.GearHand;
import net.tfminecraft.magic.gear.GearHand.HeldSlot;
import net.tfminecraft.magic.gear.GearProvenance;
import net.tfminecraft.magic.gear.WeaponRequirement;
import net.tfminecraft.magic.gear.WeaponRift;
import net.tfminecraft.magic.gear.WeaponWear;
import net.tfminecraft.magic.integration.SkillIdResolver;
import net.tfminecraft.magic.model.ElementDef;
import net.tfminecraft.magic.registry.ElementRegistry;
import net.tfminecraft.magic.registry.SkillElementRegistry;
import net.tfminecraft.magic.session.ResonanceSession;

/**
 * The ways a mage weapon stops or taxes a spell.
 *
 * <p><b>Refusal</b> is a locked door. The spell's {@code skills.yml} tier is the
 * floor: the weapon must hold that element at that band, and the caster's resonance
 * must meet the same band. A high-attuned staff does not block a lower-tier spell.
 * Foreign element or a failed floor cancels before {@code whenCast} and costs
 * nothing. It is never called a whiff.
 *
 * <p><b>Overload</b> is carrying more than one staff. After refusal passes, the cast
 * always fumbles: mana and cooldown are spent, but the spell does not fire.
 *
 * <p><b>Rift</b> is a fumble. A flat percentage burnt into the weapon by bad orbs. It
 * is rolled only once refusal and overload have passed, and a failed roll spends mana
 * and cooldown.
 *
 * <p>Every spent cast (success, overload whiff, or rift whiff) also costs
 * {@code cast.wear_per_cast} vanilla durability on the held weapon, never the last point.
 * A weapon on its last point is worn out: it refuses every spell, for free, until repaired.
 */
public final class ResonanceCastListener implements Listener {

    private static final int CHAT_KEYS_MAX = 512;

    private static final Map<String, Long> lastRefuseChat = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerCastSkill(PlayerCastSkillEvent event) {
        if (Magic.plugin == null) {
            return;
        }
        Skill cast = event.getCast();
        if (!SkillIdResolver.isActiveCast(cast) || SkillIdResolver.isClassCast(cast)) {
            return;
        }
        String skillId = SkillIdResolver.resolveSkillId(cast);
        String elementId = SkillElementRegistry.elementOf(skillId);
        if (elementId == null) {
            return;
        }
        int spellTier = SkillElementRegistry.tierOf(skillId);
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        HeldSlot slot = GearHand.heldSlot(player);
        if (slot == null) {
            return;
        }
        ItemStack weapon = GearHand.held(player);
        if (weapon == null) {
            return;
        }
        if (GearBrokenMarker.isBroken(weapon)) {
            event.setCancelled(true);
            broken(player, weapon, elementId);
            return;
        }
        if (WeaponWear.isWorn(weapon)) {
            event.setCancelled(true);
            worn(player, weapon, elementId);
            return;
        }
        if (refuse(player, weapon, elementId, spellTier)) {
            event.setCancelled(true);
            return;
        }
        wearWeapon(player, slot, weapon);

        boolean overload = GearHand.staffCount(player) > 1;
        int rift = WeaponRift.get(weapon);
        boolean riftWhiff = !overload
                && rift > 0
                && ThreadLocalRandom.current().nextDouble() * 100.0 < rift;
        if (overload || riftWhiff) {
            cast.whenCast(event.getMetadata());
            event.setCancelled(true);
            if (overload) {
                staffOverloadWhiff(player);
            } else {
                whiff(player, rift);
            }
        }
    }

    private static void wearWeapon(Player player, HeldSlot slot, ItemStack weapon) {
        if (Cache.castWear <= 0
                || player.getGameMode() == GameMode.CREATIVE
                || CastDriftListener.isHeld(player)) {
            return;
        }
        WeaponWear.wear(weapon, Cache.castWear);
        GearHand.setHeld(player, slot, weapon);
    }

    /** @return true when this spell cannot fire on this weapon for this caster */
    private static boolean refuse(Player player, ItemStack weapon, String elementId, int spellTier) {
        double weaponFill = WeaponRequirement.fromItem(weapon).aura().getFill(elementId);
        ResonanceSession session = Magic.plugin.getResonanceGuiManager().getSessionManager().get(player);
        double playerFill = session == null ? 0.0 : session.getResonance(elementId);
        int weaponBand = TierBands.bandOf(elementId, weaponFill);
        int playerBand = TierBands.bandOf(elementId, playerFill);
        SpellTierGate.Refuse kind = SpellTierGate.refuse(weaponFill > 0, weaponBand, playerBand, spellTier);
        if (kind == SpellTierGate.Refuse.NONE) {
            return false;
        }
        Component element = elementName(elementId);
        String need = numeralOrDash(spellTier);
        String subtitle = switch (kind) {
            case FOREIGN -> "cast.refuse_sub_foreign";
            case WEAPON -> "cast.refuse_sub_weapon";
            default -> "cast.refuse_sub_spell";
        };
        Texts.title(player, "cast.refuse_title", subtitle, 25, "element", element);
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 0.7f, 1.4f);
        if (claimChat(player, weapon, elementId)) {
            switch (kind) {
                case FOREIGN -> Texts.info(player, "cast.refuse_chat_foreign", "element", element);
                case WEAPON -> Texts.info(player, "cast.refuse_chat_weapon",
                        "element", element, "have", numeralOrDash(weaponBand), "need", need);
                default -> Texts.info(player, "cast.refuse_chat_spell",
                        "element", element, "need", need, "have", numeralOrDash(playerBand));
            }
        }
        return true;
    }

    private static String numeralOrDash(int band) {
        String numeral = TierBands.numeral(band);
        return numeral.isEmpty() ? "-" : numeral;
    }

    /**
     * A damaged weapon refuses everything, so nothing is spent here either. Shares the
     * refusal rate limiter so a player holding one is told once, not once per cast.
     */
    private static void broken(Player player, ItemStack weapon, String elementId) {
        Texts.title(player, "cast.broken_title", "cast.broken_sub", 25);
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 0.7f, 0.6f);
        if (claimChat(player, weapon, elementId)) {
            Texts.info(player, "cast.broken_chat");
        }
    }

    /** A worn-out weapon refuses everything, so nothing is spent. Shares the refusal rate limiter. */
    private static void worn(Player player, ItemStack weapon, String elementId) {
        Texts.title(player, "cast.worn_title", "cast.worn_sub", 25);
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 0.7f, 0.6f);
        if (claimChat(player, weapon, elementId)) {
            Texts.info(player, "cast.worn_chat");
        }
    }

    private static void whiff(Player player, int rift) {
        player.playSound(player.getLocation(), Sound.BLOCK_LAVA_EXTINGUISH, SoundCategory.PLAYERS, 1.0f, 1.0f);
        Texts.title(player, "cast.whiff", "cast.whiff_sub", 20, "rift", rift);
    }

    private static void staffOverloadWhiff(Player player) {
        player.playSound(player.getLocation(), Sound.BLOCK_LAVA_EXTINGUISH, SoundCategory.PLAYERS, 1.0f, 1.0f);
        Texts.title(player, "cast.whiff", "cast.whiff_sub_staffs", 20);
    }

    /**
     * One chat line per player, weapon and element per window. The title still fires on
     * every refusal, so spamming a locked spell is loud without flooding chat.
     */
    private static boolean claimChat(Player player, ItemStack weapon, String elementId) {
        if (Cache.refuseChatMillis <= 0) {
            return true;
        }
        String key = player.getUniqueId() + "|" + elementId + "|" + GearProvenance.partsRaw(weapon);
        long now = System.currentTimeMillis();
        Long previous = lastRefuseChat.get(key);
        if (previous != null && now - previous < Cache.refuseChatMillis) {
            return false;
        }
        if (lastRefuseChat.size() > CHAT_KEYS_MAX) {
            lastRefuseChat.entrySet().removeIf(entry -> now - entry.getValue() > Cache.refuseChatMillis);
        }
        lastRefuseChat.put(key, now);
        return true;
    }

    private static Component elementName(String elementId) {
        ElementDef element = ElementRegistry.getById(elementId);
        return Texts.coloured(element == null ? elementId : MagicText.elementName(element));
    }

    public static void clearAll() {
        lastRefuseChat.clear();
    }
}
