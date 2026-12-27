package net.tfminecraft.magic.blood;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.Bukkit;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;

import net.tfminecraft.interactiblefurniture.furniture.Furniture;
import net.tfminecraft.magic.Magic;
import net.tfminecraft.magic.Messages;
import net.tfminecraft.magic.blood.RoomTemplate.Style;
import net.tfminecraft.tlibs.character.CharacterInfo;
import net.tfminecraft.tlibs.character.CharacterSession;
import net.tfminecraft.tlibs.character.CharacterStatus;
import net.tfminecraft.tlibs.character.Characters;

/** Placing, refreshing and purifying altars. */
public final class AltarService {

    private static final String REFUSED = "blood.altar.place.";
    private static final long REFUSAL_LOG_MILLIS = 30_000L;
    private static final int NICHES = 7;
    /** How often a rebuilt chamber is turned toward what it was: not every try finds a block. */
    private static final int TURN_ROUNDS = 10;

    private record Refusal(String reason, long at) {}

    private static final Map<UUID, Refusal> LAST_REFUSAL = new HashMap<>();
    static LongSupplier refusalClock = System::currentTimeMillis;
    /** The altar whose own chamber claims are being asked about: its lock has no say in that. */
    private static BloodAltar asking;

    private AltarService() {}

    /** The id of the player's current character, or null without one. */
    public static String currentCharacter(Player player) {
        CharacterSession session = Characters.currentSession(player).orElse(null);
        return session != null ? session.ref().characterId().toString() : null;
    }

    /**
     * Tries to set the altar item in the player's hand down on the target block.
     * Returns the message path that tells the player the outcome.
     */
    public static String place(Player player, ItemStack hand, Block target) {
        String outcome = attempt(player, hand, target);
        if (outcome.startsWith(REFUSED)) {
            logRefusal(player, target, "altar", outcome.substring(REFUSED.length()));
        } else {
            LAST_REFUSAL.remove(player.getUniqueId());
            AltarOutline.hide(player.getUniqueId());
        }
        return outcome;
    }

    /** Where mages get stuck, for staff: once per reason and half minute, as a held click repeats it. */
    static void logRefusal(Player player, Block target, String what, String reason) {
        long now = refusalClock.getAsLong();
        Refusal last = LAST_REFUSAL.get(player.getUniqueId());
        String key = what + " " + reason;
        if (last != null && last.reason().equals(key) && now - last.at() < REFUSAL_LOG_MILLIS) {
            return;
        }
        LAST_REFUSAL.put(player.getUniqueId(), new Refusal(key, now));
        Magic.plugin.getLogger().info("[Magic] Blood " + what + " refused (" + reason + ") for " + player.getName()
                + " at " + target.getWorld().getName() + " " + target.getX() + " " + target.getY() + " " + target.getZ());
    }

    /** Forgets a player who left. */
    static void forget(UUID player) {
        LAST_REFUSAL.remove(player);
        AltarStyles.forget(player);
        AltarOutline.hide(player);
    }

    /** Why the stone in this hand is no use to the player, or null when it waits to be laid down. */
    static String denied(Player player, ItemStack hand) {
        if (!BloodConfig.isEnabled()) {
            return "blood.altar.inert";
        }
        String character = currentCharacter(player);
        if (character == null || !character.equalsIgnoreCase(BloodItems.owner(hand))) {
            return "blood.altar.not_yours";
        }
        BloodRecord record = BloodRecords.get(character);
        if (record == null || !record.getStage().atLeast(BloodStage.ANIMAL)) {
            return "blood.altar.inert";
        }
        if (BloodAltars.ofCharacter(character) != null) {
            return "blood.altar.already";
        }
        return null;
    }

    private static String attempt(Player player, ItemStack hand, Block target) {
        String denied = denied(player, hand);
        if (denied != null) {
            return denied;
        }
        AltarPlacement.Result result = AltarPlacement.check(target);
        if (result != AltarPlacement.Result.OK) {
            return REFUSED + result.name().toLowerCase(Locale.ROOT);
        }
        // Claims, factions and other protections get their say, and loggers see the altar block placed.
        BlockPlaceEvent probe = new BlockPlaceEvent(target, target.getState(), target.getRelative(BlockFace.DOWN),
                new ItemStack(BloodConfig.altarBlock()), player, true, EquipmentSlot.HAND);
        Bukkit.getPluginManager().callEvent(probe);
        if (probe.isCancelled() || !probe.canBuild()) {
            return "blood.altar.place.region";
        }
        // The altar's chamber is built around it, with places for the pedestals in its walls.
        Style style = RoomTemplate.style(BloodItems.style(hand));
        float yaw = player.getLocation().getYaw() + 180f;
        AltarRoom.Plan room = AltarRoom.plan(target, side(yaw), style);
        if (room.verdict() != AltarRoom.Verdict.OK) {
            AltarOutline.show(player, target, room.cause(), null);
            return room.verdict() == AltarRoom.Verdict.REGION ? "blood.altar.place.region"
                    : REFUSED + "room_" + room.verdict().name().toLowerCase(Locale.ROOT);
        }
        // The chamber reaches past the altar's block: claims and installations at its corners get their say too.
        if (claimed(player, target, room.gate(), null)) {
            return "blood.altar.place.region";
        }
        room.apply();
        room.settle(target, player);
        String character = currentCharacter(player);
        BloodRecord record = BloodRecords.get(character);
        BloodAltar altar = BloodAltar.create(character, player.getUniqueId().toString(), target, yaw,
                System.currentTimeMillis());
        shaped(altar, room, style);
        altar.setLevel(BloodProgress.level(record));
        AltarDisplays.ensure(altar);
        AltarPedestals.place(altar, target);
        AltarRoom.light(altar, candles(record));
        BloodAltars.add(altar);
        record.setAltarId(altar.getId());
        BloodRecords.save(record);
        hand.setAmount(hand.getAmount() - 1);
        BloodFx.play("altar_placed", altar.center(), player);
        Magic.plugin.getLogger().info("[Magic] Blood altar " + altar.getId() + " placed by character "
                + character + " at " + altar.blockKey());
        return "blood.altar.placed";
    }

    /** The altar stands square in its new chamber, its front to the gate. */
    private static void shaped(BloodAltar altar, AltarRoom.Plan room, Style style) {
        altar.setGate(room.gate());
        altar.face(room.gate() != null ? room.gate() : side(altar.getYaw()));
        altar.setStyle(room.gate() != null ? style.key() : null);
    }

    /**
     * Whether a claim or somebody's installation holds a corner of the ground this chamber would lock.
     * own: the altar already standing there, or null.
     */
    static boolean claimed(Player player, Block target, BlockFace gate, BloodAltar own) {
        asking = own;
        try {
            for (Block corner : AltarRoom.corners(target, gate)) {
                BlockPlaceEvent edge = new BlockPlaceEvent(corner, corner.getState(), corner.getRelative(BlockFace.DOWN),
                        new ItemStack(Material.STONE), player, true, EquipmentSlot.HAND);
                Bukkit.getPluginManager().callEvent(edge);
                if (edge.isCancelled() || !edge.canBuild()) {
                    return true;
                }
            }
            return false;
        } finally {
            asking = null;
        }
    }

    static BloodAltar asking() {
        return asking;
    }

    /** The side of an altar that something at this yaw faces. */
    static BlockFace side(float yaw) {
        return AltarRoom.SIDES.get(Math.floorMod(Math.round(yaw / 90f) + 2, AltarRoom.SIDES.size()));
    }

    /** How many of the chamber's seven niche candles burn: one for each kind of animal given, all once that is done. */
    static int candles(BloodRecord record) {
        if (record == null) {
            return 0;
        }
        return record.getStage().atLeast(BloodStage.CHOICE) ? NICHES
                : Math.min(NICHES, record.getSpecies().size() * NICHES / AnimalConfig.speciesRequired());
    }

    /**
     * What building this altar's chamber anew in this style would change; null when the altar's ground is
     * not loaded or chambers are switched off (placement.room.enabled).
     */
    static AltarRoom.Plan draft(BloodAltar altar, Style style) {
        Block target = altar.block();
        if (target == null || !BloodConfig.roomEnabled() || !AltarRoom.loaded(target)) {
            return null;
        }
        List<Furniture> pedestals = AltarPedestals.standing(altar);
        return pedestals == null ? null
                : AltarRoom.plan(target, side(altar.getYaw()), style, altar, pedestals);
    }

    /**
     * Builds the altar's chamber anew as one placed today would get it, whatever it stands in now. Its
     * owner's progress, the altar, what stands on its pedestals and how far it has turned the room stay. Changes nothing
     * and returns the refusal when something is in the way, or null as {@link #draft} does.
     */
    static AltarRoom.Plan rebuild(BloodAltar altar, Style style) {
        AltarRoom.Plan room = draft(altar, style);
        if (room == null || room.verdict() != AltarRoom.Verdict.OK) {
            return room;
        }
        Block target = altar.block();
        List<Furniture> pedestals = AltarPedestals.standing(altar);
        int turned = altar.getCorrupted().size();
        AltarCorruption.restore(altar);
        room.apply();
        room.settle(target, null);
        shaped(altar, room, style);
        AltarPedestals.renew(altar, target, pedestals);
        refresh(altar);
        for (int round = 0; round < TURN_ROUNDS; round++) {
            AltarCorruption.spread(altar, turned - altar.getCorrupted().size());
        }
        BloodAltars.save();
        Magic.plugin.getLogger().info("[Magic] Blood altar " + altar.getId() + " at " + altar.blockKey()
                + ": chamber rebuilt as " + style.key() + ", gate " + room.gate());
        return room;
    }

    /** Re-reads the owner's progress into the altar's level and look. */
    public static void refresh(BloodAltar altar) {
        BloodRecord record = BloodRecords.get(altar.getOwnerCharacter());
        int level = BloodProgress.level(record);
        boolean changed = level != altar.getLevel();
        if (level > altar.getLevel()) {
            BloodFx.play("altar_awakens", altar.center());
        }
        altar.setLevel(level);
        changed |= AltarDisplays.ensure(altar);
        AltarRoom.light(altar, candles(record));
        if (changed) {
            BloodAltars.save();
        }
    }

    /** Only its candles: its chamber can reach into a chunk that loads after the altar's own. */
    static void relight(BloodAltar altar) {
        AltarRoom.light(altar, candles(BloodRecords.get(altar.getOwnerCharacter())));
    }

    /** Refreshes the character's altar, if it has one. */
    public static void refreshFor(String characterId) {
        BloodAltar altar = BloodAltars.ofCharacter(characterId);
        if (altar != null) {
            refresh(altar);
        }
    }

    /** Removes the altar from the world and from its owner's record. */
    public static void purify(BloodAltar altar, String reason) {
        BloodFx.play("altar_purified", altar.center());
        AltarCorruption.restore(altar);
        AltarDisplays.remove(altar);
        AltarPedestals.remove(altar);
        // The glow above the altar goes with it.
        Block stone = altar.block();
        if (stone != null && stone.getRelative(BlockFace.UP).getType() == Material.LIGHT) {
            stone.getRelative(BlockFace.UP).setType(Material.AIR, false);
        }
        BloodAltars.remove(altar);
        BloodRecord record = BloodRecords.get(altar.getOwnerCharacter());
        if (record != null && altar.getId().equals(record.getAltarId())) {
            record.setAltarId(null);
            BloodRecords.save(record);
        }
        Magic.plugin.getLogger().info("[Magic] Blood altar " + altar.getId() + " of character "
                + altar.getOwnerCharacter() + " at " + altar.blockKey() + " purified (" + reason + ")");
    }

    /** A dead character keeps nothing: the altar purifies itself and the path is forgotten. */
    public static void onCharacterDeath(String characterId) {
        BloodAltar altar = BloodAltars.ofCharacter(characterId);
        if (altar != null) {
            purify(altar, "owner died");
        }
        if (BloodRecords.get(characterId) != null) {
            BloodRecords.delete(characterId);
            Magic.plugin.getLogger().info("[Magic] Blood path of dead character " + characterId + " cleared");
        }
    }

    /** Catches deaths missed while Magic was not listening, e.g. during a restart. */
    public static void sweepDead() {
        if (!Characters.available()) {
            return;
        }
        for (BloodAltar altar : BloodAltars.all()) {
            if (isDead(altar.getOwnerCharacter())) {
                onCharacterDeath(altar.getOwnerCharacter());
            }
        }
        for (BloodRecord record : BloodRecords.all()) {
            if (isDead(record.getCharacterId())) {
                onCharacterDeath(record.getCharacterId());
            }
        }
    }

    static boolean isDead(String characterId) {
        if (characterId == null) {
            return false;
        }
        UUID id;
        try {
            id = UUID.fromString(characterId);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        Optional<CharacterInfo> info = Characters.info(id);
        return info.isPresent() && info.get().status() == CharacterStatus.DEAD;
    }

    /** Tells a player who touched an altar what it feels like: to its owner, as far as they have come. */
    public static void touch(Player player, BloodAltar altar) {
        String character = currentCharacter(player);
        boolean owner = character != null && character.equalsIgnoreCase(altar.getOwnerCharacter());
        BloodFx.play(owner ? "altar_touch_owner" : "altar_touch_stranger", altar.center(), player);
        BloodRecord record = owner ? BloodRecords.get(character) : null;
        String key = stageKey(record);
        if (record != null && record.getStage() == BloodStage.ASCENDED) {
            key += "_" + BloodPool.state(record);
        }
        WhisperService.tell(player, owner ? "blood.altar.touch." + key : "blood.altar.stranger_touch");
        String next = record != null ? AnimalRiteService.next(player, record) : null;
        if (next != null) {
            WhisperService.tell(player, "blood.altar.next." + next,
                    "left", String.valueOf(Math.max(0, AnimalConfig.speciesRequired() - record.getSpecies().size())),
                    "wait", AnimalRiteService.wait(record));
            if (!record.getSpecies().isEmpty()) {
                WhisperService.tell(player, "blood.altar.next.given",
                        "kinds", String.join(", ", record.getSpecies()).replace('_', ' '));
            }
        }
        if (record != null) {
            AltarStyles.hint(player, altar);
        }
    }

    /** The stage (and, once chosen, the path) a line is written for: animal, choice, hunt, final_true... */
    static String stageKey(BloodRecord record) {
        if (record == null || !record.getStage().atLeast(BloodStage.CHOICE)) {
            return "animal";
        }
        return switch (record.getStage()) {
            case CHOICE -> "choice";
            case HUNT -> "hunt";
            default -> record.getStage().name().toLowerCase(Locale.ROOT) + "_"
                    + (record.getPath() == BloodPath.DEVOTEE ? "devotee" : "true");
        };
    }

    /**
     * A player sat down (GSit's /sit or any other seat) on top of an altar: the middle of its
     * meditation circle. The stone answers its owner and chills anyone else.
     */
    public static void sat(Player player, Entity seat) {
        Block block = seat.getLocation().getBlock();
        BloodAltar altar = BloodAltars.at(block);
        if (altar == null) {
            altar = BloodAltars.at(block.getRelative(0, -1, 0));
        }
        if (altar == null) {
            return;
        }
        String character = currentCharacter(player);
        boolean owner = character != null && character.equalsIgnoreCase(altar.getOwnerCharacter());
        BloodRecord record = owner ? BloodRecords.get(character) : null;
        WhisperService.tell(player, owner ? "blood.altar.sit." + stageKey(record) : "blood.altar.sit_stranger");
        BloodFx.play(owner ? "altar_sit" : "altar_touch_stranger", seat.getLocation(), player);
        if (record != null && !BloodArtefacts.ids(record).isEmpty()) {
            WhisperService.tell(player, "blood.meditate.start."
                    + BloodMeditation.start(player, altar).name().toLowerCase(Locale.ROOT));
        }
    }
}
