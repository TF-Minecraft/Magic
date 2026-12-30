package net.tfminecraft.magic.gear.orb;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

import net.tfminecraft.tlibs.character.CharacterSession;
import net.tfminecraft.tlibs.character.Characters;
import net.tfminecraft.magic.integration.SessionGuard;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import net.tfminecraft.magic.Magic;
import net.tfminecraft.magic.Texts;
import net.tfminecraft.magic.charge.TierBands;
import net.tfminecraft.magic.gear.GearItemBuilder;
import net.tfminecraft.magic.gear.GearProvenance;
import net.tfminecraft.magic.gear.GearStationStore;
import net.tfminecraft.magic.gear.WeaponAttunementChat;
import net.tfminecraft.magic.gear.WeaponLore;
import net.tfminecraft.magic.gear.WeaponRequirement;
import net.tfminecraft.magic.gear.WeaponRift;
import net.tfminecraft.magic.util.OrbTrail;

/**
 * Drives the orb runs. One session per station, so two players cannot attune the same
 * weapon at once.
 *
 * <p>Runs on its own one tick timer rather than {@code MagicTickService}, which fires
 * once a second and is far too coarse for orbit motion.
 */
public final class GearOrbService implements Listener {

    private static final Map<String, GearOrbSession> SESSIONS = new ConcurrentHashMap<>();
    private static BukkitTask task;
    private static long tickCount;

    public static void start() {
        stop();
        task = Bukkit.getScheduler().runTaskTimer(Magic.plugin, GearOrbService::tick, 1L, 1L);
    }

    /** Finishes every open run with whatever was captured. The charge is already spent. */
    public static void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (String key : new ArrayList<>(SESSIONS.keySet())) {
            GearOrbSession session = SESSIONS.get(key);
            if (session != null) {
                complete(session, false);
            }
        }
        SESSIONS.clear();
    }

    public static void finishForPlayer(UUID playerId) {
        for (GearOrbSession session : new ArrayList<>(SESSIONS.values())) {
            if (playerId.equals(session.getPlayerId())) {
                complete(session, false);
            }
        }
    }

    public static void finishForSession(UUID playerId, CharacterSession outgoing) {
        for (GearOrbSession session : new ArrayList<>(SESSIONS.values()))
            if (playerId.equals(session.getPlayerId()) && session.matches(outgoing)) complete(session, false);
    }
    public static void finishStaleForPlayer(UUID playerId) {
        for (GearOrbSession session : new ArrayList<>(SESSIONS.values()))
            if (playerId.equals(session.getPlayerId()) && !session.isCurrent()) complete(session, false);
    }
    public static boolean touches(net.tfminecraft.magic.gear.ownership.GearIdentity.Owner owner) {
        for (GearOrbSession session : SESSIONS.values())
            if (session.occupancy() != null && owner.equals(session.occupancy().characterOwner())) return true;
        return false;
    }

    public static boolean isActive(Location station) {
        return station != null && SESSIONS.containsKey(GearStationStore.key(station));
    }

    public static UUID sessionOwner(Location station) {
        if (station == null) {
            return null;
        }
        GearOrbSession session = SESSIONS.get(GearStationStore.key(station));
        return session == null ? null : session.getPlayerId();
    }
    public static net.tfminecraft.magic.gear.ownership.GearIdentity.Token actor(Location station) {
        if (station == null) return null;
        GearOrbSession session = SESSIONS.get(GearStationStore.key(station));
        return session == null ? null : session.actor();
    }

    /**
     * Stops the run without writing captured aura or rift. The charge stays spent.
     */
    public static void abort(Location station) {
        if (station == null) {
            return;
        }
        GearOrbSession session = SESSIONS.remove(GearStationStore.key(station));
        if (session != null) {
            session.end();
        }
        GearStationStore.Occupancy occupancy = GearStationStore.get(station);
        if (occupancy != null) {
            occupancy.setOrbSessionActive(false);
        }
    }

    /**
     * Begins a run. The caller has already consumed the charge and flagged the station,
     * so this never fails silently: a station that is already running is rejected first.
     */
    public static boolean begin(
            Player player,
            Location station,
            Map<String, Double> snapshot,
            String primaryElement,
            int chargeTier) {
        var token = GearStationStore.property().identity().current(player);
        return token.isPresent() && begin(player, station, snapshot, primaryElement, chargeTier, token.orElseThrow());
    }
    public static boolean begin(Player player, Location station, Map<String, Double> snapshot, String primaryElement,
            int chargeTier, net.tfminecraft.magic.gear.ownership.GearIdentity.Token token) {
        CharacterSession identity = Characters.currentSession(player).orElse(null);
        if (!GearStationStore.property().identity().current(token, player) || identity == null
                || !net.tfminecraft.magic.gear.ownership.GearCharacterBridge.token(identity).equals(token) || !SessionGuard.isCurrent(identity)) {
            return false;
        }
        World world = station == null ? null : station.getWorld();
        if (world == null) {
            return false;
        }
        String key = GearStationStore.key(station);
        if (SESSIONS.containsKey(key) || GearStationStore.get(station) == null) {
            return false;
        }
        GearOrbSession session = new GearOrbSession(
                station, player.getUniqueId(), snapshot, primaryElement, OrbCache.tier(chargeTier), identity);
        SESSIONS.put(key, session);
        Texts.info(player, "gear.orbs.start", "target", String.valueOf(session.goodTarget()));
        world.playSound(session.displayPoint(), Sound.BLOCK_BEACON_ACTIVATE, 1.0f, 1.4f);
        return true;
    }

    private static void tick() {
        tickCount++;
        for (String key : new ArrayList<>(SESSIONS.keySet())) {
            GearOrbSession session = SESSIONS.get(key);
            if (session == null) {
                continue;
            }
            Player player = Bukkit.getPlayer(session.getPlayerId());
            if (player == null || !player.isOnline() || !session.isCurrent()) {
                complete(session, false);
                continue;
            }
            try {
                session.tick(player);
            } catch (Exception ex) {
                Magic.plugin.getLogger().warning("[Magic] Orb session failed: " + ex.getMessage());
                complete(session, false);
                continue;
            }
            if (session.isFinished()) {
                complete(session, true);
            }
        }
    }

    private static void complete(GearOrbSession session, boolean announce) {
        if (!SESSIONS.remove(GearStationStore.key(session.getStation()), session)) {
            return;
        }
        session.end();
        Player player = Bukkit.getPlayer(session.getPlayerId());
        GearStationStore.Occupancy occupancy = session.occupancy();
        if (occupancy == null || GearStationStore.get(session.getStation()) != occupancy) {
            return;
        }
        occupancy.setOrbSessionActive(false);
        ItemStack weapon = occupancy.getItem();
        if (weapon == null) {
            return;
        }
        Map<String, Double> captured = session.capturedFill();
        int capturedBand = WeaponRequirement.highestBand(captured);
        // A paid reset replaces the old attunement only once a run catches something.
        // Until then the weapon is left exactly as it was, so it never ends up inert.
        boolean reattune = occupancy.isReattune();
        WeaponRequirement requirement = reattune ? WeaponRequirement.empty() : WeaponRequirement.fromItem(weapon);
        requirement.mergeAmounts(captured);
        boolean replaced = reattune && requirement.highestBand() > 0;
        // A reset reports the band it keeps; elements a weapon cannot hold do not count.
        int shownBand = reattune ? requirement.highestBand() : capturedBand;
        if (!reattune || replaced) {
            requirement.persist(weapon);

            int oldRift = replaced ? 0 : WeaponRift.get(weapon);
            // Only a follow-up charge scrubs Rift; the first one has nothing to clean up.
            int scrub = oldRift > 0 ? OrbCache.riftPerRecharge : 0;
            int newRift = Math.max(0, Math.min(OrbCache.riftCap, oldRift + session.riftDelta() - scrub));
            WeaponRift.set(weapon, newRift);

            // A reset never rewrites sockets: that would drop the runes already in them.
            if (!replaced && capturedBand > 0 && !GearProvenance.socketsLocked(weapon)) {
                weapon = GearItemBuilder.rewriteSockets(weapon, capturedBand);
            } else {
                weapon = WeaponLore.updateItem(weapon);
            }
        }
        boolean written = replaced
                ? GearStationStore.completeReattune(session.getStation(), occupancy, weapon)
                : GearStationStore.update(session.getStation(), occupancy, weapon);
        if (!written) {
            net.tfminecraft.magic.gear.ownership.GearEffects.hold(occupancy.generation()); return;
        }
        if (player != null && player.isOnline() && session.isCurrent()) {
            Magic.plugin.syncSpellModifiers(
                    player, Magic.plugin.getResonanceGuiManager().getSessionManager().get(player));
        }

        if (!announce) {
            return;
        }
        session.playComplete();
        if (player == null) {
            return;
        }
        if (shownBand <= 0) {
            Texts.info(player, "gear.orbs.failed");
        } else {
            Texts.info(player, "gear.orbs.complete",
                    "percent", String.valueOf((int) Math.round(session.capturedFraction() * 100)),
                    "band", TierBands.numeral(shownBand));
        }
        if (replaced) {
            Texts.info(player, "gear.reattune.done");
        } else if (reattune) {
            Texts.info(player, "gear.reattune.kept");
        }
        WeaponAttunementChat.sendPostChargeSummary(player, weapon);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.LEFT_CLICK_AIR && event.getAction() != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        tryHit(event.getPlayer());
    }

    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) {
            return;
        }
        tryHit(event.getPlayer());
    }

    private static void tryHit(Player player) {
        if (player.isSneaking()) {
            return;
        }
        GearOrbSession session = sessionOf(player.getUniqueId());
        if (session == null || !session.isCurrent() || !session.claimSwing(tickCount) || !session.canHit(tickCount)) {
            return;
        }
        GearOrb orb = hitscan(player, session);
        if (orb == null) {
            return;
        }
        session.markHit(tickCount);
        session.onHit(player, orb);
    }

    /** Whether this player is catching orbs now, so the progress line keeps being redrawn above their hotbar. */
    public static boolean isAttuning(UUID playerId) {
        return sessionOf(playerId) != null;
    }

    private static GearOrbSession sessionOf(UUID playerId) {
        for (GearOrbSession session : SESSIONS.values()) {
            if (playerId.equals(session.getPlayerId())) {
                return session;
            }
        }
        return null;
    }

    private static GearOrb hitscan(Player player, GearOrbSession session) {
        Location eye = player.getEyeLocation();
        World world = eye.getWorld();
        if (world == null) {
            return null;
        }
        Vector dir = eye.getDirection().normalize();
        Vector origin = eye.toVector();
        double range = OrbCache.clickRange;
        double radiusSq = OrbCache.hitRadius * OrbCache.hitRadius;

        // Judge the click against where the orb was when this player saw it.
        int[] rewind = OrbTrail.rewindTicks(player, OrbCache.maxRewindTicks);

        GearOrb best = null;
        double bestT = range + 1;
        for (GearOrb orb : session.livingOrbs()) {
            for (int ticksAgo : rewind) {
                Location loc = orb.getLocation(ticksAgo);
                if (loc == null || loc.getWorld() == null || !loc.getWorld().equals(world)) {
                    continue;
                }
                Vector oc = loc.toVector().subtract(origin);
                double t = oc.dot(dir);
                if (t < 0 || t > range) {
                    continue;
                }
                if (oc.lengthSquared() - t * t > radiusSq) {
                    continue;
                }
                if (t < bestT) {
                    bestT = t;
                    best = orb;
                }
            }
        }
        if (best == null) {
            return null;
        }
        RayTraceResult blockHit = world.rayTraceBlocks(eye, dir, range, FluidCollisionMode.NEVER, true);
        if (blockHit != null && eye.distance(blockHit.getHitPosition().toLocation(world)) < bestT) {
            return null;
        }
        return best;
    }
}
