package net.tfminecraft.magic.blood;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.Mockito.*;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.MockedStatic;

import net.tfminecraft.interactiblefurniture.InteractibleFurniture;
import net.tfminecraft.interactiblefurniture.events.FurnitureBreakEvent;
import net.tfminecraft.interactiblefurniture.events.FurnitureInteractEvent;
import net.tfminecraft.interactiblefurniture.furniture.Furniture;
import net.tfminecraft.interactiblefurniture.furniture.FurnitureType;
import net.tfminecraft.interactiblefurniture.loaders.FurnitureLoader;
import net.tfminecraft.interactiblefurniture.manager.FurnitureManager;
import net.tfminecraft.interactiblefurniture.manager.handlers.FurniturePlacementHandler;
import net.tfminecraft.interactiblefurniture.manager.handlers.InteractionHandler;

class AltarPedestalsTest {
  @TempDir Path temp;
  BloodFixture fx;
  MockedStatic<InteractibleFurniture> bridge;
  MockedStatic<FurniturePlacementHandler> placement;
  MockedStatic<InteractionHandler> interaction;
  InteractibleFurniture plugin;
  FurnitureManager manager;
  final Map<UUID, Furniture> placed = new HashMap<>();
  int spawns;
  org.bukkit.plugin.Plugin ifPlugin;

  @BeforeEach
  void setup() {
    fx = new BloodFixture(temp);
    ifPlugin = org.mockbukkit.mockbukkit.MockBukkit.createMockPlugin("InteractibleFurniture");
    plugin = mock(InteractibleFurniture.class);
    manager = mock(FurnitureManager.class);
    when(plugin.getFurnitureManager()).thenReturn(manager);
    when(manager.getPlacedFurniture()).thenReturn(placed);
    bridge = mockStatic(InteractibleFurniture.class);
    bridge.when(InteractibleFurniture::getInstance).thenReturn(plugin);
    placement = mockStatic(FurniturePlacementHandler.class);
    // The third free spot finds something already there.
    placement.when(() -> FurniturePlacementHandler.spawnDisplayEntity(any(), any(), anyFloat(), any()))
        .thenAnswer(i -> ++spawns == 3 ? null : fx.world.spawn(i.getArgument(1, Location.class), ItemDisplay.class));
    interaction = mockStatic(InteractionHandler.class);
    FurnitureType type = mock(FurnitureType.class);
    when(type.getId()).thenReturn("pedestal");
    when(type.getLayers()).thenReturn(List.of());
    FurnitureLoader.getMap().put("pedestal", type);
  }

  @AfterEach
  void cleanup() {
    FurnitureLoader.getMap().remove("pedestal");
    interaction.close();
    placement.close();
    bridge.close();
    fx.close();
  }

  /** The rising scrape is the only sound placing pedestals makes. */
  long debris(PlayerMock player) {
    return player.getHeardSounds().size();
  }

  @Test
  void aPedestalWithoutATransformationRisesAtOnce() {
    fx.open(-4, 10, -4, 4, 12, 4);
    Block center = fx.world.getBlockAt(0, 10, 0);
    PlayerMock watcher = fx.player("watcher");
    ItemDisplay flat = mock(ItemDisplay.class);
    when(flat.getUniqueId()).thenReturn(UUID.randomUUID());
    when(flat.getLocation()).thenReturn(new Location(fx.world, 4.5, 10, 0.5));
    when(flat.isValid()).thenReturn(true);
    placement.when(() -> FurniturePlacementHandler.spawnDisplayEntity(any(), any(), anyFloat(), any()))
        .thenAnswer(i -> ++spawns == 1 ? flat : null);
    spawns = 0; // stubbing ran the old answer once
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", center, 0f, 1L);
    assertEquals(1, AltarPedestals.place(altar, center));
    assertEquals(1, debris(watcher), "Nothing to sink, so it comes up straight away");
    watcher.assertSoundHeard(org.bukkit.Sound.BLOCK_ANCIENT_DEBRIS_PLACE);
    verify(flat, never()).setTransformation(any());
  }

  @Test
  void aPedestalGoneBeforeItsTurnMakesNoSound() {
    fx.open(-4, 10, -4, 4, 12, 4);
    Block center = fx.world.getBlockAt(0, 10, 0);
    PlayerMock watcher = fx.player("watcher");
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", center, 0f, 1L);
    assertEquals(7, AltarPedestals.place(altar, center));
    for (String id : altar.getPedestals()) {
      fx.server.getEntity(UUID.fromString(id)).remove();
    }
    fx.server.getScheduler().performTicks(2 + AltarPedestals.RISE_GAP * 8);
    assertEquals(0, debris(watcher));
  }

  @Test
  void withoutThePluginRunningThePedestalsRiseAtOnce() {
    fx.open(-4, 10, -4, 4, 12, 4);
    Block center = fx.world.getBlockAt(0, 10, 0);
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", center, 0f, 1L);
    net.tfminecraft.magic.Magic plugin = net.tfminecraft.magic.Magic.plugin;
    net.tfminecraft.magic.Magic.plugin = null;
    try {
      assertEquals(7, AltarPedestals.place(altar, center));
    } finally {
      net.tfminecraft.magic.Magic.plugin = plugin;
    }
    ItemDisplay last = (ItemDisplay) fx.server.getEntity(UUID.fromString(altar.getPedestals().get(6)));
    assertEquals(0f, last.getTransformation().getTranslation().y(), 1e-6, "Never sunk: no scheduler to raise it");
    assertEquals(AltarPedestals.RISE_TICKS, last.getInterpolationDuration());
  }

  @Test
  void theRingFacesTheAltar() {
    assertEquals(0f, AltarPedestals.yaw(0, -4));
    assertEquals(270f, AltarPedestals.yaw(4, 0));
    assertEquals(180f, AltarPedestals.yaw(0, 4));
    assertEquals(90f, AltarPedestals.yaw(-4, 0));
    assertEquals(315f, AltarPedestals.yaw(3, -3));
    assertEquals(225f, AltarPedestals.yaw(3, 3));
    assertEquals(135f, AltarPedestals.yaw(-3, 3));
    assertEquals(45f, AltarPedestals.yaw(-3, -3));
    assertEquals(8, AltarPedestals.ring().length);
    // An altar saved before it kept pedestals reads back with none.
    assertTrue(new com.google.gson.Gson().fromJson("{\"pedestals\":null}", BloodAltar.class).getPedestals().isEmpty());
  }

  @Test
  void theAltarSetsOutPedestalsOnFreeSpotsThatOnlyPurifyingRemoves() {
    fx.open(-4, 10, -4, 4, 12, 4);
    Block center = fx.world.getBlockAt(0, 10, 0);
    fx.world.getBlockAt(4, 10, 0).setType(Material.CHEST);
    fx.world.getBlockAt(-4, 9, 0).setType(Material.AIR);
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", center, 0f, 1L);

    assertEquals(5, AltarPedestals.place(altar, center));
    assertEquals(5, altar.getPedestals().size());
    // Placed at once, but each comes up out of the floor in turn.
    ItemDisplay last = (ItemDisplay) fx.server.getEntity(UUID.fromString(altar.getPedestals().get(4)));
    assertEquals(-1f, last.getTransformation().getTranslation().y(), 1e-6, "Sunk in the floor at first");
    fx.server.getScheduler().performTicks(1 + AltarPedestals.RISE_GAP * 4);
    assertEquals(-1f, last.getTransformation().getTranslation().y(), 1e-6, "Still waiting its turn");
    fx.server.getScheduler().performTicks(1);
    assertEquals(0f, last.getTransformation().getTranslation().y(), 1e-6, "Then it rises");
    assertEquals(AltarPedestals.RISE_TICKS, last.getInterpolationDuration());
    assertEquals(5, placed.size());
    verify(manager, times(5)).persistFurniture(any());
    interaction.verify(() -> InteractionHandler.spawnInteraction(any()), times(5));
    placement.verify(() -> FurniturePlacementHandler.placeBarrierBlocks(any(), any(), any(), eq(BlockFace.UP)), times(5));
    Furniture first = placed.values().iterator().next();
    assertNull(AltarPedestals.owner(first));
    BloodAltars.add(altar);
    assertSame(altar, AltarPedestals.owner(first));
    assertNull(AltarPedestals.owner(null));
    assertNull(AltarPedestals.owner(new Furniture("pedestal", center.getLocation(), null)));
    Furniture stray = new Furniture("pedestal", center.getLocation(), UUID.randomUUID());
    assertNull(AltarPedestals.owner(stray));

    BloodListener listener = new BloodListener();
    PlayerMock thief = fx.player("thief");
    FurnitureBreakEvent broken = new FurnitureBreakEvent(first, thief);
    listener.onFurnitureBreak(broken);
    assertTrue(broken.isCancelled());
    assertEquals("blood.altar.pedestal_bound", thief.nextMessage());
    FurnitureBreakEvent byPlugin = new FurnitureBreakEvent(first, null);
    listener.onFurnitureBreak(byPlugin);
    assertFalse(byPlugin.isCancelled());
    FurnitureBreakEvent other = new FurnitureBreakEvent(stray, thief);
    listener.onFurnitureBreak(other);
    assertFalse(other.isCancelled());

    thief.setSneaking(true);
    FurnitureInteractEvent carry = new FurnitureInteractEvent(thief, first);
    listener.onFurnitureInteract(carry);
    assertTrue(carry.isCancelled());
    assertEquals("blood.altar.pedestal_bound", thief.nextMessage());
    FurnitureInteractEvent strayCarry = new FurnitureInteractEvent(thief, stray);
    listener.onFurnitureInteract(strayCarry);
    assertFalse(strayCarry.isCancelled());
    thief.getInventory().setItemInMainHand(new ItemStack(Material.STICK));
    FurnitureInteractEvent withItem = new FurnitureInteractEvent(thief, first);
    listener.onFurnitureInteract(withItem);
    assertFalse(withItem.isCancelled());
    thief.setSneaking(false);
    thief.getInventory().setItemInMainHand(null);
    FurnitureInteractEvent use = new FurnitureInteractEvent(thief, first);
    listener.onFurnitureInteract(use);
    assertFalse(use.isCancelled());

    // One pedestal is not loaded when the altar is purified: it stays bound until its chunk loads.
    UUID unloaded = UUID.randomUUID();
    altar.getPedestals().add(unloaded.toString());
    AltarService.purify(altar, "test");
    verify(manager, times(5)).removePlugin(any());
    assertTrue(altar.getPedestals().isEmpty());
    assertEquals(java.util.Set.of(unloaded.toString()), AltarPedestals.leftovers());
    Furniture late = new Furniture("pedestal", center.getLocation(), unloaded);
    assertTrue(AltarPedestals.bound(late));
    assertFalse(AltarPedestals.bound(stray));
    assertFalse(AltarPedestals.bound(null));
    assertFalse(AltarPedestals.bound(new Furniture("pedestal", center.getLocation(), null)));
    BloodStore store = new BloodStore(new java.io.File(fx.data.toFile(), "blood"), fx.logger);
    assertEquals(List.of(unloaded.toString()), store.loadLeftovers());

    AltarPedestals.sweep();
    verify(manager, times(5)).removePlugin(any());
    placed.put(unloaded, late);
    AltarPedestals.sweep();
    verify(manager).removePlugin(late);
    assertTrue(AltarPedestals.leftovers().isEmpty());
    assertTrue(store.loadLeftovers().isEmpty());
    AltarPedestals.sweep();
  }

  @Test
  void leftoversSurviveARestartAndBadIdsAreDropped() throws Exception {
    java.io.File root = new java.io.File(fx.data.toFile(), "left");
    BloodStore store = new BloodStore(root, fx.logger);
    assertTrue(store.loadLeftovers().isEmpty());
    root.mkdirs();
    java.nio.file.Files.writeString(new java.io.File(root, "leftover_pedestals.json").toPath(),
        "[\"not-a-uuid\", null, \"\", \"" + UUID.randomUUID() + "\"]");
    AltarPedestals.init(store);
    assertEquals(2, AltarPedestals.leftovers().size());
    AltarPedestals.sweep();
    assertEquals(1, AltarPedestals.leftovers().size());
    assertEquals(1, store.loadLeftovers().size());
    when(plugin.getFurnitureManager()).thenReturn(null);
    AltarPedestals.sweep();
    assertEquals(1, AltarPedestals.leftovers().size());
    java.nio.file.Files.writeString(new java.io.File(root, "leftover_pedestals.json").toPath(), "{broken");
    assertTrue(store.loadLeftovers().isEmpty());
    AltarPedestals.clear();
    BloodAltar altar = BloodAltar.create("a", "o", fx.pocket(0, 10, 0), 0f, 1L);
    altar.getPedestals().add(UUID.randomUUID().toString());
    AltarPedestals.remove(altar);
    assertEquals(1, AltarPedestals.leftovers().size());
    altar.getPedestals().add(AltarPedestals.leftovers().iterator().next());
    AltarPedestals.remove(altar);
    assertEquals(1, AltarPedestals.leftovers().size());
  }


  Furniture pedestal(BloodAltar altar, FurnitureType type, boolean loaded,
      net.tfminecraft.interactiblefurniture.furniture.PlacedSlot active) {
    Furniture furniture = mock(Furniture.class);
    UUID id = loaded ? fx.world.spawn(new Location(fx.world, 0, 10, 0), ItemDisplay.class).getUniqueId() : UUID.randomUUID();
    when(furniture.getEntityId()).thenReturn(id);
    when(furniture.getType()).thenReturn(type);
    when(furniture.getLoc()).thenReturn(new Location(fx.world, 2, 10, 0));
    when(furniture.getActiveSlot("item")).thenReturn(java.util.Optional.ofNullable(active));
    when(furniture.getOrCreatePlacedSlot("item"))
        .thenReturn(mock(net.tfminecraft.interactiblefurniture.furniture.PlacedSlot.class));
    placed.put(id, furniture);
    altar.getPedestals().add(id.toString());
    return furniture;
  }

  net.tfminecraft.interactiblefurniture.furniture.PlacedSlot showing(ItemStack item, UUID stand) {
    var slot = mock(net.tfminecraft.interactiblefurniture.furniture.PlacedSlot.class);
    when(slot.getCurrentItem()).thenReturn(item);
    when(slot.getDisplayStandId()).thenReturn(stand);
    return slot;
  }

  @Test
  void artefactsGoInPlaceOfTheOneTheyFollowOrOnTheFirstFreePedestal() {
    BloodFixture.loadBundled(fx.logger);
    BloodRecord record = BloodRecords.getOrCreate(BloodFixture.id("mage"), "o");
    record.setStage(BloodStage.FINAL);
    record.setPath(BloodPath.DEVOTEE);
    ItemStack fresh = BloodArtefacts.create(record, "devotee:5");
    var nested = mock(net.tfminecraft.interactiblefurniture.furniture.SlotDefinition.class);
    when(nested.isFurnitureSlot()).thenReturn(true);
    var slot = mock(net.tfminecraft.interactiblefurniture.furniture.SlotDefinition.class);
    when(slot.getId()).thenReturn("item");
    Map<String, net.tfminecraft.interactiblefurniture.furniture.SlotDefinition> slots = new java.util.LinkedHashMap<>();
    slots.put("nested", nested);
    slots.put("item", slot);
    FurnitureType type = mock(FurnitureType.class);
    when(type.getSlots()).thenReturn(slots);
    FurnitureType nestedOnly = mock(FurnitureType.class);
    when(nestedOnly.getSlots()).thenReturn(Map.of("nested", nested));
    BloodAltar altar = BloodAltar.create("a", "o", fx.pocket(0, 10, 0), 0f, 1L);
    altar.getPedestals().add(UUID.randomUUID().toString());
    pedestal(altar, null, true, null);
    pedestal(altar, nestedOnly, true, null);
    pedestal(altar, type, false, null);
    Furniture other = pedestal(altar, type, true, showing(BloodArtefacts.create(record, "devotee:0"), null));
    pedestal(altar, type, true, showing(null, null));
    pedestal(altar, type, true, showing(null, UUID.randomUUID()));
    ItemDisplay stand = fx.world.spawn(new Location(fx.world, 0, 10, 0), ItemDisplay.class);
    stand.setItemStack(BloodArtefacts.create(record, "devotee:2"));
    Furniture standing = pedestal(altar, type, true, showing(null, stand.getUniqueId()));
    Furniture free = pedestal(altar, type, true, null);
    Furniture later = pedestal(altar, type, true, null);

    assertTrue(AltarPedestals.offer(altar, fresh, null));
    verify(free.getOrCreatePlacedSlot("item")).spawnDisplayStand(any(), eq(fresh), any(), isNull());
    verify(manager).persistFurniture(free);
    verify(later, never()).getOrCreatePlacedSlot(any());
    assertTrue(AltarPedestals.offer(altar, fresh, "devotee:2"));
    verify(standing).removeActiveSlot("item");
    verify(standing.getOrCreatePlacedSlot("item")).spawnDisplayStand(any(), eq(fresh), any(), isNull());
    assertTrue(AltarPedestals.offer(altar, fresh, "devotee:0"));
    verify(other).removeActiveSlot("item");
    assertTrue(AltarPedestals.offer(altar, fresh, "devotee:7"), "Nothing to replace: the first free one");

    BloodAltar full = BloodAltar.create("b", "o", fx.pocket(5, 10, 5), 0f, 1L);
    pedestal(full, type, true, showing(fresh, null));
    assertFalse(AltarPedestals.offer(full, fresh, "devotee:1"));
    assertFalse(AltarPedestals.offer(full, null, null));
    when(plugin.getFurnitureManager()).thenReturn(null);
    assertFalse(AltarPedestals.offer(full, fresh, null));
  }

  @Test
  void inAChamberTheyStandInItsWallsFacingTheRoom() {
    fx.open(-5, 10, -5, 5, 12, 5);
    Block center = fx.world.getBlockAt(0, 10, 0);
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", center, 0f, 1L);
    altar.setGate(BlockFace.EAST);
    java.util.Set<String> seen = new java.util.HashSet<>();
    placement.when(() -> FurniturePlacementHandler.spawnDisplayEntity(any(), any(), anyFloat(), any())).thenAnswer(i -> {
      Location at = i.getArgument(1, Location.class);
      seen.add(at.getBlockX() + " " + at.getBlockZ() + " " + Math.round(i.getArgument(2, Float.class)));
      return fx.world.spawn(at, ItemDisplay.class);
    });
    seen.clear();
    assertEquals(8, AltarPedestals.place(altar, center));
    assertEquals(java.util.Set.of("4 5 180", "0 5 180", "-4 5 180", "-5 2 90", "-5 -2 90", "-4 -5 0", "0 -5 0", "4 -5 0"), seen);
  }

  /** A pedestal type whose one slot takes an item. */
  FurnitureType type() {
    var slot = mock(net.tfminecraft.interactiblefurniture.furniture.SlotDefinition.class);
    when(slot.getId()).thenReturn("item");
    FurnitureType type = FurnitureLoader.getMap().get("pedestal");
    when(type.getSlots()).thenReturn(Map.of("item", slot));
    return type;
  }

  /** A pedestal in its barrier block at this spot, which the altar does not know by itself. */
  Furniture stands(int x, int y, int z, ItemStack item) {
    var active = item != null ? showing(item, null) : null;
    Block block = fx.world.getBlockAt(x, y, z);
    block.setType(Material.BARRIER);
    Location floor = block.getRelative(BlockFace.DOWN).getLocation();
    UUID id = fx.world.spawn(block.getLocation(), ItemDisplay.class).getUniqueId();
    Furniture furniture = spy(new Furniture("pedestal", block.getLocation(), id, floor, BlockFace.UP));
    furniture.addBarrierBlock(block);
    doReturn(FurnitureLoader.getMap().get("pedestal")).when(furniture).getType();
    doReturn(java.util.Optional.ofNullable(active)).when(furniture).getActiveSlot("item");
    doReturn(mock(net.tfminecraft.interactiblefurniture.furniture.PlacedSlot.class))
        .when(furniture).getOrCreatePlacedSlot("item");
    placed.put(id, furniture);
    return furniture;
  }

  String id(Furniture furniture) {
    return furniture.getEntityId().toString();
  }

  /** From here on new pedestals can hold an item, and those taken away are gone. */
  Map<Furniture, ItemStack> live() {
    Map<Furniture, ItemStack> held = new HashMap<>();
    placement.when(() -> FurniturePlacementHandler.spawnDisplayEntity(any(), any(), anyFloat(), any()))
        .thenAnswer(i -> fx.world.spawn(i.getArgument(1, Location.class), ItemDisplay.class));
    interaction.when(() -> InteractionHandler.spawnInteraction(any())).thenAnswer(i -> {
      Furniture plain = i.getArgument(0);
      if (plain == null) {
        return null;
      }
      Furniture furniture = spy(plain);
      var slot = mock(net.tfminecraft.interactiblefurniture.furniture.PlacedSlot.class);
      doAnswer(set -> held.put(furniture, set.getArgument(1))).when(slot).spawnDisplayStand(any(), any(), any(), any());
      when(slot.getCurrentItem()).thenAnswer(get -> held.get(furniture));
      doReturn(FurnitureLoader.getMap().get("pedestal")).when(furniture).getType();
      doReturn(slot).when(furniture).getOrCreatePlacedSlot("item");
      doAnswer(get -> held.containsKey(furniture) ? java.util.Optional.of(slot) : java.util.Optional.empty())
          .when(furniture).getActiveSlot("item");
      placed.put(plain.getEntityId(), furniture);
      return null;
    });
    when(manager.removePlugin(any())).thenAnswer(i ->
        placed.remove(i.getArgument(0, Furniture.class).getEntityId()) != null);
    return held;
  }

  List<ItemStack> dropped() {
    return fx.world.getEntitiesByClass(org.bukkit.entity.Item.class).stream()
        .map(org.bukkit.entity.Item::getItemStack).toList();
  }

  @Test
  void aRebuildSetsOutTheNewOnesFirstAndHandsOverWhatStoodOnTheOld() {
    type();
    Map<Furniture, ItemStack> held = live();
    ItemStack gem = new ItemStack(Material.DIAMOND, 3);
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", fx.room(0, 10, 0), 90f, 1L);
    BloodAltars.add(altar);
    Furniture filled = stands(4, 10, 0, gem);
    Furniture bare = stands(-4, 10, 0, null);
    Furniture other = stands(3, 10, 3, new ItemStack(Material.EMERALD));
    // The last has been gone for long.
    altar.getPedestals().addAll(List.of(id(filled), id(bare), id(other), UUID.randomUUID().toString()));

    assertEquals(AltarRoom.Verdict.OK, AltarService.rebuild(altar, RoomTemplate.style(null)).verdict());
    assertEquals(BlockFace.EAST, altar.getGate());
    assertEquals(8, altar.getPedestals().size());
    assertEquals(8, placed.size(), "the old ones are gone");
    assertEquals(java.util.Set.of(gem, new ItemStack(Material.EMERALD)), java.util.Set.copyOf(held.values()));
    assertTrue(dropped().isEmpty());
    assertTrue(AltarPedestals.leftovers().isEmpty());
    assertEquals(Material.AIR, fx.world.getBlockAt(4, 10, 0).getType());
    var order = org.mockito.Mockito.inOrder(filled, manager);
    order.verify(manager, times(8)).persistFurniture(any());
    order.verify(filled).removeActiveSlot("item");
    order.verify(manager).persistFurniture(any());
    order.verify(manager).removePlugin(filled);

    // Where they already belong they stay as they are, with what stands on them.
    List<String> before = List.copyOf(altar.getPedestals());
    for (String each : before) {
      Furniture furniture = placed.get(UUID.fromString(each));
      Block block = furniture.getOriginBlockLocation().orElseThrow().getBlock().getRelative(BlockFace.UP);
      block.setType(Material.BARRIER);
      furniture.addBarrierBlock(block);
    }
    assertEquals(AltarRoom.Verdict.OK, AltarService.rebuild(altar, RoomTemplate.style(null)).verdict());
    assertEquals(before, altar.getPedestals());
    assertEquals(2, held.size());
    assertEquals(Material.BARRIER, fx.world.getBlockAt(4, 10, 5).getType());
    // A barrier that is not theirs is never touched, nor something else put where one of theirs was.
    Block above = fx.world.getBlockAt(4, 11, 5);
    above.setType(Material.BARRIER);
    AltarRoom.Plan refused = AltarService.rebuild(altar, RoomTemplate.style(null));
    assertEquals(AltarRoom.Verdict.FIXTURE, refused.verdict());
    assertEquals(above, refused.cause());
    above.setType(Material.AIR);
    Furniture astray = stands(1, 10, 1, null);
    altar.getPedestals().add(id(astray));
    fx.world.getBlockAt(1, 10, 1).setType(Material.CHEST);
    assertEquals(AltarRoom.Verdict.FIXTURE, AltarService.rebuild(altar, RoomTemplate.style(null)).verdict());
    assertEquals(Material.CHEST, fx.world.getBlockAt(1, 10, 1).getType());
  }

  @Test
  void whatFindsNoPlaceOrFailsIsLeftBeforeTheAltar() {
    type();
    ItemStack gem = new ItemStack(Material.DIAMOND);
    BloodAltar altar = BloodAltar.create("a", "o", fx.pocket(0, 10, 0), 0f, 1L);
    altar.setGate(BlockFace.EAST);
    Furniture first = stands(4, 10, 0, gem);
    Furniture empty = stands(-4, 10, 0, null);
    doReturn(java.util.Optional.of(showing(null, null))).when(empty).getActiveSlot("item");
    Furniture odd = stands(0, 10, 4, null);
    doReturn(null).when(odd).getType();
    when(manager.removePlugin(first)).thenReturn(true);
    // In solid rock no new one is set out. One that will not go stays the altar's.
    AltarPedestals.renew(altar, altar.block(), List.of(first, empty, odd));
    assertEquals(List.of(gem), dropped());
    assertEquals(List.of(id(empty), id(odd)), altar.getPedestals());

    // A failure while one is handed over loses nothing either.
    Furniture ready = stands(4, 10, 5, null);
    doThrow(new IllegalStateException("save")).when(manager).persistFurniture(ready);
    assertThrows(IllegalStateException.class,
        () -> AltarPedestals.renew(altar, altar.block(), List.of(first, ready)));
    assertEquals(List.of(gem, gem), dropped());
    assertTrue(altar.getPedestals().contains(id(first)), "still known, so the next rebuild takes it away");
  }

  @Test
  void furnitureItDoesNotKnowOrThatHoldsOnToAPedestalIsLeftAlone() {
    type();
    live();
    BloodAltar altar = BloodAltar.create("a", "o", fx.room(0, 10, 0), 90f, 1L);
    BloodAltars.add(altar);
    Furniture known = stands(4, 10, 0, null);
    altar.getPedestals().addAll(List.of(id(known), UUID.randomUUID().toString()));
    // Somebody's own, or one of its own under a new id: nobody can tell.
    Furniture stranger = stands(-4, 10, 0, new ItemStack(Material.DIAMOND));
    assertEquals(List.of(known), AltarPedestals.standing(altar));
    AltarRoom.Plan refused = AltarService.rebuild(altar, RoomTemplate.style(null));
    assertEquals(AltarRoom.Verdict.FIXTURE, refused.verdict());
    assertEquals(fx.world.getBlockAt(-4, 10, 0), refused.cause());
    assertEquals(2, altar.getPedestals().size());
    placed.remove(stranger.getEntityId());
    fx.world.getBlockAt(-4, 10, 0).setType(Material.AIR);
    // A piece set on the pedestal, or in its barrier block, would go along with it.
    Block shared = fx.world.getBlockAt(4, 10, 0);
    Furniture lamp = new Furniture("lamp", shared.getLocation(), UUID.randomUUID(), shared.getLocation(), BlockFace.UP);
    placed.put(lamp.getEntityId(), lamp);
    assertEquals(shared, AltarService.rebuild(altar, RoomTemplate.style(null)).cause());
    lamp.setOriginBlock(shared.getRelative(0, -1, 1).getLocation(), BlockFace.UP);
    lamp.addBarrierBlock(shared);
    assertEquals(shared, AltarService.rebuild(altar, RoomTemplate.style(null)).cause());
    // Also when something that could make way has taken the barrier's place.
    shared.setType(Material.STONE);
    assertEquals(shared, AltarService.rebuild(altar, RoomTemplate.style(null)).cause());
    assertEquals(Material.STONE, shared.getType());
    placed.remove(lamp.getEntityId());
    assertEquals(AltarRoom.Verdict.OK, AltarService.rebuild(altar, RoomTemplate.style(null)).verdict());
    assertEquals(8, altar.getPedestals().size());

    when(plugin.getFurnitureManager()).thenReturn(null);
    assertNull(AltarPedestals.standing(altar));
    assertNull(AltarService.rebuild(altar, RoomTemplate.style(null)));
    altar.getPedestals().clear();
    assertTrue(AltarPedestals.standing(altar).isEmpty());
  }

  @Test
  void withItsChunksUnloadedNothingIsRebuilt() {
    BloodAltar altar = BloodAltar.create("a", "o", fx.room(0, 10, 0), 90f, 1L);
    BloodAltars.add(altar);
    fx.world.unloadChunk(-1, 0);
    assertFalse(AltarRoom.loaded(altar.block()));
    assertNull(AltarService.rebuild(altar, RoomTemplate.style(null)));
    fx.world.loadChunk(-1, 0);
    assertTrue(AltarRoom.loaded(altar.block()));
  }

  @Test
  void whatStandsOnThemNeverChargesFromTheChamber() {
    BloodAltar altar = BloodAltar.create("a", "o", fx.pocket(0, 10, 0), 0f, 1L);
    Furniture bound = new Furniture("pedestal", new Location(fx.world, 5, 10, 4), UUID.randomUUID());
    assertFalse(net.tfminecraft.magic.meditation.MeditationCircle.containing(bound));
    altar.getPedestals().add(bound.getEntityId().toString());
    BloodAltars.add(altar);
    assertTrue(net.tfminecraft.magic.meditation.MeditationCircle.containing(bound));
  }

  @Test
  void theAltarFindsTheArtefactsOnItsPedestalsAndRestylesThem() {
    BloodFixture.loadBundled(fx.logger);
    BloodRecord record = BloodRecords.getOrCreate(BloodFixture.id("mage"), "o");
    record.setStage(BloodStage.FINAL);
    record.setPath(BloodPath.DEVOTEE);
    var slot = mock(net.tfminecraft.interactiblefurniture.furniture.SlotDefinition.class);
    when(slot.getId()).thenReturn("item");
    FurnitureType type = mock(FurnitureType.class);
    when(type.getSlots()).thenReturn(Map.of("item", slot));
    BloodAltar altar = BloodAltar.create("a", "o", fx.pocket(0, 10, 0), 0f, 1L);
    altar.getPedestals().add(UUID.randomUUID().toString());
    pedestal(altar, null, true, null);
    pedestal(altar, type, true, null);
    pedestal(altar, type, true, showing(new ItemStack(Material.STONE), null));
    var held = showing(BloodArtefacts.create(record, "devotee:0"), null);
    Furniture holding = pedestal(altar, type, true, held);
    ItemDisplay stand = fx.world.spawn(new Location(fx.world, 0, 10, 0), ItemDisplay.class);
    stand.setItemStack(BloodArtefacts.create(record, "devotee:1"));
    var standing = showing(null, stand.getUniqueId());
    pedestal(altar, type, true, standing);
    Furniture nowhere = pedestal(altar, type, true, showing(BloodArtefacts.create(record, "devotee:2"), null));
    when(nowhere.getLoc()).thenReturn(null);

    List<AltarPedestals.Shown> found = AltarPedestals.artefacts(altar);
    assertEquals(List.of("devotee:0", "devotee:1"), found.stream().map(each -> BloodArtefacts.id(each.item())).toList());
    assertEquals(11.8, found.get(0).point().getY(), 1e-9);
    AltarPedestals.restyle(altar, item -> {
      item.setAmount(2);
      return item;
    });
    verify(held).setCurrentItem(argThat(item -> item.getAmount() == 2));
    verify(standing).setCurrentItem(any());
    verify(manager).persistFurniture(holding);
    when(plugin.getFurnitureManager()).thenReturn(null);
    assertTrue(AltarPedestals.artefacts(altar).isEmpty());
    AltarPedestals.restyle(altar, item -> item);
  }

  @Test
  void withoutThePedestalTypeOrFurniturePluginNothingIsPlaced() {
    Block center = fx.pocket(0, 10, 0);
    BloodAltar altar = BloodAltar.create("a", "o", center, 0f, 1L);
    when(plugin.getFurnitureManager()).thenReturn(null);
    assertEquals(0, AltarPedestals.place(altar, center));
    altar.getPedestals().add(UUID.randomUUID().toString());
    AltarPedestals.remove(altar);
    assertTrue(altar.getPedestals().isEmpty());
    bridge.when(InteractibleFurniture::getInstance).thenReturn(null);
    assertEquals(0, AltarPedestals.place(altar, center));
    altar.getPedestals().add("x");
    AltarPedestals.remove(altar);
    assertTrue(altar.getPedestals().isEmpty());
    fx.server.getPluginManager().disablePlugin(ifPlugin);
    assertNull(AltarPedestals.manager());
    FurnitureLoader.getMap().remove("pedestal");
    assertEquals(0, AltarPedestals.place(altar, center));
  }
}
