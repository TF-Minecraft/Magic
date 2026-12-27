package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import java.util.Collection;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;

import net.tfminecraft.magic.Magic;
import net.tfminecraft.magic.Messages;

/**
 * Animal sacrifices. The mage binds a living animal onto their altar with their ritual knife; it hangs
 * still on the stone until the same knife cuts it or it breaks free. The cut does not kill: the animal
 * bleeds out on the stone (animal.rite.bleed_seconds) while the mage stays close, its heart slowing,
 * and only then does the stone drink and the sacrifice count. Stepping away, switching character or
 * leaving spills it, wasted. Seven different kinds, one per rolling day, taken from other keepers,
 * finish the stage.
 */
public final class AnimalRiteService {

    public enum Bind {
        OK,
        NOT_STAGE,
        NOT_KNIFE,
        NO_ALTAR,
        NOT_SPECIES,
        KNOWN,
        COOLDOWN,
        STALE,
        NOT_STOLEN,
        /** Its owner has already given as many as one owner may. */
        SAME_OWNER,
        TOO_FAR,
        BUSY
    }

    /**
     * A binding: whose, onto which altar, until when; cutFrom is when the cut may come, cutAt when it
     * started to bleed (0 before), warned whether its mage has been warned: of it slipping free before the
     * cut, of stepping too far after it.
     */
    private record Bound(UUID mage, String character, String altarId, long expiresAt, Judged judged,
            long cutFrom, long cutAt, boolean draining, boolean warned) {
        Bound heldUntil(long from) {
            return new Bound(mage, character, altarId, expiresAt, judged, from, cutAt, draining, warned);
        }

        Bound cut(long at) {
            return new Bound(mage, character, altarId, expiresAt, judged, cutFrom, at, false, false);
        }

        Bound halfway() {
            return new Bound(mage, character, altarId, expiresAt, judged, cutFrom, cutAt, true, warned);
        }

        Bound warn() {
            return new Bound(mage, character, altarId, expiresAt, judged, cutFrom, cutAt, draining, true);
        }
    }

    /** Whether the stone wants an animal (OK, or why not), and whose it is. */
    private record Judged(Bind verdict, List<HusbandryOwners.Owner> owners, Set<String> from, boolean stolen) {}

    /** The blow that ties the animal is never also the one that cuts it. */
    private static final long STRIKE_GAP_MILLIS = 500L;
    private static final long MINUTE_MILLIS = 60_000L;
    private static final long SLIPPING_MILLIS = 10_000L;
    private static final long WRONG_BLADE_MILLIS = 3_000L;
    /** What each mage has been told of which animal already, so it is said once. */
    private static final Map<UUID, Set<String>> TOLD = new HashMap<>();
    private static final Map<UUID, Long> WRONG_BLADE = new HashMap<>();

    private static final Map<UUID, Bound> BOUND = new HashMap<>();
    private static final String ARRIVED = "arrived ";
    private static final String LEASHED = "leashed ";
    static LongSupplier clock = System::currentTimeMillis;

    private AnimalRiteService() {}

    /** Tries to bind the animal onto the player's altar. */
    public static Bind bind(Player player, LivingEntity animal) {
        String character = AltarService.currentCharacter(player);
        BloodRecord record = BloodRecords.get(character);
        if (!BloodConfig.isEnabled() || record == null || record.getStage() != BloodStage.ANIMAL) {
            return Bind.NOT_STAGE;
        }
        ItemStack knife = player.getInventory().getItemInMainHand();
        if (!BloodItems.is(knife, BloodItemKind.RITUAL_KNIFE) || !character.equalsIgnoreCase(BloodItems.owner(knife))) {
            return Bind.NOT_KNIFE;
        }
        BloodAltar altar = BloodAltars.ofCharacter(character);
        Location top = altar != null ? altar.center() : null;
        if (top == null) {
            return Bind.NO_ALTAR;
        }
        if (!AnimalConfig.isSpecies(animal.getType())) {
            return Bind.NOT_SPECIES;
        }
        Judged judged = judge(player, record, animal);
        if (judged.verdict() != Bind.OK) {
            return judged.verdict();
        }
        if (animal.getWorld() != top.getWorld()
                || animal.getLocation().distance(top) > AnimalConfig.bindRange()) {
            return Bind.TOO_FAR;
        }
        if (bindingOf(player.getUniqueId()) != null || isBound(animal.getUniqueId())) {
            return Bind.BUSY;
        }
        // A lead comes off as it goes onto the stone, back to the hand that held it.
        if (animal.isLeashed()) {
            Entity holder = animal.getLeashHolder();
            animal.setLeashHolder(null);
            WhisperService.give(player, new ItemStack(Material.LEAD));
            if (!judged.from().isEmpty()) {
                Location loc = animal.getLocation();
                String where = loc.getWorld().getName() + " " + loc.getBlockX() + " " + loc.getBlockY() + " " + loc.getBlockZ();
                String holderDesc = holder != null
                        ? holder.getType().name() + "(" + holder.getUniqueId() + ")"
                        : "unknown";
                Bukkit.getLogger().info("[Magic] Blood rite UNLEASH(ALTAR_BIND): actor=" + player.getName() + "(" + player.getUniqueId() + ")"
                        + " character=" + character
                        + " holder=" + holderDesc
                        + " animal=" + animal.getType().name() + "(" + animal.getUniqueId() + ")"
                        + " at " + where);
            }
        }
        if (!animal.teleport(top.clone().add(0, 0.5, 0))) {
            return Bind.TOO_FAR;
        }
        long now = clock.getAsLong();
        long expires = now + AnimalConfig.bindSeconds() * 1000L;
        animal.setAI(false);
        // Saved on the animal so an unload, crash or restart can never leave it frozen for good.
        animal.getPersistentDataContainer().set(boundKey(), PersistentDataType.LONG, expires);
        BloodFx.play("animal_bound", top, player);
        BOUND.put(animal.getUniqueId(), new Bound(player.getUniqueId(), character, altar.getId(),
                expires, judged, now, 0, false, false));
        return Bind.OK;
    }

    /** Whether the stone wants this animal, one of its kinds, from this mage now; and whose it is. */
    private static Judged judge(Player player, BloodRecord record, Entity animal) {
        List<HusbandryOwners.Owner> owners = HusbandryOwners.of(animal.getUniqueId());
        Set<String> from = HusbandryOwners.keys(animal.getUniqueId(), owners);
        boolean stolen = HusbandryOwners.stolen(player, animal.getUniqueId(), owners);
        Bind verdict = Bind.OK;
        if (record.hasSpecies(speciesKey(animal))) {
            verdict = Bind.KNOWN;
        } else if (stolen && stale(animal.getUniqueId())) {
            verdict = Bind.STALE;
        } else if (resting(record)) {
            verdict = Bind.COOLDOWN;
        } else if (AnimalConfig.requireStolen() && !stolen) {
            verdict = Bind.NOT_STOLEN;
        } else if (stolen && robbedEnough(record, from)) {
            verdict = Bind.SAME_OWNER;
        }
        return new Judged(verdict, owners, from, stolen);
    }

    /** The stone is still drinking the last one (animal.cooldown_hours). */
    static boolean resting(BloodRecord record) {
        return record.getLastAnimalAt() > 0
                && clock.getAsLong() - record.getLastAnimalAt() < AnimalConfig.cooldownMillis();
    }

    /** Remaining cooldown in milliseconds (only meaningful while {@link #resting(BloodRecord)}). */
    static long cooldownLeft(BloodRecord record) {
        return record.getLastAnimalAt() + AnimalConfig.cooldownMillis() - clock.getAsLong();
    }

    /** Whether a stolen animal has been led away longer than animal.fresh_hours allows. */
    static boolean stale(UUID animal) {
        long window = AnimalConfig.freshMillis();
        if (window <= 0) {
            return false;
        }
        long since = HusbandryOwners.ledAwaySince(animal);
        return since > 0 && clock.getAsLong() - since > window;
    }

    /** How long the stone still drinks, in words: whole hours from an hour and a half, never under five minutes. */
    static String wait(BloodRecord record) {
        return words(record.getLastAnimalAt() + AnimalConfig.cooldownMillis() - clock.getAsLong());
    }

    /** This many milliseconds in the same words. */
    static String words(long left) {
        long minutes = Math.max(5, (left + MINUTE_MILLIS - 1) / MINUTE_MILLIS);
        long hours = (minutes + 30) / 60;
        String key = "blood.animal.wait." + (hours > 1 ? "hours" : minutes > 50 ? "hour" : "minutes");
        return Messages.getRaw(key).replace("{n}", String.valueOf(hours > 1 ? hours : minutes));
    }

    /** Tells the mage why the stone will not have an animal, or that it will. */
    private static void answer(Player player, BloodRecord record, Bind verdict, String welcome) {
        if (verdict == Bind.OK) {
            WhisperService.tell(player, welcome);
            return;
        }
        String key = "blood.animal.bind." + verdict.name().toLowerCase(Locale.ROOT);
        if (verdict == Bind.COOLDOWN) {
            WhisperService.tell(player, key, "wait", wait(record));
        } else {
            WhisperService.tell(player, key);
        }
    }

    /** The ritual knife put to an animal: binds it, or tells the mage why not. */
    static Bind knife(Player player, LivingEntity animal) {
        Bind result = bind(player, animal);
        String reason = result.name().toLowerCase(Locale.ROOT);
        answer(player, BloodRecords.get(AltarService.currentCharacter(player)), result, "blood.animal.bind.ok");
        if (result != Bind.OK) {
            AltarService.logRefusal(player, animal.getLocation().getBlock(), "animal",
                    reason + ", " + speciesKey(animal) + " " + animal.getUniqueId());
        }
        return result;
    }

    /** This player's altar while it waits for animals, or null. */
    private static BloodAltar hungry(Player player) {
        String character = BloodConfig.isEnabled() ? AltarService.currentCharacter(player) : null;
        BloodRecord record = character != null ? BloodRecords.get(character) : null;
        return record != null && record.getStage() == BloodStage.ANIMAL ? BloodAltars.ofCharacter(character) : null;
    }

    private static boolean inside(BloodAltar altar, Entity entity) {
        return altar != null && AltarRoom.chamberOf(entity.getLocation().getBlock()) == altar;
    }

    /**
     * In their own chamber a mage's blows never wound a loose animal the stone might take, which would
     * only waste it: the ritual knife ties it down as a click with it does, and for any other weapon the
     * voice asks for the knife.
     */
    static void onStrike(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof LivingEntity animal)
                || !AnimalConfig.isSpecies(animal.getType()) || isBound(animal.getUniqueId())
                || !inside(hungry(player), animal)) {
            return;
        }
        event.setCancelled(true);
        long now = clock.getAsLong();
        if (BloodItems.is(player.getInventory().getItemInMainHand(), BloodItemKind.RITUAL_KNIFE)) {
            if (knife(player, animal) == Bind.OK) {
                BOUND.computeIfPresent(animal.getUniqueId(), (id, bound) -> bound.heldUntil(now + STRIKE_GAP_MILLIS));
            }
        } else if (now - WRONG_BLADE.getOrDefault(player.getUniqueId(), 0L) >= WRONG_BLADE_MILLIS) {
            WRONG_BLADE.put(player.getUniqueId(), now);
            WhisperService.tell(player, "blood.animal.use_knife");
        }
    }

    /** What the mage's stone waits for next while it takes animals: ready, cooldown or bound; null if nothing. */
    static String next(Player player, BloodRecord record) {
        if (record.getStage() != BloodStage.ANIMAL) {
            return null;
        }
        UUID animal = bindingOf(player.getUniqueId());
        if (animal != null) {
            return BOUND.get(animal).cutAt() > 0 ? null : "bound";
        }
        return resting(record) ? "cooldown" : "ready";
    }

    /** True the first time this is asked for the mage since they came. */
    private static boolean first(Player player, String what, Entity animal) {
        return TOLD.computeIfAbsent(player.getUniqueId(), id -> new HashSet<>()).add(what + animal.getUniqueId());
    }

    /** A mage who has come to their chamber with an animal hears once whether the stone wants it, or why not. */
    private static void greet(Player player) {
        BloodAltar altar = hungry(player);
        if (!inside(altar, player) || bindingOf(player.getUniqueId()) != null) {
            return;
        }
        BloodRecord record = BloodRecords.get(altar.getOwnerCharacter());
        Set<String> told = TOLD.getOrDefault(player.getUniqueId(), Set.of());
        Bind said = null;
        int reach = AltarRoom.size();
        for (Entity entity : player.getNearbyEntities(reach, reach, reach)) {
            if (!AnimalConfig.isSpecies(entity.getType()) || told.contains(ARRIVED + entity.getUniqueId())
                    || isBound(entity.getUniqueId()) || !inside(altar, entity)) {
                continue;
            }
            Bind verdict = judge(player, record, entity).verdict();
            if (said == null) {
                said = verdict;
                answer(player, record, verdict, "blood.animal.arrived");
            }
            if (verdict == said) {
                // One word for all of a kind; what is said of the others follows a second later.
                first(player, ARRIVED, entity);
            }
        }
    }

    /**
     * True when this player's current character is in the animal sacrifice stage, has an altar,
     * is off the daily sacrifice cooldown, has no animal bound yet, and still needs this animal's
     * species (owned by another account). Cooking calls this via reflection so Blood Magic mages
     * can untie or re-leash a tied animal needed for their sacrifice.
     */
    public static boolean canStealLeashed(Player player, LivingEntity animal) {
        if (player == null || animal == null || !BloodConfig.isEnabled()) {
            return false;
        }
        String character = AltarService.currentCharacter(player);
        BloodRecord record = BloodRecords.get(character);
        if (record == null || record.getStage() != BloodStage.ANIMAL) {
            return false;
        }
        if (BloodAltars.ofCharacter(character) == null) {
            return false;
        }
        if (!AnimalConfig.isSpecies(animal.getType()) || record.hasSpecies(speciesKey(animal))) {
            return false;
        }
        if (resting(record)) {
            return false;
        }
        if (bindingOf(player.getUniqueId()) != null || isBound(animal.getUniqueId())) {
            return false;
        }
        List<HusbandryOwners.Owner> owners = HusbandryOwners.of(animal.getUniqueId());
        return HusbandryOwners.stolen(player, animal.getUniqueId(), owners)
                && !stale(animal.getUniqueId())
                && !robbedEnough(record, HusbandryOwners.keys(animal.getUniqueId(), owners));
    }

    /** Whether one of the animal's owners has already given as many as one owner may (animal.max_per_owner). */
    private static boolean robbedEnough(BloodRecord record, Set<String> from) {
        int most = AnimalConfig.maxPerOwner();
        return most > 0 && from.stream().anyMatch(key -> record.getRobbed(key) >= most);
    }

    /**
     * A mage who takes the lead of someone else's animal hears once whether the stone wants it, before the
     * long way down. Their own and wild animals stay silent, so ordinary farming gives nothing away.
     */
    static void onLeash(Player player, Entity animal) {
        BloodRecord record = BloodRecords.get(AltarService.currentCharacter(player));
        if (record == null || record.getStage() != BloodStage.ANIMAL || !AnimalConfig.isSpecies(animal.getType())) {
            return;
        }
        Judged judged = judge(player, record, animal);
        if (!judged.stolen() || judged.verdict() == Bind.OK && hungry(player) == null || !first(player, LEASHED, animal)) {
            return;
        }
        if (judged.verdict() == Bind.COOLDOWN && AnimalConfig.freshMillis() > 0
                && HusbandryOwners.ledAwaySinceSupported()
                && cooldownLeft(record) > AnimalConfig.freshMillis()) {
            WhisperService.tell(player, "blood.animal.bind.cooldown_too_early", "wait", wait(record));
            return;
        }
        answer(player, record, judged.verdict(), "blood.animal.wanted");
    }

    static String speciesKey(Entity animal) {
        return animal.getType().name().toLowerCase(Locale.ROOT);
    }

    /** The animal this mage holds on their altar right now, if any. */
    static UUID bindingOf(UUID mage) {
        for (Map.Entry<UUID, Bound> entry : BOUND.entrySet()) {
            if (entry.getValue().mage().equals(mage)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static boolean isBound(UUID animal) {
        return BOUND.containsKey(animal);
    }

    /**
     * Nothing but the rite touches an animal on the stone. The binding mage's own ritual knife makes
     * the one cut that opens it; it bleeds from then on (see {@link #tick()}). Every other hit misses.
     */
    public static void onHit(EntityDamageByEntityEvent event) {
        Bound bound = BOUND.get(event.getEntity().getUniqueId());
        if (bound == null) {
            return;
        }
        ItemStack knife = event.getDamager() instanceof Player player ? player.getInventory().getItemInMainHand() : null;
        if (bound.cutAt() > 0 || knife == null || !event.getDamager().getUniqueId().equals(bound.mage())
                || !BloodItems.is(knife, BloodItemKind.RITUAL_KNIFE) || !bound.character().equalsIgnoreCase(BloodItems.owner(knife))) {
            event.setCancelled(true);
            return;
        }
        long now = clock.getAsLong();
        if (now < bound.cutFrom()) {
            event.setCancelled(true);
            return;
        }
        Player mage = (Player) event.getDamager();
        // A scratch: the animal flinches, but it is the bleeding that takes it.
        event.setDamage(0.01);
        BOUND.put(event.getEntity().getUniqueId(), bound.cut(now));
        BloodFx.play("animal_cut", event.getEntity().getLocation(), mage);
        WhisperService.tell(mage, "blood.animal.cut");
        if (!AnimalConfig.music().isEmpty()) {
            // Bound to the mage, so it follows them if they step about the stone.
            mage.playSound(mage, AnimalConfig.music(), AnimalConfig.musicCategory(), AnimalConfig.musicVolume(), 1f);
        }
    }

    /** The rite's music ends with the rite, however it ends. */
    private static void silence(Player mage) {
        if (mage != null && !AnimalConfig.music().isEmpty()) {
            mage.stopSound(AnimalConfig.music(), AnimalConfig.musicCategory());
        }
    }

    /** Everything the animal carried or wore: its inventory, its pack chest and its worn armour. */
    static List<ItemStack> carried(LivingEntity animal) {
        List<ItemStack> out = new ArrayList<>();
        if (animal instanceof InventoryHolder holder) {
            for (ItemStack item : holder.getInventory().getContents()) {
                if (item != null && !item.getType().isAir()) {
                    out.add(item.clone());
                }
            }
        }
        if (animal instanceof ChestedHorse chested && chested.isCarryingChest()) {
            out.add(new ItemStack(Material.CHEST));
        }
        EntityEquipment equipment = animal.getEquipment();
        if (equipment != null && !(animal instanceof InventoryHolder)) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (slot == EquipmentSlot.HAND || slot == EquipmentSlot.OFF_HAND) {
                    continue;
                }
                try {
                    ItemStack item = equipment.getItem(slot);
                    if (item != null && !item.getType().isAir()) {
                        out.add(item.clone());
                    }
                } catch (IllegalArgumentException | UnsupportedOperationException ex) {
                    // a slot this animal has no use for
                }
            }
        }
        return out;
    }

    /**
     * A bound animal died. At the rite's end the stone kills it itself (drained, the offering leaves
     * nothing behind); any other death spills it, wasted.
     */
    public static void onDeath(EntityDeathEvent event) {
        LivingEntity animal = event.getEntity();
        if (animal.getPersistentDataContainer().has(drainedKey())) {
            if (AnimalConfig.clearDrops()) {
                // The offering leaves no meat or experience, but what it carried (saddle, armour, a pack
                // chest and its load) still drops for its owner.
                List<ItemStack> carried = carried(animal);
                event.getDrops().clear();
                event.getDrops().addAll(carried);
                event.setDroppedExp(0);
            }
            return;
        }
        Bound bound = BOUND.remove(animal.getUniqueId());
        Player mage = bound != null ? Bukkit.getPlayer(bound.mage()) : wasted(animal);
        if (mage != null) {
            if (bound != null) {
                silence(mage);
            }
            mage.sendMessage(Messages.get("blood.animal.spoiled"));
        }
    }

    /** The mage who killed a loose animal of the stone's kinds in their own chamber, or null. */
    private static Player wasted(LivingEntity animal) {
        Player killer = animal.getKiller();
        return killer != null && AnimalConfig.isSpecies(animal.getType()) && inside(hungry(killer), animal)
                ? killer : null;
    }

    /** The rite is over for the animal: it dies on the stone, drained. */
    private static void drain(LivingEntity animal) {
        animal.getPersistentDataContainer().remove(boundKey());
        animal.getPersistentDataContainer().set(drainedKey(), PersistentDataType.BYTE, (byte) 1);
        animal.setHealth(0);
    }

    static NamespacedKey drainedKey() {
        return new NamespacedKey(Magic.plugin, "blood_drained");
    }

    private static void complete(Player mage, Bound bound, LivingEntity animal) {
        BloodRecord record = BloodRecords.get(bound.character());
        BloodAltar altar = BloodAltars.byId(bound.altarId());
        if (record == null || altar == null || record.getStage() != BloodStage.ANIMAL) {
            return;
        }
        record.addSpecies(speciesKey(animal));
        if (bound.judged().stolen()) {
            bound.judged().from().forEach(record::addRobbed);
        }
        record.setLastAnimalAt(clock.getAsLong());
        boolean done = record.getSpecies().size() >= AnimalConfig.speciesRequired();
        if (done) {
            record.setStage(BloodStage.CHOICE);
            WhisperService.give(mage, BloodItems.create(BloodItemKind.BLOOD_KNIFE, bound.character()));
            WhisperService.voiceSoon(mage);
        }
        BloodRecords.save(record);
        AltarService.refresh(altar);
        AltarCorruption.spread(altar, CorruptionConfig.blocksPerSacrifice());
        BloodAltars.save();
        Location center = altar.center();
        BloodFx.play("animal_sacrificed", center, mage);
        if (done) {
            BloodFx.play("blood_knife_given", center, mage);
        }
        if (bound.judged().stolen()) {
            if (HusbandryOwners.missed(animal.getUniqueId())) {
                // Its keepers were told when it was led off; a second word would set this theft apart.
                StolenClues.forget(animal);
            } else {
                StolenClues.leave(animal, bound.judged().owners(), center);
            }
        }
        if (done) {
            WhisperService.tell(mage, "blood.animal.complete");
        } else {
            WhisperService.tell(mage, "blood.animal.accepted");
            if (resting(record)) {
                WhisperService.tell(mage, "blood.animal.thirst", "wait", wait(record));
            }
        }
        Magic.plugin.getLogger().info("[Magic] Character " + bound.character() + " sacrificed a "
                + speciesKey(animal) + " (" + record.getSpecies().size() + "/" + AnimalConfig.speciesRequired() + ")");
    }

    /**
     * Every second: a bound animal twitches on the stone and breaks free when its time is up; a cut one
     * bleeds, its heart slowing, until the stone has drunk it, or until its mage steps away and spills it.
     */
    static void tick() {
        long now = clock.getAsLong();
        for (Iterator<Map.Entry<UUID, Bound>> it = BOUND.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Bound> entry = it.next();
            Bound bound = entry.getValue();
            Entity entity = Bukkit.getEntity(entry.getKey());
            if (entity == null) {
                // Unloaded: a cut one is lost; otherwise keep the binding until it runs out (the animal
                // wakes from its tag when it loads).
                if (bound.cutAt() > 0 || now >= bound.expiresAt()) {
                    it.remove();
                }
                continue;
            }
            LivingEntity animal = (LivingEntity) entity;
            if (animal.isDead()) {
                it.remove();
                continue;
            }
            if (bound.cutAt() > 0) {
                bleed(it, entry, animal, now);
                continue;
            }
            if (now >= entry.getValue().expiresAt()) {
                it.remove();
                wake(animal);
                Player mage = Bukkit.getPlayer(entry.getValue().mage());
                if (mage != null) {
                    mage.sendMessage(Messages.get("blood.animal.escaped"));
                }
                BloodFx.play("animal_escaped", animal.getLocation());
                continue;
            }
            if (!bound.warned() && AnimalConfig.bindSeconds() * 1000L > SLIPPING_MILLIS
                    && bound.expiresAt() - now <= SLIPPING_MILLIS) {
                entry.setValue(bound.warn());
                Player mage = Bukkit.getPlayer(bound.mage());
                if (mage != null) {
                    WhisperService.tell(mage, "blood.animal.slipping");
                }
            }
            BloodFx.play("animal_binding", animal.getLocation());
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            greet(player);
        }
    }

    private static void bleed(Iterator<Map.Entry<UUID, Bound>> it, Map.Entry<UUID, Bound> entry,
            LivingEntity animal, long now) {
        Bound bound = entry.getValue();
        Player mage = Bukkit.getPlayer(bound.mage());
        BloodAltar altar = BloodAltars.byId(bound.altarId());
        Location center = altar != null ? altar.center() : null;
        if (mage == null || center == null || mage.getWorld() != center.getWorld()
                || mage.getLocation().distance(center) > AnimalConfig.stayRange()
                || !bound.character().equalsIgnoreCase(AltarService.currentCharacter(mage))) {
            it.remove();
            BloodFx.play("animal_spilled", animal.getLocation());
            drain(animal);
            silence(mage);
            if (mage != null) {
                mage.sendMessage(Messages.get("blood.animal.left"));
            }
            return;
        }
        long bled = now - bound.cutAt();
        if (bled >= AnimalConfig.bleedSeconds() * 1000L) {
            it.remove();
            silence(mage);
            complete(mage, bound, animal);
            drain(animal);
            return;
        }
        int second = (int) (bled / 1000);
        BloodFx.play("animal_bleeding", animal.getLocation(), mage);
        if (AnimalConfig.heartbeats().contains(second)) {
            BloodFx.play("animal_heartbeat", animal.getLocation(), mage);
        }
        if (!bound.warned() && mage.getLocation().distance(center) > AnimalConfig.stayRange() - 1) {
            bound = bound.warn();
            entry.setValue(bound);
            WhisperService.tell(mage, "blood.animal.stay");
        }
        if (!bound.draining() && second * 2 >= AnimalConfig.bleedSeconds()) {
            entry.setValue(bound.halfway());
            WhisperService.tell(mage, "blood.animal.draining");
        }
    }

    /** Lets every bound animal go, e.g. on shutdown. */
    public static void releaseAll() {
        for (UUID id : BOUND.keySet()) {
            if (Bukkit.getEntity(id) instanceof LivingEntity animal) {
                wake(animal);
            }
        }
        BOUND.clear();
        TOLD.clear();
        WRONG_BLADE.clear();
    }

    /** Freshly loaded animals still tagged from a binding that is over get their AI back. */
    public static void wakeLoaded(Collection<? extends Entity> entities) {
        long now = clock.getAsLong();
        for (Entity entity : entities) {
            if (entity instanceof LivingEntity animal && animal.getPersistentDataContainer().has(boundKey())) {
                Bound bound = BOUND.get(animal.getUniqueId());
                if (bound == null || now >= bound.expiresAt()) {
                    BOUND.remove(animal.getUniqueId());
                    wake(animal);
                }
            }
        }
    }

    private static void wake(LivingEntity animal) {
        animal.setAI(true);
        animal.getPersistentDataContainer().remove(boundKey());
    }

    static NamespacedKey boundKey() {
        return new NamespacedKey(Magic.plugin, "blood_bound");
    }

    /** Lets this mage's animal go, e.g. when they leave; one already cut bleeds out, wasted. */
    public static void releaseFor(UUID mage) {
        TOLD.remove(mage);
        WRONG_BLADE.remove(mage);
        UUID animal = bindingOf(mage);
        if (animal == null) {
            return;
        }
        Bound bound = BOUND.remove(animal);
        if (Bukkit.getEntity(animal) instanceof LivingEntity living) {
            if (bound.cutAt() > 0) {
                drain(living);
            } else {
                wake(living);
            }
        }
    }
}
