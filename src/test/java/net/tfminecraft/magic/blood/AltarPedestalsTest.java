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
    assertTrue(AltarPedestals.spot(altar, fx.world.getBlockAt(-5, 10, 2)));
    assertTrue(AltarPedestals.spot(altar, fx.world.getBlockAt(3, 10, 3)), "where they stood without a chamber");
    assertFalse(AltarPedestals.spot(altar, fx.world.getBlockAt(-5, 10, 0)));
    assertFalse(AltarPedestals.spot(altar, fx.world.getBlockAt(4, 10, 1)));
    assertFalse(AltarPedestals.spot(altar, fx.world.getBlockAt(5, 10, 0)));
  }

  @Test
  void whatStandsOnThemIsKeptWhileTheyAreSetOutAnew() {
    var slot = mock(net.tfminecraft.interactiblefurniture.furniture.SlotDefinition.class);
    when(slot.getId()).thenReturn("item");
    FurnitureType type = mock(FurnitureType.class);
    when(type.getSlots()).thenReturn(Map.of("item", slot));
    BloodAltar altar = BloodAltar.create("a", "o", fx.pocket(0, 10, 0), 0f, 1L);
    altar.getPedestals().add(UUID.randomUUID().toString());
    pedestal(altar, null, true, null);
    pedestal(altar, type, true, null);
    pedestal(altar, type, true, showing(null, null));
    Furniture first = pedestal(altar, type, true, showing(new ItemStack(Material.DIAMOND, 3), null));
    Furniture second = pedestal(altar, type, true, showing(new ItemStack(Material.EMERALD), null));

    List<ItemStack> kept = AltarPedestals.lift(altar);
    assertEquals(List.of(new ItemStack(Material.DIAMOND, 3), new ItemStack(Material.EMERALD)), kept);
    // Taken off before the pedestal goes, so nothing drops as well.
    var order = org.mockito.Mockito.inOrder(first, second, manager);
    order.verify(first).removeActiveSlot("item");
    order.verify(second).removeActiveSlot("item");
    order.verify(manager).removePlugin(first);
    order.verify(manager).removePlugin(second);
    assertTrue(altar.getPedestals().isEmpty());

    // One free pedestal: the first goes on it, the other is left before the altar.
    Furniture free = pedestal(altar, type, true, null);
    when(free.getActiveSlot("item")).thenReturn(java.util.Optional.empty())
        .thenReturn(java.util.Optional.of(showing(kept.get(0), null)));
    AltarPedestals.putBack(altar, kept);
    verify(free.getOrCreatePlacedSlot("item")).spawnDisplayStand(any(), eq(kept.get(0)), any(), isNull());
    var dropped = fx.world.getEntitiesByClass(org.bukkit.entity.Item.class);
    assertEquals(List.of(kept.get(1)), dropped.stream().map(org.bukkit.entity.Item::getItemStack).toList());

    when(plugin.getFurnitureManager()).thenReturn(null);
    assertTrue(AltarPedestals.lift(altar).isEmpty());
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
