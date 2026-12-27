package net.tfminecraft.magic.blood;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import net.tfminecraft.interactiblefurniture.events.FurniturePlaceEvent;
import net.tfminecraft.interactiblefurniture.furniture.Furniture;

class RoomLockTest {
  @TempDir Path temp;
  BloodFixture fx;
  final BloodListener listener = new BloodListener();

  @BeforeEach
  void setup() {
    fx = new BloodFixture(temp);
  }

  @AfterEach
  void cleanup() {
    fx.close();
  }

  void config(String yaml) throws Exception {
    Files.writeString(temp.resolve("r.yml"), "enabled: true\n" + yaml);
    assertTrue(BloodConfig.load(temp.resolve("r.yml").toFile(), fx.logger));
  }

  @Test
  void theDesignsBlocksAndHeightComeFromTheConfig() throws Exception {
    config(String.join("\n", "placement:", "  room:", "    design:", "      height: 1", "      altar_light: 40",
        "      floor: [STONE_BRICKS]", "      walls: [COBBLESTONE, UNOBTAINIUM, WATER]", "      ceiling: [AIR]",
        "      candle: [BLACK_CANDLE]", ""));
    assertEquals(3, BloodConfig.roomHeight());
    assertEquals(15, RoomTemplate.altarLight());
    Block target = fx.room(0, 10, 0);
    AltarRoom.plan(target, BlockFace.EAST).apply();
    assertEquals(Material.STONE_BRICKS, fx.world.getBlockAt(2, 9, 2).getType());
    // The gate is on the east, so this is the wall across from it.
    assertEquals(Material.COBBLESTONE, fx.world.getBlockAt(-6, 11, 0).getType());
    assertEquals(Material.BLACK_CANDLE, fx.world.getBlockAt(-5, 11, 0).getType());
    assertTrue(fx.world.getBlockAt(4, 13, 4).getType().name().endsWith("DEEPSLATE_BRICKS"), "an empty list is the built-in one");
    Block glow = target.getRelative(BlockFace.UP);
    assertEquals(15, ((Levelled) glow.getBlockData()).getLevel());
    BloodAltar altar = BloodAltar.create("g", "o", target, 0f, 1L);
    BloodAltars.add(altar);
    AltarService.purify(altar, "test");
    assertEquals(Material.AIR, glow.getType());
  }

  @Test
  void liquidsNeverRunIntoAChamberAndBlastsSpareItsWalls() {
    Block target = fx.room(0, 10, 0);
    int edge = BloodConfig.lockGate();
    Block door = fx.world.getBlockAt(edge, 10, 2);
    Block outside = fx.world.getBlockAt(edge + 1, 10, 2);
    Block faraway = fx.world.getBlockAt(30, 10, 30);
    org.bukkit.event.block.BlockFromToEvent beforeAnyAltar = new org.bukkit.event.block.BlockFromToEvent(outside, door);
    listener.onLiquidFlow(beforeAnyAltar);
    assertFalse(beforeAnyAltar.isCancelled(), "With no altar anywhere, water runs as it likes");

    BloodAltars.add(BloodAltar.create(BloodFixture.id("mage"), "o", target, 0f, 1L));
    org.bukkit.event.block.BlockFromToEvent in = new org.bukkit.event.block.BlockFromToEvent(outside, door);
    listener.onLiquidFlow(in);
    assertTrue(in.isCancelled(), "Water poured outside stops at the chamber");
    org.bukkit.event.block.BlockFromToEvent away = new org.bukkit.event.block.BlockFromToEvent(faraway,
        faraway.getRelative(BlockFace.EAST));
    listener.onLiquidFlow(away);
    assertFalse(away.isCancelled());

    // A wall the altar never changed is still the chamber's: a blast leaves it.
    Block wall = fx.world.getBlockAt(edge, 11, 0);
    List<Block> blown = new java.util.ArrayList<>(List.of(wall, faraway));
    listener.onBlockExplode(new org.bukkit.event.block.BlockExplodeEvent(faraway, faraway.getState(), blown, 1f, null));
    assertEquals(List.of(faraway), blown);
  }

  @Test
  void theChamberIsLockedToAllButStaff() throws Exception {
    Block target = fx.room(0, 10, 0);
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", target, 0f, 1L);
    BloodAltars.add(altar);
    // Placed before gates were recorded: the gate side's depth all round.
    assertSame(altar, AltarRoom.lockedBy(fx.world.getBlockAt(8, 4, -8)));
    assertSame(altar, AltarRoom.lockedBy(fx.world.getBlockAt(-8, 18, 8)));
    assertNull(AltarRoom.lockedBy(fx.world.getBlockAt(9, 10, 0)));
    assertNull(AltarRoom.lockedBy(fx.world.getBlockAt(0, 10, -9)));
    assertNull(AltarRoom.lockedBy(fx.world.getBlockAt(0, 3, 0)));
    assertNull(AltarRoom.lockedBy(fx.world.getBlockAt(0, 19, 0)));
    for (BlockFace gate : AltarRoom.SIDES) {
      altar.setGate(gate);
      BlockFace aside = gate.getModX() == 0 ? BlockFace.EAST : BlockFace.SOUTH;
      assertSame(altar, AltarRoom.lockedBy(target.getRelative(gate, 8).getRelative(aside, 10)));
      assertNull(AltarRoom.lockedBy(target.getRelative(gate, 9)));
      assertSame(altar, AltarRoom.lockedBy(target.getRelative(gate, -10).getRelative(aside, -10)));
      assertNull(AltarRoom.lockedBy(target.getRelative(gate, -11)));
      assertNull(AltarRoom.lockedBy(target.getRelative(aside, 11)));
      assertEquals(4, AltarRoom.corners(target, gate).stream().filter(at -> AltarRoom.lockedBy(at) == altar).count());
      assertEquals(0, AltarRoom.corners(target, gate).stream().map(at -> at.getRelative(aside, 21)).filter(at -> AltarRoom.lockedBy(at) != null).count());
    }
    // The chamber itself, where the voices speak, is smaller than the rock locked around it.
    assertSame(altar, AltarRoom.chamberOf(fx.world.getBlockAt(5, 7, -5)));
    assertNull(AltarRoom.chamberOf(fx.world.getBlockAt(8, 10, 0)));
    assertNull(AltarRoom.chamberOf(fx.world.getBlockAt(0, 10, 8)));
    assertNull(AltarRoom.chamberOf(fx.world.getBlockAt(0, 16, 0)));
    assertNull(AltarRoom.chamberOf(fx.world.getBlockAt(0, 6, 0)));
    org.mockbukkit.mockbukkit.world.WorldMock elsewhere = new org.mockbukkit.mockbukkit.world.WorldMock();
    elsewhere.setName("elsewhere");
    fx.server.addWorld(elsewhere);
    assertNull(AltarRoom.lockedBy(elsewhere.getBlockAt(0, 10, 0)));
    assertNull(AltarRoom.chamberOf(elsewhere.getBlockAt(0, 10, 0)));

    PlayerMock mage = fx.player("mage");
    Block wall = fx.world.getBlockAt(5, 11, 0);
    BlockBreakEvent breakWall = new BlockBreakEvent(wall, mage);
    listener.onBreak(breakWall);
    assertTrue(breakWall.isCancelled());
    assertEquals("blood.altar.room_locked", mage.nextMessage());
    Block air = fx.world.getBlockAt(2, 10, 2);
    BlockPlaceEvent torch = new BlockPlaceEvent(air, air.getState(), air.getRelative(BlockFace.DOWN),
        new ItemStack(Material.TORCH), mage, true, EquipmentSlot.HAND);
    listener.onPlace(torch);
    assertTrue(torch.isCancelled());
    assertEquals("blood.altar.room_locked", mage.nextMessage());

    PlayerBucketEmptyEvent pour = mock(PlayerBucketEmptyEvent.class);
    when(pour.getPlayer()).thenReturn(mage);
    when(pour.getBlock()).thenReturn(air);
    listener.onBucketEmpty(pour);
    verify(pour).setCancelled(true);
    PlayerBucketFillEvent scoop = mock(PlayerBucketFillEvent.class);
    when(scoop.getPlayer()).thenReturn(mage);
    when(scoop.getBlock()).thenReturn(air);
    listener.onBucketFill(scoop);
    verify(scoop).setCancelled(true);
    Entity frame = mock(Hanging.class);
    when(frame.getLocation()).thenReturn(air.getLocation());
    HangingPlaceEvent hang = mock(HangingPlaceEvent.class);
    when(hang.getEntity()).thenReturn((Hanging) frame);
    listener.onHang(hang);
    verify(hang).setCancelled(true);
    ArmorStand stand = fx.world.spawn(air.getLocation(), ArmorStand.class);
    EntityPlaceEvent standPlace = mock(EntityPlaceEvent.class);
    when(standPlace.getEntity()).thenReturn(stand);
    when(standPlace.getPlayer()).thenReturn(mage);
    listener.onEntityPlace(standPlace);
    verify(standPlace).setCancelled(true);
    FurniturePlaceEvent furniture = new FurniturePlaceEvent(new Furniture("chair", air.getLocation(), java.util.UUID.randomUUID()), mage);
    listener.onFurniturePlace(furniture);
    assertTrue(furniture.isCancelled());
    mage.nextMessage();
    mage.nextMessage();
    mage.nextMessage();
    mage.nextMessage();

    Block outside = fx.world.getBlockAt(20, 10, 20);
    BlockPlaceEvent away = new BlockPlaceEvent(outside, outside.getState(), outside.getRelative(BlockFace.DOWN),
        new ItemStack(Material.TORCH), mage, true, EquipmentSlot.HAND);
    listener.onPlace(away);
    assertFalse(away.isCancelled());
    FurniturePlaceEvent farFurniture = new FurniturePlaceEvent(new Furniture("chair", outside.getLocation(), java.util.UUID.randomUUID()), mage);
    listener.onFurniturePlace(farFurniture);
    assertFalse(farFurniture.isCancelled());
    HangingPlaceEvent farHang = mock(HangingPlaceEvent.class);
    Entity farFrame = mock(Hanging.class);
    when(farFrame.getLocation()).thenReturn(outside.getLocation());
    when(farHang.getEntity()).thenReturn((Hanging) farFrame);
    listener.onHang(farHang);
    verify(farHang, never()).setCancelled(true);
    PlayerBucketEmptyEvent farPour = mock(PlayerBucketEmptyEvent.class);
    when(farPour.getBlock()).thenReturn(outside);
    listener.onBucketEmpty(farPour);
    verify(farPour, never()).setCancelled(true);
    PlayerBucketFillEvent farScoop = mock(PlayerBucketFillEvent.class);
    when(farScoop.getBlock()).thenReturn(outside);
    listener.onBucketFill(farScoop);
    verify(farScoop, never()).setCancelled(true);
    EntityPlaceEvent farStand = mock(EntityPlaceEvent.class);
    ArmorStand farStandEntity = fx.world.spawn(outside.getLocation(), ArmorStand.class);
    when(farStand.getEntity()).thenReturn(farStandEntity);
    listener.onEntityPlace(farStand);
    verify(farStand, never()).setCancelled(true);

    mage.addAttachment(MockBukkit.createMockPlugin(), BloodListener.BYPASS, true);
    BlockBreakEvent staffBreak = new BlockBreakEvent(wall, mage);
    listener.onBreak(staffBreak);
    assertFalse(staffBreak.isCancelled());
    assertNull(mage.nextMessage());
    assertTrue(BloodListener.locked(null, wall));
  }

  @Test
  void claimsAtTheChambersCornersRefuseThePlacement() {
    PlayerMock player = fx.player("mage");
    fx.record("mage", BloodStage.ANIMAL);
    Block target = fx.room(0, 10, 0);
    Set<Integer> denied = Set.of(8);
    fx.server.getPluginManager().registerEvents(new Listener() {
      @EventHandler
      public void onPlace(BlockPlaceEvent event) {
        if (denied.contains(event.getBlock().getX()) && event.getBlock().getZ() == -10) {
          event.setCancelled(true);
        }
      }
    }, MockBukkit.createMockPlugin());
    assertEquals("blood.altar.place.region",
        AltarService.place(player, BloodItems.create(BloodItemKind.ALTAR, BloodFixture.id("mage")), target));
    assertNull(BloodAltars.at(target));
  }

  @Test
  void theLocksReachComesFromTheConfig() throws Exception {
    config("placement:\n  room:\n    lock: { sides: 12, gate: -1, above: 6, below: 1 }\n");
    assertEquals(List.of(12, 0, 6, 1), List.of(BloodConfig.lockSides(), BloodConfig.lockGate(),
        BloodConfig.lockAbove(), BloodConfig.lockBelow()));
    config("placement:\n  room:\n    design: { height: 8 }\n");
    assertEquals(9, BloodConfig.lockAbove(), "its own roof is always inside");
  }

  @Test
  void handsLeaveTheChambersCandlesAlone() {
    PlayerMock mage = fx.player("mage");
    BloodAltars.add(BloodAltar.create(BloodFixture.id("mage"), "o", fx.room(0, 10, 0), 0f, 1L));
    Block candle = fx.world.getBlockAt(-5, 11, 0);
    candle.setType(Material.CANDLE);
    Block outside = fx.world.getBlockAt(20, 10, 20);
    outside.setType(Material.CANDLE);
    assertTrue(clicked(mage, candle).isCancelled());
    assertFalse(clicked(mage, outside).isCancelled());
    mage.addAttachment(MockBukkit.createMockPlugin(), BloodListener.BYPASS, true);
    assertFalse(clicked(mage, candle).isCancelled());
  }

  org.bukkit.event.player.PlayerInteractEvent clicked(PlayerMock player, Block block) {
    var event = new org.bukkit.event.player.PlayerInteractEvent(player,
        org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK, null, block, BlockFace.UP, EquipmentSlot.HAND);
    listener.onInteract(event);
    return event;
  }

  @Test
  void pistonsNeitherPushInNorPullOut() {
    BloodAltars.add(BloodAltar.create("m", "o", fx.room(0, 10, 0), 0f, 1L));
    Block piston = fx.world.getBlockAt(10, 10, 0);
    Block pushed = fx.world.getBlockAt(9, 10, 0);
    var in = new org.bukkit.event.block.BlockPistonExtendEvent(piston, List.of(pushed), BlockFace.WEST);
    listener.onPistonExtend(in);
    assertTrue(in.isCancelled());
    var arm = new org.bukkit.event.block.BlockPistonExtendEvent(pushed, List.of(), BlockFace.WEST);
    listener.onPistonExtend(arm);
    assertTrue(arm.isCancelled());
    var away = new org.bukkit.event.block.BlockPistonExtendEvent(fx.world.getBlockAt(20, 10, 0),
        List.of(fx.world.getBlockAt(21, 10, 0)), BlockFace.EAST);
    listener.onPistonExtend(away);
    assertFalse(away.isCancelled());
    var back = new org.bukkit.event.block.BlockPistonRetractEvent(piston, List.of(pushed), BlockFace.EAST);
    listener.onPistonRetract(back);
    assertTrue(back.isCancelled());
  }
}
