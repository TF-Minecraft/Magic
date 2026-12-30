package net.tfminecraft.magic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import net.tfminecraft.magic.gear.*;
import net.tfminecraft.magic.gear.orb.*;
import net.tfminecraft.tlibs.character.CharacterSession;
import net.tfminecraft.tlibs.character.CharacterSessionEndEvent.Reason;
import net.tfminecraft.tlibs.character.Characters;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.util.*;
import org.junit.jupiter.api.*;
import org.mockito.*;

class GearOrbServiceCoverageTest extends GearCoverageSupport {
  World world;
  Location station;
  MockedStatic<GearStationStore> stores;
  MockedConstruction<GearOrbSession> sessions;

  @BeforeEach
  void setupService() {
    world = mock(World.class);
    when(world.getName()).thenReturn("world");
    station = new Location(world, 0, 0, 0);
    stores = mockStatic(GearStationStore.class, CALLS_REAL_METHODS);
    stores.when(() -> GearStationStore.key(any())).thenCallRealMethod();
    var initial = mock(GearStationStore.Occupancy.class);
    when(initial.generation()).thenReturn(UUID.randomUUID());
    stores.when(() -> GearStationStore.get(any())).thenReturn(initial);
    stores.when(() -> GearStationStore.update(any(), any(GearStationStore.Occupancy.class), any(ItemStack.class))).thenReturn(true);
    sessions =
        mockConstruction(
            GearOrbSession.class,
            (s, c) -> {
              when(s.getStation()).thenReturn(((Location) c.arguments().get(0)).clone());
              when(s.getPlayerId()).thenReturn((UUID) c.arguments().get(1));
              var capturedOccupancy = GearStationStore.get((Location)c.arguments().get(0));
              when(s.occupancy()).thenReturn(capturedOccupancy);
              when(s.matches(any())).thenAnswer(a -> java.util.Objects.equals(c.arguments().get(5), a.getArgument(0)));
              when(s.displayPoint()).thenReturn(station);
              when(s.capturedFill()).thenReturn(Map.of("fire", 10d));
              when(s.goodTarget()).thenReturn(2);
              CharacterSession identity = (CharacterSession) c.arguments().get(5);
              when(s.isCurrent())
                  .thenAnswer(
                      ignored -> identity == null ? !Characters.available() : Characters.isCurrent(identity));
            });
  }

  @AfterEach
  void cleanupService() {
    GearOrbService.stop();
    sessions.close();
    stores.close();
  }

  GearOrbSession begin(Player p) {
    assertTrue(GearOrbService.begin(p, station, Map.of(), "fire", 1));
    assertTrue(GearOrbService.isAttuning(p.getUniqueId()));
    return sessions.constructed().getLast();
  }

  @Test void capturedCleanupLeavesIncomingRunsAndOwnerlessSessionsUntouched()throws Exception{
    var p=server.addPlayer();var q=server.addPlayer();var outgoing=Characters.currentSession(p).orElseThrow();var run=begin(p);
    var owner=new net.tfminecraft.magic.gear.ownership.GearIdentity.Owner(p.getUniqueId(),outgoing.ref().characterId());
    assertFalse(GearOrbService.touches(owner));when(run.occupancy()).thenReturn(null);assertFalse(GearOrbService.touches(owner));
    var occupancy=mock(GearStationStore.Occupancy.class);when(occupancy.characterOwner()).thenReturn(owner);when(run.occupancy()).thenReturn(occupancy);assertTrue(GearOrbService.touches(owner));
    assertNull(GearOrbService.actor(null));assertNull(GearOrbService.actor(new Location(world,99,0,0)));var token=new net.tfminecraft.magic.gear.ownership.GearIdentity.Token(owner,outgoing.sessionId());when(run.actor()).thenReturn(token);assertEquals(token,GearOrbService.actor(station));
    GearOrbService.finishForSession(q.getUniqueId(),outgoing);GearOrbService.finishForSession(p.getUniqueId(),Characters.currentSession(q).orElseThrow());GearOrbService.finishStaleForPlayer(q.getUniqueId());GearOrbService.finishStaleForPlayer(p.getUniqueId());assertTrue(GearOrbService.isActive(station));
    when(run.isCurrent()).thenReturn(false);GearOrbService.finishStaleForPlayer(p.getUniqueId());assertFalse(GearOrbService.isActive(station));verify(run).end();
    run=begin(p);when(run.occupancy()).thenReturn(null);GearOrbService.finishForSession(p.getUniqueId(),outgoing);assertFalse(GearOrbService.isActive(station));
    stores.when(()->GearStationStore.get(station)).thenReturn(null);assertFalse(GearOrbService.begin(p,station,Map.of(),"fire",1));GearOrbService.abort(station);
  }

  @Test void beginRequiresTheExactNativeSessionAfterTheProviderBoundary()throws Exception{
    var p=server.addPlayer();var identity=Characters.currentSession(p).orElseThrow();var token=net.tfminecraft.magic.gear.ownership.GearCharacterBridge.token(identity);
    var store=spy(GearStationStore.property());var field=GearStationStore.class.getDeclaredField("property");field.setAccessible(true);field.set(null,store);
    var bridge=mock(net.tfminecraft.magic.gear.ownership.GearIdentity.class);when(store.identity()).thenReturn(bridge);when(bridge.current(token,p)).thenReturn(true);
    try(var natives=mockStatic(Characters.class)){
      natives.when(()->Characters.currentSession(p)).thenReturn(Optional.empty());assertFalse(GearOrbService.begin(p,station,Map.of(),"fire",1,token));
      natives.when(()->Characters.currentSession(p)).thenReturn(Optional.of(new CharacterSession(identity.ref(),identity.sessionId()+1)));assertFalse(GearOrbService.begin(p,station,Map.of(),"fire",1,token));
      natives.when(()->Characters.currentSession(p)).thenReturn(Optional.of(identity));assertFalse(GearOrbService.begin(p,station,Map.of(),"fire",1,token));
      natives.when(()->Characters.isCurrent(identity)).thenReturn(true);assertTrue(GearOrbService.begin(p,station,Map.of(),"fire",1,token));GearOrbService.abort(station);
    }
    when(bridge.current(p)).thenReturn(Optional.empty());assertFalse(GearOrbService.begin(p,station,Map.of(),"fire",1));
  }

  @Test
  void startAbortAndOwnershipFollowStationLifecycle() {
    var p = server.addPlayer();
    assertFalse(GearOrbService.isActive(null));
    assertFalse(GearOrbService.isActive(station));
    assertNull(GearOrbService.sessionOwner(null));
    assertNull(GearOrbService.sessionOwner(station));
    assertFalse(GearOrbService.begin(p, null, Map.of(), null, 1));
    assertFalse(GearOrbService.begin(p, new Location(null, 0, 0, 0), Map.of(), null, 1));
    var s = begin(p);
    assertFalse(GearOrbService.begin(p, station, Map.of(), null, 1));
    assertTrue(GearOrbService.isActive(station));
    assertEquals(p.getUniqueId(), GearOrbService.sessionOwner(station));
    GearOrbService.abort(null);
    GearOrbService.abort(station);
    verify(s).end();
    assertFalse(GearOrbService.isActive(station));
    var occupancy = mock(GearStationStore.Occupancy.class);
    stores.when(() -> GearStationStore.get(station)).thenReturn(occupancy);
    GearOrbService.abort(station);
    verify(occupancy).setOrbSessionActive(false);
    GearOrbService.start();
    GearOrbService.start();
    server.getScheduler().performOneTick();
    GearOrbService.stop();
  }

  @Test
  void timerHandlesOfflinePlayersFailedSessionsAndMissingStationContents() {
    var p = server.addPlayer();
    var s = begin(p);
    GearOrbService.start();
    verify(s).end();
    s = begin(p);
    server.getScheduler().performOneTick();
    verify(s).tick(p);
    when(s.isFinished()).thenReturn(true);
    var occupancy = mock(GearStationStore.Occupancy.class);
    stores.when(() -> GearStationStore.get(station)).thenReturn(occupancy);
    server.getScheduler().performOneTick();
    verify(occupancy, never()).setOrbSessionActive(false);
    s = begin(p);
    doThrow(new IllegalStateException("broken")).when(s).tick(p);
    server.getScheduler().performOneTick();
    verify(s).end();
    s = begin(p);
    p.disconnect();
    server.getScheduler().performOneTick();
    verify(s).end();
  }

  @Test
  void completionPersistsCaptureRiftAndSocketLockDecisions() throws Exception {
    var p = server.addPlayer();
    var weapon = item();
    var updated = item();
    var occupancy = mock(GearStationStore.Occupancy.class);
    when(occupancy.getItem()).thenReturn(weapon);
    stores.when(() -> GearStationStore.get(station)).thenReturn(occupancy);
    try (var req = mockStatic(WeaponRequirement.class);
        var rift = mockStatic(WeaponRift.class);
        var provenance = mockStatic(GearProvenance.class);
        var builder = mockStatic(GearItemBuilder.class);
        var lore = mockStatic(WeaponLore.class);
        var chat = mockStatic(WeaponAttunementChat.class)) {
      var requirement = mock(WeaponRequirement.class);
      req.when(() -> WeaponRequirement.fromItem(weapon)).thenReturn(requirement);
      builder.when(() -> GearItemBuilder.rewriteSockets(weapon, 2)).thenReturn(updated);
      lore.when(() -> WeaponLore.updateItem(weapon)).thenReturn(updated);
      for (int mode = 0; mode < 4; mode++) {
        var s = begin(p);
        when(s.capturedFraction()).thenReturn(.75);
        when(s.riftDelta()).thenReturn(5);
        req.when(() -> WeaponRequirement.highestBand(anyMap())).thenReturn(mode == 0 ? 0 : 2);
        provenance.when(() -> GearProvenance.socketsLocked(weapon)).thenReturn(mode == 2);
        rift.when(() -> WeaponRift.get(weapon)).thenReturn(mode == 0 ? 0 : 20);
        invoke(
            GearOrbService.class,
            "complete",
            new Class[] {GearOrbSession.class, boolean.class},
            s,
            mode != 3);
        verify(s).end();
        if (mode != 3) verify(s).playComplete();
      }
      verify(requirement, times(4)).mergeAmounts(Map.of("fire", 10d));
      verify(requirement, times(4)).persist(weapon);
      builder.verify(() -> GearItemBuilder.rewriteSockets(weapon, 2), times(2));
      stores.verify(() -> GearStationStore.update(station, occupancy, updated), times(4));
      chat.verify(() -> WeaponAttunementChat.sendPostChargeSummary(p, updated), times(3));
      try(var effects=mockStatic(net.tfminecraft.magic.gear.ownership.GearEffects.class)){
        stores.when(()->GearStationStore.update(station,occupancy,updated)).thenReturn(false);var failed=begin(p);
        invoke(GearOrbService.class,"complete",new Class[]{GearOrbSession.class,boolean.class},failed,false);
        effects.verify(()->net.tfminecraft.magic.gear.ownership.GearEffects.hold(occupancy.generation()));assertFalse(GearOrbService.isActive(station));
      }
    }
  }

  @Test
  void aPaidResetReplacesTheAttunementOnlyWhenTheRunCatchesSomething() throws Exception {
    var p = server.addPlayer();
    var weapon = item();
    var updated = new ItemStack(Material.BLAZE_ROD);
    var occupancy = mock(GearStationStore.Occupancy.class);
    when(occupancy.getItem()).thenReturn(weapon);
    when(occupancy.isReattune()).thenReturn(true);
    stores.when(() -> GearStationStore.get(station)).thenReturn(occupancy);
    stores.when(() -> GearStationStore.completeReattune(any(), any(), any())).thenReturn(true);
    try (var req = mockStatic(WeaponRequirement.class);
        var rift = mockStatic(WeaponRift.class);
        var provenance = mockStatic(GearProvenance.class);
        var lore = mockStatic(WeaponLore.class);
        var chat = mockStatic(WeaponAttunementChat.class)) {
      var fresh = mock(WeaponRequirement.class);
      req.when(WeaponRequirement::empty).thenReturn(fresh);
      provenance.when(() -> GearProvenance.socketsLocked(weapon)).thenReturn(true);
      lore.when(() -> WeaponLore.updateItem(weapon)).thenReturn(updated);
      rift.when(() -> WeaponRift.get(weapon)).thenReturn(40);
      for (int mode = 0; mode < 3; mode++) {
        var s = begin(p);
        when(s.riftDelta()).thenReturn(5);
        // 0: nothing caught; 1: caught a band that no shown element keeps; 2: caught.
        req.when(() -> WeaponRequirement.highestBand(anyMap())).thenReturn(mode == 0 ? 0 : 2);
        when(fresh.highestBand()).thenReturn(mode == 2 ? 2 : 0);
        invoke(GearOrbService.class, "complete", new Class[] {GearOrbSession.class, boolean.class}, s, true);
      }
      verify(fresh, times(3)).mergeAmounts(Map.of("fire", 10d));
      verify(fresh, times(1)).persist(weapon);
      req.verify(() -> WeaponRequirement.fromItem(any()), never());
      rift.verify(() -> WeaponRift.set(weapon, 5), times(1));
      stores.verify(() -> GearStationStore.update(station, occupancy, weapon), times(2));
      stores.verify(() -> GearStationStore.completeReattune(station, occupancy, updated), times(1));
      chat.verify(() -> WeaponAttunementChat.sendPostChargeSummary(p, weapon), times(2));
      chat.verify(() -> WeaponAttunementChat.sendPostChargeSummary(p, updated), times(1));
      try (var effects = mockStatic(net.tfminecraft.magic.gear.ownership.GearEffects.class)) {
        stores.when(() -> GearStationStore.completeReattune(any(), any(), any())).thenReturn(false);
        var failed = begin(p);
        invoke(GearOrbService.class, "complete", new Class[] {GearOrbSession.class, boolean.class}, failed, true);
        effects.verify(() -> net.tfminecraft.magic.gear.ownership.GearEffects.hold(occupancy.generation()));
        chat.verify(() -> WeaponAttunementChat.sendPostChargeSummary(p, updated), times(1));
      }
    }
  }

  GearOrb orb(Location location) {
    var orb = new GearOrb(location, true, 0, 1, 0, 0, 0, 0, 20);
    orb.setLocation(location);
    return orb;
  }

  @Test
  void hitscanUsesNearestVisibleOrbAndSkipsInvalidHistory() throws Exception {
    var p = mock(Player.class);
    when(p.getEyeLocation()).thenReturn(new Location(null, 0, 0, 0));
    var session = mock(GearOrbSession.class);
    assertNull(
        invoke(
            GearOrbService.class,
            "hitscan",
            new Class[] {Player.class, GearOrbSession.class},
            p,
            session));
    when(p.getEyeLocation()).thenReturn(station);
    var other = mock(World.class);
    var noHistory = new GearOrb(station, true, 0, 1, 0, 0, 0, 0, 20);
    when(session.livingOrbs())
        .thenReturn(
            List.of(
                noHistory,
                orb(new Location(null, 0, 0, 2)),
                orb(new Location(other, 0, 0, 2)),
                orb(new Location(world, 0, 0, -1)),
                orb(new Location(world, 0, 0, 99)),
                orb(new Location(world, 2, 0, 2))));
    assertNull(
        invoke(
            GearOrbService.class,
            "hitscan",
            new Class[] {Player.class, GearOrbSession.class},
            p,
            session));
    var near = orb(new Location(world, 0, 0, 2));
    when(session.livingOrbs()).thenReturn(List.of(near, orb(new Location(world, 0, 0, 3))));
    assertSame(
        near,
        invoke(
            GearOrbService.class,
            "hitscan",
            new Class[] {Player.class, GearOrbSession.class},
            p,
            session));
    when(world.rayTraceBlocks(any(), any(), anyDouble(), any(), anyBoolean()))
        .thenReturn(new RayTraceResult(new org.bukkit.util.Vector(0, 0, 1)));
    assertNull(
        invoke(
            GearOrbService.class,
            "hitscan",
            new Class[] {Player.class, GearOrbSession.class},
            p,
            session));
    when(world.rayTraceBlocks(any(), any(), anyDouble(), any(), anyBoolean()))
        .thenReturn(new RayTraceResult(new org.bukkit.util.Vector(0, 0, 3)));
    assertSame(
        near,
        invoke(
            GearOrbService.class,
            "hitscan",
            new Class[] {Player.class, GearOrbSession.class},
            p,
            session));
  }

  @Test
  void swingAndInteractionEventsDeduplicateAndRespectHitCooldown() throws Exception {
    var listener = new GearOrbService();
    var p = server.addPlayer();
    p.setSneaking(true);
    listener.onInteract(
        new PlayerInteractEvent(
            p, Action.RIGHT_CLICK_AIR, null, null, org.bukkit.block.BlockFace.UP));
    listener.onSwing(new PlayerAnimationEvent(p, PlayerAnimationType.OFF_ARM_SWING));
    listener.onSwing(new PlayerAnimationEvent(p, PlayerAnimationType.ARM_SWING));
    p.setSneaking(false);
    listener.onSwing(new PlayerAnimationEvent(p, PlayerAnimationType.ARM_SWING));
    var s = begin(p);
    listener.onSwing(new PlayerAnimationEvent(p, PlayerAnimationType.ARM_SWING));
    when(s.claimSwing(anyLong())).thenReturn(true);
    listener.onSwing(new PlayerAnimationEvent(p, PlayerAnimationType.ARM_SWING));
    when(s.canHit(anyLong())).thenReturn(true);
    when(s.livingOrbs()).thenReturn(List.of());
    listener.onInteract(
        new PlayerInteractEvent(
            p, Action.LEFT_CLICK_BLOCK, null, null, org.bukkit.block.BlockFace.UP));
    var fake = mock(Player.class);
    when(fake.getUniqueId()).thenReturn(p.getUniqueId());
    when(fake.getEyeLocation()).thenReturn(station);
    var hit = orb(new Location(world, 0, 0, 2));
    when(s.livingOrbs()).thenReturn(List.of(hit));
    listener.onInteract(
        new PlayerInteractEvent(
            fake, Action.LEFT_CLICK_AIR, null, null, org.bukkit.block.BlockFace.UP));
    verify(s).onHit(fake, hit);
    verify(s).markHit(anyLong());
    var different = server.addPlayer();
    listener.onSwing(new PlayerAnimationEvent(different, PlayerAnimationType.ARM_SWING));
  }

  @Test
  void completionHandlesDisconnectedPlayers() throws Exception {
    var player = server.addPlayer();
    var id = player.getUniqueId();
    var weapon = item();
    var occupancy = mock(GearStationStore.Occupancy.class);
    when(occupancy.getItem()).thenReturn(weapon);
    stores.when(() -> GearStationStore.get(station)).thenReturn(occupancy);
    try (var bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS);
        var req = mockStatic(WeaponRequirement.class);
        var lore = mockStatic(WeaponLore.class);
        var chat = mockStatic(WeaponAttunementChat.class)) {
      var requirement = mock(WeaponRequirement.class);
      req.when(() -> WeaponRequirement.fromItem(weapon)).thenReturn(requirement);
      lore.when(() -> WeaponLore.updateItem(weapon)).thenReturn(weapon);
      for (int mode = 0; mode < 2; mode++) {
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
        var session = begin(player);
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(mode == 0 ? null : mock(Player.class));
        invoke(
            GearOrbService.class,
            "complete",
            new Class[] {GearOrbSession.class, boolean.class},
            session,
            true);
        verify(session).playComplete();
      }
      bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
      var session = begin(player);
      bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(mock(Player.class));
      invoke(GearOrbService.class, "tick", new Class[] {});
      verify(session).end();
    }
  }

  @Test
  void cancellationDuringOneSessionSkipsRemovedSessionsInSnapshot() throws Exception {
    var p = server.addPlayer();
    for (boolean stopping : new boolean[] {false, true}) {
      Location second = new Location(world, 1, 0, 0);
      var first = begin(p);
      assertTrue(GearOrbService.begin(p, second, Map.of(), "fire", 1));
      var last = sessions.constructed().getLast();
      var f = GearOrbService.class.getDeclaredField("SESSIONS");
      f.setAccessible(true);
      var map = (Map<String, GearOrbSession>) f.get(null);
      var iterator = new ArrayList<>(map.values());
      var one = iterator.getFirst();
      var two = iterator.getLast();
      if (stopping) {
        stores
            .when(() -> GearStationStore.get(one.getStation()))
            .thenAnswer(
                i -> {
                  GearOrbService.abort(two.getStation());
                  return null;
                });
        GearOrbService.stop();
        stores.when(() -> GearStationStore.get(one.getStation())).thenReturn(null);
      } else {
        doAnswer(
                i -> {
                  GearOrbService.abort(two.getStation());
                  return null;
                })
            .when(one)
            .tick(p);
        invoke(GearOrbService.class, "tick", new Class[] {});
        verify(two, never()).tick(any());
        GearOrbService.abort(one.getStation());
      }
      verify(two).end();
    }
  }

  @Test
  void aPresentProviderRequiresAReadySessionBeforeStartingAnOrbRun() {
    var characters = new CharacterTestSupport();
    var player = server.addPlayer();
    assertFalse(GearOrbService.begin(player, station, Map.of(), "fire", 1));
    assertTrue(sessions.constructed().isEmpty());
    characters.start(player, "Alice");
    var run = begin(player);
    assertTrue(run.isCurrent());
    characters.end(player, Reason.DEATH);
    GearOrbService.finishForPlayer(player.getUniqueId());
    assertFalse(GearOrbService.begin(player, station, Map.of(), "fire", 1));
    verify(run).end();
    characters.unregister();
    assertTrue(GearOrbService.begin(player, station, Map.of(), "fire", 1));
  }

  @Test
  void returningToTheSameCharacterRejectsOldOrbHitsAndCleansUpOnTheNextTick() throws Exception {
    var characters = new CharacterTestSupport();
    var player = server.addPlayer();
    var original = characters.start(player, "Alice");
    var old = begin(player);
    when(old.claimSwing(anyLong())).thenReturn(true);
    when(old.canHit(anyLong())).thenReturn(true);
    when(old.livingOrbs()).thenReturn(List.of(orb(player.getEyeLocation().add(0, 0, 2))));
    characters.start(player, "Bob");
    var returned = characters.start(player, "Alice");
    assertEquals(original.ref(), returned.ref());
    assertNotEquals(original, returned);

    new GearOrbService().onSwing(new PlayerAnimationEvent(player));
    verify(old, never()).onHit(any(), any());
    verify(old, never()).markHit(anyLong());
    invoke(GearOrbService.class, "tick", new Class[] {});
    verify(old).end();
    verify(old, never()).tick(any());
    verify(Magic.plugin, never()).syncSpellModifiers(any(), any());
    assertFalse(GearOrbService.isActive(station));
  }

  @Test
  void finishingAnOutgoingActorPreservesEarnedFillAndLeavesOtherActorsRunning() throws Exception {
    var characters = new CharacterTestSupport();
    var player = server.addPlayer();
    var other = server.addPlayer();
    characters.start(player, "Alice");
    characters.start(other, "Other");
    Location second = new Location(world, 1, 0, 0);
    Location third = new Location(world, 2, 0, 0);
    var firstRun = begin(player);
    assertTrue(GearOrbService.begin(player, second, Map.of(), "fire", 1));
    var secondRun = sessions.constructed().getLast();
    assertTrue(GearOrbService.begin(other, third, Map.of(), "fire", 1));
    var otherRun = sessions.constructed().getLast();
    when(firstRun.capturedFill()).thenReturn(Map.of("fire", 3d));
    when(secondRun.capturedFill()).thenReturn(Map.of("fire", 7d));
    ItemStack firstWeapon = item();
    ItemStack secondWeapon = new ItemStack(Material.BLAZE_ROD);
    var firstOccupancy = mock(GearStationStore.Occupancy.class);
    var secondOccupancy = mock(GearStationStore.Occupancy.class);
    when(firstOccupancy.getItem()).thenReturn(firstWeapon);
    when(secondOccupancy.getItem()).thenReturn(secondWeapon);
    when(firstRun.occupancy()).thenReturn(firstOccupancy);
    when(secondRun.occupancy()).thenReturn(secondOccupancy);
    stores.when(() -> GearStationStore.get(station)).thenReturn(firstOccupancy);
    stores.when(() -> GearStationStore.get(second)).thenReturn(secondOccupancy);

    try (var requirements = mockStatic(WeaponRequirement.class);
        var lore = mockStatic(WeaponLore.class);
        var chat = mockStatic(WeaponAttunementChat.class)) {
      var firstRequirement = mock(WeaponRequirement.class);
      var secondRequirement = mock(WeaponRequirement.class);
      requirements.when(() -> WeaponRequirement.fromItem(firstWeapon)).thenReturn(firstRequirement);
      requirements.when(() -> WeaponRequirement.fromItem(secondWeapon)).thenReturn(secondRequirement);
      lore.when(() -> WeaponLore.updateItem(firstWeapon)).thenReturn(firstWeapon);
      lore.when(() -> WeaponLore.updateItem(secondWeapon)).thenReturn(secondWeapon);
      characters.end(player, Reason.DEATH);
      GearOrbService.finishForPlayer(player.getUniqueId());
      GearOrbService.finishForPlayer(player.getUniqueId());

      verify(firstRun).end();
      verify(secondRun).end();
      verify(firstRequirement).mergeAmounts(Map.of("fire", 3d));
      verify(secondRequirement).mergeAmounts(Map.of("fire", 7d));
      verify(firstRequirement).persist(firstWeapon);
      verify(secondRequirement).persist(secondWeapon);
      verify(firstOccupancy).setOrbSessionActive(false);
      verify(secondOccupancy).setOrbSessionActive(false);
      stores.verify(() -> GearStationStore.update(station, firstOccupancy, firstWeapon));
      stores.verify(() -> GearStationStore.update(second, secondOccupancy, secondWeapon));
      assertFalse(GearOrbService.isActive(station));
      assertFalse(GearOrbService.isActive(second));
      assertTrue(GearOrbService.isActive(third));
      verify(otherRun, never()).end();
      verify(Magic.plugin, never()).syncSpellModifiers(any(), any());
      chat.verifyNoInteractions();

      invoke(GearOrbService.class, "tick", new Class[] {});
      verify(otherRun).tick(other);
      verify(firstRun, never()).tick(any());
      verify(secondRun, never()).tick(any());
    }
  }

  @Test
  void obsoleteCompletionCannotRemoveOrPersistOverANewerRunAtTheSameStation() throws Exception {
    var characters = new CharacterTestSupport();
    var player = server.addPlayer();
    characters.start(player, "Alice");
    var old = begin(player);
    characters.end(player, Reason.SWITCH);
    GearOrbService.finishForPlayer(player.getUniqueId());
    characters.start(player, "Bob");
    var replacement = begin(player);
    var occupancy = mock(GearStationStore.Occupancy.class);
    stores.when(() -> GearStationStore.get(station)).thenReturn(occupancy);

    invoke(GearOrbService.class, "complete", new Class[] {GearOrbSession.class, boolean.class}, old, true);
    assertTrue(GearOrbService.isActive(station));
    verify(old).end();
    verify(old, never()).playComplete();
    verify(replacement, never()).end();
    verifyNoInteractions(occupancy);
    invoke(GearOrbService.class, "tick", new Class[] {});
    verify(replacement).tick(player);
  }
}
