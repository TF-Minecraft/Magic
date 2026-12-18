package net.tfminecraft.magic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import net.tfminecraft.interactiblefurniture.furniture.Furniture;
import net.tfminecraft.magic.meditation.*;
import net.tfminecraft.magic.profile.MagicProfileService;
import net.tfminecraft.magic.registry.ElementRegistry;
import net.tfminecraft.magic.session.ResonanceSession;
import net.tfminecraft.magic.session.ResonanceSessionManager;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.focus.FocusService;
import net.tfminecraft.tlibs.character.CharacterSession;
import net.tfminecraft.tlibs.character.CharacterSessionEndEvent.Reason;
import net.tfminecraft.tlibs.character.Characters;
import org.bukkit.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.*;
import org.bukkit.util.RayTraceResult;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(Said.class)
class MeditationServiceTest {
  ServerMock server;
  PlayerMock player;
  WorldMock world;
  MeditationService service;
  MeditationCircle circle;
  MagicProfileService profiles;
  ResonanceSessionManager sessions;
  MockedStatic<MeditationCircle> detection;
  MockedStatic<Messages> messages;
  MockedStatic<ElementRegistry> elements;
  MockedConstruction<MeditationSession> created;

  @BeforeEach
  void setup() {
    server = MockBukkit.mock();
    world = spy(server.addSimpleWorld("meditate"));
    player = server.addPlayer();
    player.teleport(new Location(world, 0, 64, 0));
    Magic.plugin = mock(Magic.class);
    when(Magic.plugin.getServer()).thenReturn(server);
    when(Magic.plugin.isEnabled()).thenReturn(true);
    profiles = mock(MagicProfileService.class);
    sessions = new ResonanceSessionManager();
    service = new MeditationService(sessions, profiles);
    circle = mock(MeditationCircle.class);
    when(circle.getCenter()).thenReturn(player.getLocation());
    when(circle.getTotalPower()).thenReturn(10d);
    when(circle.stillIntact()).thenReturn(true);
    var yield = new MeditationSitYield(Map.of("a", 10d), null);
    when(circle.snapshotYield(anyLong(), any())).thenReturn(yield);
    when(circle.stampAndSnapshot(any(), anyLong())).thenReturn(yield);
    when(circle.canGainResonance(any(), any(), any())).thenReturn(true);
    detection = mockStatic(MeditationCircle.class);
    detection.when(() -> MeditationCircle.detect(any())).thenReturn(circle);
    messages = mockStatic(Messages.class, i -> i.getArgument(0));
    elements = mockStatic(ElementRegistry.class, CALLS_REAL_METHODS);
    elements.when(() -> ElementRegistry.getById("fire")).thenReturn(DomainTest.element("fire"));
    created =
        mockConstruction(
            MeditationSession.class,
            (m, c) -> {
              when(m.getCircle()).thenReturn(circle);
              when(m.getResonance()).thenReturn((ResonanceSession) c.arguments().get(3));
              CharacterSession identity = (CharacterSession) c.arguments().get(4);
              when(m.isCurrent())
                  .thenAnswer(
                      ignored -> identity == null ? !Characters.available() : Characters.isCurrent(identity));
            });
  }

  @AfterEach
  void cleanup() {
    service.stop();
    sessions.close();
    created.close();
    elements.close();
    messages.close();
    detection.close();
    Magic.plugin = null;
    MockBukkit.unmock();
  }

  void sit() {
    var chair = new org.mockbukkit.mockbukkit.entity.ArmorStandMock(server, UUID.randomUUID());
    chair.teleport(player.getLocation());
    assertTrue(chair.addPassenger(player));
  }

  void tick() {
    server.getScheduler().performOneTick();
  }

  MeditationSession start() {
    sit();
    service.start();
    tick();
    assertEquals(1, created.constructed().size());
    return created.constructed().getFirst();
  }

  @Test
  void sittingStartsTicksLocksAndLeavingPersistsAfterWindDown() {
    assertFalse(MeditationService.locksFurniture(null));
    var session = start();
    var post = mock(Furniture.class);
    when(post.getEntityId()).thenReturn(UUID.randomUUID());
    when(circle.getPedestals()).thenReturn(List.of(post));
    assertTrue(MeditationService.locksFurniture(post));
    assertFalse(MeditationService.locksFurniture(mock(Furniture.class)));
    var other = mock(Furniture.class);
    when(other.getEntityId()).thenReturn(UUID.randomUUID());
    assertFalse(MeditationService.locksFurniture(other));
    tick();
    verify(session).tick(player, sessions.get(player));
    verify(session, never()).playComplete(player);
    when(session.isStalledFinished()).thenReturn(true);
    tick();
    verify(session).playComplete(player);
    verify(session).beginWindDown();
    assertEquals("meditation.complete", Said.next(player));
    when(session.isStalledFinished()).thenReturn(false);
    player.leaveVehicle();
    tick();
    verify(session, times(2)).beginWindDown();
    verify(session).end();
    verify(profiles).savePlayer(player);
    assertEquals("meditation.stop", Said.next(player));
    assertFalse(MeditationService.locksFurniture(post));
  }

  @Test
  void aBloodAltarSeatIsLeftToBloodMeditation() {
    var altar = net.tfminecraft.magic.blood.BloodAltar.create("mage", "o", player.getLocation().getBlock(), 0f, 1L);
    net.tfminecraft.magic.blood.BloodAltars.add(altar);
    try {
      sit();
      service.start();
      tick();
      assertTrue(created.constructed().isEmpty());
      detection.verify(() -> MeditationCircle.detect(any()), never());
    } finally {
      net.tfminecraft.magic.blood.BloodAltars.remove(altar);
    }
  }

  @Test
  void noticesAreDeduplicatedUntilPlayerLeavesAndInvalidCircleCannotStart() {
    service.start();
    tick();
    assertTrue(created.constructed().isEmpty());
    sit();
    detection.when(() -> MeditationCircle.detect(any())).thenReturn(null);
    tick();
    assertTrue(created.constructed().isEmpty());
    detection.when(() -> MeditationCircle.detect(any())).thenReturn(circle);
    when(circle.getCenter()).thenReturn(new Location(world, 1, 64, 0));
    tick();
    assertTrue(created.constructed().isEmpty());
    when(circle.getCenter()).thenReturn(new Location(world, 0, 65, 0));
    tick();
    when(circle.getCenter()).thenReturn(new Location(world, 0, 64, 1));
    tick();
    when(circle.getCenter()).thenReturn(player.getLocation());
    when(circle.getTotalPower()).thenReturn(0d);
    tick();
    tick();
    assertEquals("meditation.no_artifacts", Said.next(player));
    assertNull(Said.next(player));
    player.leaveVehicle();
    tick();
    sit();
    tick();
    assertEquals("meditation.no_artifacts", Said.next(player));
    player.leaveVehicle();
    tick();
    sit();
    when(circle.getTotalPower()).thenReturn(10d);
    when(circle.snapshotYield(anyLong(), any())).thenReturn(MeditationSitYield.empty());
    tick();
    assertEquals("meditation.nothing", Said.next(player));
    player.leaveVehicle();
    tick();
    sit();
    when(circle.snapshotYield(anyLong(), any()))
        .thenReturn(new MeditationSitYield(Map.of("a", 1d), null));
    when(circle.canGainResonance(any(), any(), any())).thenReturn(false);
    tick();
    assertEquals("meditation.nothing", Said.next(player));
    player.disconnect();
    tick();
  }

  @Test
  void disconnectedAndWindingSessionsFinishOnlyAfterLastOrb() {
    var session = start();
    when(session.isWindingDown()).thenReturn(true);
    when(session.hasActiveOrbs()).thenReturn(true);
    tick();
    verify(session, never()).end();
    when(session.hasActiveOrbs()).thenReturn(false);
    player.disconnect();
    tick();
    verify(session).end();
    verify(profiles, never()).savePlayer(any());
  }

  @Test
  void brokenCircleBeginsWindDownAndStopEndsActiveSessions() {
    var session = start();
    when(circle.stillIntact()).thenReturn(false);
    when(session.hasActiveOrbs()).thenReturn(true);
    tick();
    verify(session).beginWindDown();
    service.stop();
    verify(session).end();
    service.start();
    service.stop();
  }

  @Test
  void swingsRespectGatesFocusAndCompletion() {
    var session = start();
    var orb = mock(MeditationOrb.class);
    when(orb.getLocation(anyInt())).thenAnswer(i -> player.getEyeLocation().add(0, 0, 2));
    when(session.livingOrbs()).thenReturn(List.of(orb));
    when(session.claimSwing(anyLong())).thenReturn(true);
    when(session.canHit(anyLong())).thenReturn(true);
    doReturn(null).when(world).rayTraceBlocks(any(), any(), anyDouble(), any(), anyBoolean());
    try (var rp = mockStatic(RPCharacters.class)) {
      when(session.claimTiredNotice()).thenReturn(true);
      service.onSwing(new PlayerAnimationEvent(player));
      assertEquals("meditation.tired", Said.next(player));
      when(session.claimTiredNotice()).thenReturn(false);
      service.onSwing(new PlayerAnimationEvent(player));
      assertNull(Said.next(player));
      var focus = mock(FocusService.class);
      rp.when(RPCharacters::getFocusService).thenReturn(focus);
      service.onSwing(new PlayerAnimationEvent(player));
      verify(focus).trySpend(player, MeditationCache.mentalCostPerHit);
      when(focus.trySpend(any(), anyInt())).thenReturn(true);
      service.onInteract(new PlayerInteractEvent(player, Action.LEFT_CLICK_AIR, null, null, null));
      verify(session).markHit(anyLong());
      when(session.onOrbHit(any(), any(), any(), any())).thenReturn(true);
      service.onInteract(
          new PlayerInteractEvent(player, Action.LEFT_CLICK_BLOCK, null, null, null));
      verify(session).playComplete(player);
      verify(session).beginWindDown();
      assertEquals("meditation.complete", Said.next(player));
      service.onInteract(new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR, null, null, null));
      service.onSwing(new PlayerAnimationEvent(player, PlayerAnimationType.OFF_ARM_SWING));
      when(session.isWindingDown()).thenReturn(true);
      service.onSwing(new PlayerAnimationEvent(player));
      when(session.isWindingDown()).thenReturn(false);
      when(session.claimSwing(anyLong())).thenReturn(false);
      service.onSwing(new PlayerAnimationEvent(player));
      when(session.claimSwing(anyLong())).thenReturn(true);
      when(session.canHit(anyLong())).thenReturn(false);
      service.onSwing(new PlayerAnimationEvent(player));
    }
  }

  @Test
  void hitscanRejectsMissingFarBehindOffAxisAndOccludedOrbs() {
    var session = start();
    when(session.claimSwing(anyLong())).thenReturn(true);
    when(session.canHit(anyLong())).thenReturn(true);
    var orb = mock(MeditationOrb.class);
    when(session.livingOrbs()).thenReturn(List.of(orb));
    doReturn(null).when(world).rayTraceBlocks(any(), any(), anyDouble(), any(), anyBoolean());
    for (Location location :
        Arrays.asList(
            null,
            new Location(null, 0, 0, 0),
            new Location(server.addSimpleWorld("other"), 0, 64, 2),
            player.getEyeLocation().add(0, 0, -2),
            player.getEyeLocation().add(0, 0, 100),
            player.getEyeLocation().add(10, 0, 2))) {
      when(orb.getLocation(anyInt())).thenReturn(location);
      service.onSwing(new PlayerAnimationEvent(player));
    }
    when(orb.getLocation(anyInt())).thenAnswer(i -> player.getEyeLocation().add(0, 0, 2));
    doReturn(new RayTraceResult(player.getEyeLocation().add(0, 0, 1).toVector()))
        .when(world)
        .rayTraceBlocks(any(), any(), anyDouble(), any(), anyBoolean());
    service.onSwing(new PlayerAnimationEvent(player));
    verify(session, never()).markHit(anyLong());
  }

  Object call(String name, Class<?>[] types, Object... args) throws Exception {
    var method = MeditationService.class.getDeclaredMethod(name, types);
    method.setAccessible(true);
    return method.invoke(service, args);
  }

  @Test
  void lifecycleHandlesDisconnectedSessionsAbsentProfilesAndMutablePedestalLists()
      throws Exception {
    call("tryStart", new Class[] {org.bukkit.entity.Player.class}, player);
    assertTrue(created.constructed().isEmpty());
    var session = start();
    assertFalse(MeditationService.locksFurniture(null));
    var post = mock(Furniture.class);
    when(post.getEntityId()).thenReturn(UUID.randomUUID());
    when(circle.getPedestals()).thenReturn(Arrays.asList(null, post));
    assertTrue(MeditationService.locksFurniture(post));
    player.disconnect();
    tick();
    verify(session).beginWindDown();
    verify(session).end();
    player = server.addPlayer();
    player.teleport(new Location(world, 0, 64, 0));
    when(circle.getCenter()).thenReturn(player.getLocation());
    service.stop();
    service = new MeditationService(sessions, null);
    sit();
    service.start();
    tick();
    var next = created.constructed().getLast();
    player.leaveVehicle();
    tick();
    verify(next).end();
    call(
        "finishSession",
        new Class[] {UUID.class, org.bukkit.entity.Player.class},
        player.getUniqueId(),
        player);
  }

  @Test
  void movingAwayWhileSeatedInvalidatesTheSession() {
    var session = start();
    when(circle.getCenter()).thenReturn(player.getLocation().add(2, 0, 0));
    tick();
    verify(session).beginWindDown();
  }

  @Test
  void sessionSnapshotToleratesServiceStoppingFromAnOrbCallback() {
    var first = start();
    var other = server.addPlayer();
    other.teleport(player.getLocation());
    var chair = new org.mockbukkit.mockbukkit.entity.ArmorStandMock(server, UUID.randomUUID());
    chair.teleport(other.getLocation());
    assertTrue(chair.addPassenger(other));
    tick();
    assertEquals(2, created.constructed().size());
    var second = created.constructed().getLast();
    org.mockito.stubbing.Answer<Void> stop =
        a -> {
          player.leaveVehicle();
          other.leaveVehicle();
          service.stop();
          return null;
        };
    doAnswer(stop).when(first).tick(any(), any());
    doAnswer(stop).when(second).tick(any(), any());
    tick();
    verify(first).end();
    verify(second).end();
  }

  @Test
  void swingsWithoutSessionAndBlocksBehindTheOrbAreHandled() {
    service.onSwing(new PlayerAnimationEvent(player));
    var session = start();
    when(session.claimSwing(anyLong())).thenReturn(true);
    when(session.canHit(anyLong())).thenReturn(true);
    var orb = mock(MeditationOrb.class);
    when(orb.getLocation(anyInt())).thenAnswer(a -> player.getEyeLocation().add(0, 0, 2));
    when(session.livingOrbs()).thenReturn(List.of(orb));
    doReturn(new RayTraceResult(player.getEyeLocation().add(0, 0, 3).toVector()))
        .when(world)
        .rayTraceBlocks(any(), any(), anyDouble(), any(), anyBoolean());
    try (var rp = mockStatic(RPCharacters.class)) {
      service.onSwing(new PlayerAnimationEvent(player));
      verify(session).claimTiredNotice();
    }
  }

  ResonanceSession activate(CharacterTestSupport characters, String label, double fire) {
    CharacterSession identity = characters.start(player, label);
    ResonanceSession resonance = new ResonanceSession();
    resonance.setResonance("fire", fire);
    sessions.put(identity, resonance);
    when(profiles.characterId(player)).thenReturn(identity.ref().characterId().toString());
    return resonance;
  }

  void allowHit(MeditationSession session) {
    var orb = mock(MeditationOrb.class);
    when(orb.getLocation(anyInt())).thenAnswer(ignored -> player.getEyeLocation().add(0, 0, 2));
    when(session.livingOrbs()).thenReturn(List.of(orb));
    when(session.claimSwing(anyLong())).thenReturn(true);
    when(session.canHit(anyLong())).thenReturn(true);
    doReturn(null).when(world).rayTraceBlocks(any(), any(), anyDouble(), any(), anyBoolean());
  }

  @Test
  void returningToTheSameCharacterCannotSpendFocusOrGrantResonanceFromOldOrbs() {
    var characters = new CharacterTestSupport();
    sessions.start(characters.plugin, null);
    var original = activate(characters, "Alice", 4);
    var firstIdentity = Characters.currentSession(player).orElseThrow();
    var old = start();
    allowHit(old);
    doAnswer(
            call -> {
              ((ResonanceSession) call.getArgument(2)).addResonance("fire", 10);
              return false;
            })
        .when(old).onOrbHit(any(), any(), any(), any());
    activate(characters, "Bob", 8);
    var replacement = activate(characters, "Alice", 12);
    var returnedIdentity = Characters.currentSession(player).orElseThrow();
    assertEquals(firstIdentity.ref(), returnedIdentity.ref());
    assertNotEquals(firstIdentity, returnedIdentity);

    try (var rp = mockStatic(RPCharacters.class)) {
      var focus = mock(FocusService.class);
      when(focus.trySpend(any(), anyInt())).thenReturn(true);
      rp.when(RPCharacters::getFocusService).thenReturn(focus);
      service.onSwing(new PlayerAnimationEvent(player));
      verify(focus, never()).trySpend(any(), anyInt());
      verify(old, never()).onOrbHit(any(), any(), any(), any());
      assertEquals(4, original.getResonance("fire"));
      assertEquals(12, replacement.getResonance("fire"));
      player.leaveVehicle();
      tick();
      verify(old).end();
      verify(old, never()).tick(any(), any());
      verify(profiles, never()).savePlayer(any());
    }
  }

  @Test
  void focusCallbackEndingTheSessionCannotApplyTheHitToItsReplacement() {
    var characters = new CharacterTestSupport();
    sessions.start(characters.plugin, null);
    var original = activate(characters, "Alice", 4);
    var old = start();
    allowHit(old);
    var replacement = new java.util.concurrent.atomic.AtomicReference<ResonanceSession>();
    try (var rp = mockStatic(RPCharacters.class)) {
      var focus = mock(FocusService.class);
      rp.when(RPCharacters::getFocusService).thenReturn(focus);
      when(focus.trySpend(player, MeditationCache.mentalCostPerHit))
          .thenAnswer(
              ignored -> {
                characters.end(player, Reason.DEATH);
                MeditationService.cancel(player);
                replacement.set(activate(characters, "Bob", 9));
                return true;
              });
      service.onSwing(new PlayerAnimationEvent(player));
      verify(focus).trySpend(player, MeditationCache.mentalCostPerHit);
      verify(old).end();
      verify(old, never()).onOrbHit(any(), any(), any(), any());
      assertEquals(4, original.getResonance("fire"));
      assertEquals(9, replacement.get().getResonance("fire"));
      service.onSwing(new PlayerAnimationEvent(player));
      verifyNoMoreInteractions(focus);
    }
  }

  @Test
  void sessionEndImmediatelyUnlocksFurnitureAndRepeatedCancellationIsHarmless() {
    var characters = new CharacterTestSupport();
    sessions.start(characters.plugin, null);
    activate(characters, "Alice", 4);
    var old = start();
    var post = mock(Furniture.class);
    when(post.getEntityId()).thenReturn(UUID.randomUUID());
    when(circle.getPedestals()).thenReturn(List.of(post));
    assertTrue(MeditationService.locksFurniture(post));
    characters.end(player, Reason.SHUTDOWN);
    MeditationService.cancel(player);
    MeditationService.cancel(player);
    assertFalse(MeditationService.locksFurniture(post));
    tick();
    verify(old).end();
    verify(old, never()).tick(any(), any());
    verify(profiles, never()).savePlayer(any());
    assertEquals(1, created.constructed().size());
  }

  @Test
  void readinessRequiresBothACurrentCharacterAndItsLoadedResonance() {
    var characters = new CharacterTestSupport();
    sessions.start(characters.plugin, null);
    sit();
    service.start();
    tick();
    assertTrue(created.constructed().isEmpty());
    var identity = characters.start(player, "Alice");
    tick();
    assertTrue(created.constructed().isEmpty());
    verify(circle, never()).stampAndSnapshot(any(), anyLong());
    var resonance = new ResonanceSession();
    sessions.put(identity, resonance);
    tick();
    assertEquals(1, created.constructed().size());
    var active = created.constructed().getFirst();
    tick();
    verify(active).tick(player, resonance);
  }
}
