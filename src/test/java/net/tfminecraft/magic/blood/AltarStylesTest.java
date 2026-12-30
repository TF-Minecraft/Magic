package net.tfminecraft.magic.blood;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class AltarStylesTest {
  static final long HOUR = 3_600_000L;
  @TempDir Path temp;
  BloodFixture fx;
  PlayerMock mage;
  BloodRecord record;
  Block target;
  final BloodListener listener = new BloodListener();
  final AtomicLong now = new AtomicLong(1_000 * HOUR);

  @BeforeEach
  void setup() throws Exception {
    fx = new BloodFixture(temp);
    config("");
    AltarStyles.clock = now::get;
    mage = fx.player("mage");
    record = fx.record("mage", BloodStage.ANIMAL);
    target = fx.room(0, 10, 0);
  }

  @AfterEach
  void cleanup() {
    AltarStyles.clock = System::currentTimeMillis;
    AltarStyles.clear();
    AltarOutline.clear();
    fx.close();
  }

  void config(String more) throws Exception {
    Files.writeString(temp.resolve("s.yml"), """
        enabled: true
        placement:
          room:
            styles:
              one: {name: One}
              two: {name: Two, walls: [BRICKS]}
              three: {name: Three, walls: [STONE_BRICKS]}
        """ + more);
    assertTrue(BloodConfig.load(temp.resolve("s.yml").toFile(), fx.logger));
  }

  PlayerInteractEvent click(ItemStack item, Block block, EquipmentSlot hand) {
    now.addAndGet(1_000);
    var event = new PlayerInteractEvent(mage, block == null ? Action.RIGHT_CLICK_AIR : Action.RIGHT_CLICK_BLOCK, item,
        block, BlockFace.UP, hand);
    listener.onInteract(event);
    return event;
  }

  PlayerInteractEvent click(ItemStack item, Block block) {
    return click(item, block, EquipmentSlot.HAND);
  }

  /** An altar from before there was a choice of looks. */
  BloodAltar old() {
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", target, 90f, 1L);
    target.setType(Material.BARRIER);
    BloodAltars.add(altar);
    return altar;
  }

  @Test
  void aCrouchingMageTurnsThroughTheStonesRoomsAndLaysTheOneShown() {
    ItemStack stone = BloodItems.create(BloodItemKind.ALTAR, BloodFixture.id("mage"));
    Block floor = target.getRelative(BlockFace.DOWN);
    mage.setSneaking(true);
    assertTrue(click(stone, null).useItemInHand() == org.bukkit.event.Event.Result.DENY);
    assertEquals("blood.altar.room.carried", mage.nextMessage());
    assertEquals("one", BloodItems.style(stone));
    assertEquals(0, AltarOutline.parts(mage.getUniqueId()), "nowhere to show it");
    click(stone, floor);
    assertEquals("two", BloodItems.style(stone));
    assertEquals(15, AltarOutline.parts(mage.getUniqueId()), "the edges and the way in");
    // A held button is one click.
    now.addAndGet(-900);
    click(stone, floor);
    assertEquals("two", BloodItems.style(stone));
    // After a while the first click shows the one it has again.
    now.addAndGet(11_000);
    click(stone, floor);
    assertEquals("two", BloodItems.style(stone));
    // Where no stone could lie there is no outline to show.
    AltarOutline.clear();
    click(stone, fx.world.getBlockAt(0, 300, 0));
    assertEquals("three", BloodItems.style(stone));
    assertEquals(0, AltarOutline.parts(mage.getUniqueId()));
    click(stone, floor);
    assertEquals("one", BloodItems.style(stone));
    click(stone, floor);
    while (mage.nextMessage() != null) { }

    click(stone, null, EquipmentSlot.OFF_HAND);
    assertNull(mage.nextMessage());
    click(new ItemStack(Material.STONE), null);
    assertNull(mage.nextMessage());
    mage.setSneaking(false);
    click(stone, null);
    assertNull(mage.nextMessage());
    click(stone, floor);
    assertEquals("blood.altar.placed", mage.nextMessage());
    BloodAltar altar = BloodAltars.at(target);
    assertEquals("two", altar.getStyle());
    assertEquals(0, altar.getStyledAt());
    assertEquals(Material.BRICKS, fx.world.getBlockAt(-6, 11, 0).getType());
  }

  @Test
  void whatTheCarriedStoneShowedIsNotTheAltarsChoice() {
    old();
    mage.setSneaking(true);
    click(null, target);
    assertEquals("blood.altar.room.shown", mage.nextMessage());
    BloodAltars.remove(BloodAltars.at(target));
    ItemStack stone = BloodItems.create(BloodItemKind.ALTAR, BloodFixture.id("mage"));
    click(stone, null);
    assertEquals("one", BloodItems.style(stone), "a first look");
  }

  @Test
  void aStoneThatIsNoUseShowsNothing() {
    mage.setSneaking(true);
    click(BloodItems.create(BloodItemKind.ALTAR, "other"), null);
    assertEquals("blood.altar.not_yours", mage.nextMessage());
  }

  @Test
  void withOneLookThereIsNothingToChoose() throws Exception {
    Files.writeString(temp.resolve("s.yml"), "enabled: true\n");
    assertTrue(BloodConfig.load(temp.resolve("s.yml").toFile(), fx.logger));
    assertFalse(AltarStyles.offered());
    BloodAltar altar = old();
    mage.setSneaking(true);
    click(null, target);
    assertEquals("blood.altar.touch.animal", mage.nextMessage());
    assertEquals("blood.altar.next.ready", mage.nextMessage());
    assertNull(mage.nextMessage());
    assertNull(altar.getStyle());
    config("");
    BloodConfig.load(Files.writeString(temp.resolve("t.yml"), Files.readString(temp.resolve("s.yml"))
        .replace("  room:\n", "  room:\n    enabled: false\n")).toFile(), fx.logger);
    assertFalse(AltarStyles.offered());

    // Without a chamber the stone is laid down crouched or not, and has no look to remember.
    PlayerMock second = fx.player("second");
    fx.record("second", BloodStage.ANIMAL);
    second.setSneaking(true);
    second.teleport(new org.bukkit.Location(fx.world, 40.5, 10, 45.5, 170f, 0f));
    Block bare = fx.pocket(40, 10, 40);
    listener.onInteract(new PlayerInteractEvent(second, Action.RIGHT_CLICK_BLOCK,
        BloodItems.create(BloodItemKind.ALTAR, BloodFixture.id("second")), bare.getRelative(BlockFace.DOWN),
        BlockFace.UP, EquipmentSlot.HAND));
    assertEquals("blood.altar.placed", second.nextMessage());
    BloodAltar laid = BloodAltars.at(bare);
    assertNull(laid.getStyle());
    assertNull(laid.getGate());
    assertEquals(0f, Math.abs(laid.getYaw()) % 90);
  }

  @Test
  void theKeeperOfAnOldAltarIsToldAndHasItRebuilt() {
    BloodAltar altar = old();
    record.addSpecies("cow");
    click(null, target);
    for (String said : List.of("touch.animal", "next.ready", "next.given", "room.hint")) {
      assertEquals("blood.altar." + said, mage.nextMessage());
    }
    click(null, target);
    for (int i = 0; i < 3; i++) {
      mage.nextMessage();
    }
    assertNull(mage.nextMessage(), "told once");
    // Nobody else turns its walls, nor a full hand.
    PlayerMock other = fx.player("other");
    other.setSneaking(true);
    now.addAndGet(1_000);
    listener.onInteract(new PlayerInteractEvent(other, Action.RIGHT_CLICK_BLOCK, null, target, BlockFace.UP, EquipmentSlot.HAND));
    assertEquals("blood.altar.stranger_touch", other.nextMessage());
    mage.setSneaking(true);
    mage.getInventory().setItemInMainHand(new ItemStack(Material.DIRT));
    click(null, target);
    assertEquals("blood.altar.touch.animal", mage.nextMessage());
    mage.getInventory().setItemInMainHand(null);
    while (mage.nextMessage() != null) { }

    click(null, target);
    assertEquals("blood.altar.room.shown", mage.nextMessage());
    assertEquals(15, AltarOutline.parts(mage.getUniqueId()));
    click(null, target);
    assertEquals("blood.altar.room.shown", mage.nextMessage());
    now.addAndGet(-900);
    click(null, target);
    assertNull(mage.nextMessage(), "held down");
    assertNull(altar.getStyle(), "only shown so far");
    mage.setSneaking(false);
    click(null, target);
    assertEquals("blood.altar.room.done", mage.nextMessage());
    assertEquals("two", altar.getStyle());
    assertEquals(BlockFace.EAST, altar.getGate());
    assertEquals(now.get(), altar.getStyledAt());
    assertEquals(0, AltarOutline.parts(mage.getUniqueId()));
    assertEquals(Material.BRICKS, fx.world.getBlockAt(-6, 11, 0).getType());
    click(null, target);
    assertEquals("blood.altar.touch.animal", mage.nextMessage(), "a touch again");
    while (mage.nextMessage() != null) { }

    // Once a day; the one it has is left out.
    mage.setSneaking(true);
    click(null, target);
    assertEquals("blood.altar.room.wait", mage.nextMessage());
    now.addAndGet(24 * HOUR);
    for (String next : List.of("three", "one", "three")) {
      click(null, target);
      assertEquals("blood.altar.room.shown", mage.nextMessage(), next);
    }
    // Too late, it is only a touch.
    now.addAndGet(11_000);
    mage.setSneaking(false);
    click(null, target);
    assertEquals("blood.altar.touch.animal", mage.nextMessage());
    while (mage.nextMessage() != null) { }
    mage.setSneaking(true);
    click(null, target);
    mage.setSneaking(false);
    click(null, target);
    mage.nextMessage();
    assertEquals("blood.altar.room.done", mage.nextMessage());
    assertEquals("three", altar.getStyle());
    AltarStyles.forget(mage.getUniqueId());
  }

  @Test
  void whatIsInTheWayKeepsTheRoomAsItIs() {
    BloodAltar altar = old();
    Block chest = fx.world.getBlockAt(2, 10, 3);
    chest.setType(Material.CHEST);
    mage.setSneaking(true);
    click(null, target);
    assertEquals("blood.altar.room.blocked", mage.nextMessage());
    assertEquals(13, AltarOutline.parts(mage.getUniqueId()));
    chest.setType(Material.AIR);
    click(null, target);
    assertEquals("blood.altar.room.shown", mage.nextMessage());
    chest.setType(Material.CHEST);
    mage.setSneaking(false);
    click(null, target);
    assertEquals("blood.altar.room.blocked", mage.nextMessage());
    chest.setType(Material.AIR);
    mage.setSneaking(true);
    AltarRegions.setQuery(location -> List.of("spawn"));
    click(null, target);
    assertEquals("blood.altar.room.claimed", mage.nextMessage());
    AltarRegions.setQuery(location -> List.of());
    fx.world.unloadChunk(-1, -1);
    click(null, target);
    assertEquals("blood.altar.room.unavailable", mage.nextMessage());
    assertNull(altar.getStyle());
  }

  @Test
  void aClaimAtItsCornersHasASayButTheAltarsOwnLockHasNone() {
    BloodAltar altar = old();
    altar.setGate(BlockFace.EAST);
    altar.setStyle("one");
    var plugin = org.mockbukkit.mockbukkit.MockBukkit.createMockPlugin();
    fx.server.getPluginManager().registerEvents(listener, plugin);
    boolean[] claimed = {true};
    Listener claims = new Listener() {
      @EventHandler
      public void onPlace(BlockPlaceEvent event) {
        assertFalse(event.isCancelled(), "not by the altar itself");
        event.setCancelled(claimed[0]);
      }
    };
    fx.server.getPluginManager().registerEvents(claims, plugin);
    for (String said : List.of("claimed", "done")) {
      mage.setSneaking(true);
      click(null, target);
      assertEquals("blood.altar.room.shown", mage.nextMessage());
      mage.setSneaking(false);
      click(null, target);
      assertEquals("blood.altar.room." + said, mage.nextMessage());
      claimed[0] = false;
    }
    assertNull(AltarService.asking());
    assertEquals("two", altar.getStyle());
  }

  @Test
  void aRebuildRefusedAtTheLastMomentCostsNothing() {
    BloodAltar altar = old();
    var plugin = org.mockbukkit.mockbukkit.MockBukkit.createMockPlugin();
    fx.server.getPluginManager().registerEvents(new Listener() {
      @EventHandler
      public void onPlace(BlockPlaceEvent event) {
        fx.world.getBlockAt(2, 10, 3).setType(Material.CHEST);
      }
    }, plugin);
    mage.setSneaking(true);
    click(null, target);
    assertEquals("blood.altar.room.shown", mage.nextMessage());
    mage.setSneaking(false);
    click(null, target);
    assertEquals("blood.altar.room.blocked", mage.nextMessage());
    assertNull(mage.nextMessage());
    assertEquals(0, altar.getStyledAt());
    assertNull(altar.getStyle());
  }

  @Test
  void aLookThatChangesNothingStillCounts() throws Exception {
    BloodConfig.load(Files.writeString(temp.resolve("e.yml"), """
        enabled: true
        placement:
          room:
            styles:
              deep: {}
              two: {walls: [BRICKS]}
        """).toFile(), fx.logger);
    assertEquals(List.of("deep", "two"), RoomTemplate.keys());
  }

  @Test
  void withBloodMagicOffTheWallsStay() throws Exception {
    old();
    BloodConfig.load(Files.writeString(temp.resolve("off.yml"), Files.readString(temp.resolve("s.yml"))
        .replace("enabled: true", "enabled: false")).toFile(), fx.logger);
    assertFalse(AltarStyles.offered());
  }

  @Test
  void theWallsWaitWhileTheKeeperIsBusy() {
    old();
    mage.setSneaking(true);
    UUID id = mage.getUniqueId();
    try (var animals = mockStatic(AnimalRiteService.class); var rites = mockStatic(CharacterRiteService.class);
        var questions = mockStatic(QuestionService.class); var meditation = mockStatic(BloodMeditation.class);
        var carry = mockStatic(CarryService.class)) {
      animals.when(() -> AnimalRiteService.bindingOf(id)).thenReturn(id, (UUID) null);
      click(null, target);
      assertEquals("blood.altar.room.busy", mage.nextMessage());
      rites.when(() -> CharacterRiteService.hasRite(id)).thenReturn(true, false);
      click(null, target);
      assertEquals("blood.altar.room.busy", mage.nextMessage());
      questions.when(() -> QuestionService.asking(id)).thenReturn(true, false);
      click(null, target);
      assertEquals("blood.altar.room.busy", mage.nextMessage());
      meditation.when(() -> BloodMeditation.isMeditating(id)).thenReturn(true, false);
      click(null, target);
      assertEquals("blood.altar.room.busy", mage.nextMessage());
      carry.when(() -> CarryService.carried(mage)).thenReturn(mage);
      click(null, target);
      assertEquals("blood.altar.room.busy", mage.nextMessage());
      carry.when(() -> CarryService.carried(mage)).thenReturn(null);
      click(null, target);
      assertEquals("blood.altar.room.shown", mage.nextMessage());
    }
  }

  @Test
  void theOutlineMarksTheWayInOnEverySide() {
    for (BlockFace side : AltarRoom.SIDES) {
      AltarOutline.show(mage, target, null, side);
      assertEquals(15, AltarOutline.parts(mage.getUniqueId()));
      long outside = fx.world.getEntitiesByClass(org.bukkit.entity.ItemDisplay.class).stream()
          .filter(display -> display.isValid() && display.getItemStack().getType() == Material.WHITE_CONCRETE)
          .filter(display -> (display.getLocation().getX() - 0.5) * side.getModX()
              + (display.getLocation().getZ() - 0.5) * side.getModZ() > 4.5).count();
      assertEquals(3, outside, side.name());
    }
  }
}
