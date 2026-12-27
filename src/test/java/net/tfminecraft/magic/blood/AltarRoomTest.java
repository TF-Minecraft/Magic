package net.tfminecraft.magic.blood;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class AltarRoomTest {
  @TempDir Path temp;
  BloodFixture fx;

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

  Material at(int x, int y, int z) {
    return fx.world.getBlockAt(x, y, z).getType();
  }

  /** The chamber drawn from above at this height, north up: one letter per block. */
  String drawn(int y) {
    StringBuilder out = new StringBuilder();
    for (int z = -6; z <= 8; z++) {
      for (int x = -6; x <= 6; x++) {
        Material type = at(x, y, z);
        out.append(switch (type) {
          case AIR -> '.';
          case STONE -> ' ';
          case DEEPSLATE_TILES, CRACKED_DEEPSLATE_TILES -> 't';
          case DEEPSLATE_BRICKS, CRACKED_DEEPSLATE_BRICKS -> '#';
          case POLISHED_BLACKSTONE -> 'o';
          case POLISHED_DEEPSLATE -> '=';
          case POLISHED_BASALT -> 'I';
          case CHISELED_DEEPSLATE -> 'X';
          case DEEPSLATE_BRICK_STAIRS -> 'v';
          case RED_CANDLE -> 'c';
          case LIGHT -> '*';
          default -> '?';
        });
      }
      out.append('\n');
    }
    return out.toString();
  }

  @Test
  void inBareRockTheWholeChamberIsBuiltWithItsGateBehindTheMage() {
    Block target = fx.pocket(0, 10, 0);
    fx.world.loadChunk(-1, -1);
    fx.world.loadChunk(-1, 0);
    fx.world.loadChunk(0, -1);
    assertEquals(9, AltarRoom.size());
    AltarRoom.Plan plan = AltarRoom.plan(target, BlockFace.SOUTH);
    assertEquals(AltarRoom.Verdict.OK, plan.verdict());
    assertEquals(BlockFace.SOUTH, plan.gate());
    plan.apply();
    // The floor: tiles, a ring around the altar, a slab of it under the altar and a sill for each pedestal.
    for (Block ring : List.of(fx.world.getBlockAt(3, 9, 0), fx.world.getBlockAt(3, 9, 3), fx.world.getBlockAt(-3, 9, 2), fx.world.getBlockAt(1, 9, -1),
        fx.world.getBlockAt(2, 9, 5), fx.world.getBlockAt(5, 9, 4), fx.world.getBlockAt(-2, 9, -5))) {
      assertEquals(Material.POLISHED_BLACKSTONE, ring.getType(), ring.toString());
    }
    assertEquals(Material.STONE, at(5, 9, 2), "under a candle's base nothing changes");
    assertTrue(at(2, 9, 2).name().endsWith("DEEPSLATE_TILES"));
    assertTrue(at(4, 9, 4).name().endsWith("DEEPSLATE_TILES"));
    // Eight bays for pedestals and seven for candles in turn along the closed walls, all with laid backs.
    assertEquals(String.join("\n",
        "    #   #    ",
        " X=X.X=X.X=X ",
        "#...........#",
        " X.........X ",
        " =.........= ",
        " X.........X ",
        "#...........#",
        " X.........X ",
        " =.........= ",
        " X.........X ",
        "#...........#",
        " X=X.....X=X ",
        "    .....    ",
        "    .....    ",
        "    .....    ", ""), drawn(10));
    assertEquals(String.join("\n",
        "  # # # # #  ",
        " IcI.IcI.IcI ",
        "#...........#",
        " I.........I ",
        "#c.........c#",
        " I.........I ",
        "#.....*.....#",
        " I.........I ",
        "#c.........c#",
        " I.........I ",
        "#...........#",
        " I#I.....I#I ",
        "    .....    ",
        "    .....    ",
        "    .....    ", ""), drawn(11));
    assertEquals(String.join("\n",
        "             ",
        " ttttttttttt ",
        " t.........t ",
        " t.........t ",
        " t.........t ",
        " t.........t ",
        " t.........t ",
        " t.........t ",
        " t.........t ",
        " t.........t ",
        " t.........t ",
        " tttv...vttt ",
        "    .....    ",
        "    .....    ",
        "    .....    ", ""), drawn(13));
    assertEquals(String.join("\n",
        "             ",
        "             ",
        "  #########  ",
        "  #vvvvvvv#  ",
        "  #v.....v#  ",
        "  #v.....v#  ",
        "  #v.....v#  ",
        "  #v.....v#  ",
        "  #v.....v#  ",
        "  #vvvvvvv#  ",
        "  #########  ",
        "    ttttt    ",
        "             ",
        "             ",
        "             ", ""), drawn(14));
    assertEquals(Material.CHISELED_DEEPSLATE, at(0, 15, 0));
    assertTrue(at(3, 15, 3).name().endsWith("DEEPSLATE_BRICKS"));
    assertEquals(Material.STONE, at(4, 15, 0));
    // Stairs hang from the ceiling with their backs outward; the candles wait unlit.
    assertEquals("minecraft:deepslate_brick_stairs[facing=west,half=top,shape=straight,waterlogged=false]",
        sorted(fx.world.getBlockAt(-3, 14, 0)));
    for (var stair : java.util.Map.of(fx.world.getBlockAt(3, 14, 1), BlockFace.EAST, fx.world.getBlockAt(1, 14, -3),
        BlockFace.NORTH, fx.world.getBlockAt(1, 14, 3), BlockFace.SOUTH, fx.world.getBlockAt(2, 13, 5), BlockFace.EAST,
        fx.world.getBlockAt(-2, 13, 5), BlockFace.WEST).entrySet()) {
      assertEquals(stair.getValue(),
          ((org.bukkit.block.data.type.Stairs) stair.getKey().getBlockData()).getFacing(), stair.getKey().toString());
    }
    for (int side : List.of(-1, 1)) {
      // The gate is south: the ceiling's stairs turn its corners.
      assertEquals(org.bukkit.block.data.type.Stairs.Shape.valueOf(side > 0 ? "INNER_LEFT" : "INNER_RIGHT"),
          ((org.bukkit.block.data.type.Stairs) fx.world.getBlockAt(3 * side, 14, 3).getBlockData()).getShape());
      assertEquals(org.bukkit.block.data.type.Stairs.Shape.valueOf(side > 0 ? "INNER_RIGHT" : "INNER_LEFT"),
          ((org.bukkit.block.data.type.Stairs) fx.world.getBlockAt(3 * side, 14, -3).getBlockData()).getShape());
    }
    // Worn blocks lie alike on both sides of the way in.
    for (int x = 1; x <= 5; x++) {
      for (int z = -5; z <= 5; z++) {
        for (int y = 9; y <= 15; y++) {
          assertEquals(at(x, y, z), at(-x, y, z), x + " " + y + " " + z);
        }
      }
    }
    var candle = (org.bukkit.block.data.type.Candle) fx.world.getBlockAt(5, 11, 2).getBlockData();
    assertEquals(1, candle.getCandles());
    assertFalse(candle.isLit());
    assertEquals(14, ((org.bukkit.block.data.Levelled) fx.world.getBlockAt(0, 11, 0).getBlockData()).getLevel());
  }

  private static String sorted(Block block) {
    String raw = block.getBlockData().getAsString();
    int open = raw.indexOf('[');
    String[] parts = raw.substring(open + 1, raw.length() - 1).split(",");
    java.util.Arrays.sort(parts);
    return raw.substring(0, open) + "[" + String.join(",", parts) + "]";
  }

  @Test
  void theGateTakesTheBiggestWayInAndEveryOtherOpeningIsClosed() {
    Block target = fx.room(0, 10, 0);
    // The fixture's narrow doorway is on the east; a wider one runs further out in the north.
    fx.open(3, 10, -9, 4, 11, -5);
    fx.world.getBlockAt(4, 9, -7).setType(Material.AIR);
    // A hole behind a niche in the west.
    fx.open(-6, 11, 2, -6, 11, 2);
    // Open at the feet only: no way in.
    fx.open(-1, 10, 5, 1, 10, 9);
    AltarRoom.Plan plan = AltarRoom.plan(target, BlockFace.SOUTH);
    assertEquals(BlockFace.NORTH, plan.gate());
    plan.apply();
    assertEquals(Material.POLISHED_BASALT, at(5, 11, 1));
    assertEquals(Material.RED_CANDLE, at(5, 11, 2));
    assertTrue(at(-6, 11, 2).name().endsWith("DEEPSLATE_BRICKS"));
    assertTrue(at(-6, 12, 2).name().endsWith("DEEPSLATE_BRICKS"), "no rock shows at the back of a bay");
    assertEquals(Material.STONE, at(-6, 13, 2));
    // The passage behind the gate reaches along the wall to where the old way in arrives.
    assertEquals(Material.AIR, at(4, 13, -6));
    assertEquals(Material.AIR, at(-2, 10, -8));
    assertEquals(Material.STONE, at(-3, 10, -8));
    assertEquals(Material.STONE, at(-2, 10, -9));
    assertTrue(at(4, 9, -7).name().endsWith("DEEPSLATE_TILES"));
    assertEquals(Material.STONE, at(3, 9, -7));

    // Equal ways in: the widest, and between equals the one behind the mage.
    Block hall = fx.pocket(40, 10, 0);
    fx.open(28, 10, -12, 52, 16, 12);
    assertEquals(BlockFace.WEST, AltarRoom.plan(hall, BlockFace.WEST).gate());
    fx.world.getBlockAt(33, 10, 0).setType(Material.STONE);
    assertEquals(BlockFace.NORTH, AltarRoom.plan(hall, BlockFace.WEST).gate());
  }

  @Test
  void whatWillNotMoveRefusesTheChamber() throws Exception {
    config("placement:\n  min_cover: 2\n  cover_scan_height: 4\n");
    Block target = fx.room(0, 10, 0);
    assertEquals(AltarRoom.Verdict.OK, AltarRoom.plan(target, BlockFace.EAST).verdict());
    for (var stubborn : java.util.Map.of(Material.WATER, AltarRoom.Verdict.LIQUID, Material.CHEST,
        AltarRoom.Verdict.FIXTURE, Material.BEDROCK, AltarRoom.Verdict.BEDROCK, Material.OAK_DOOR,
        AltarRoom.Verdict.FIXTURE, Material.OAK_FENCE_GATE, AltarRoom.Verdict.FIXTURE, Material.OAK_TRAPDOOR,
        AltarRoom.Verdict.FIXTURE, Material.BARRIER, AltarRoom.Verdict.FIXTURE).entrySet()) {
      Block inTheWay = fx.world.getBlockAt(2, 11, 2);
      inTheWay.setType(stubborn.getKey());
      AltarRoom.Plan plan = AltarRoom.plan(target, BlockFace.EAST);
      assertEquals(stubborn.getValue(), plan.verdict(), stubborn.getKey().name());
      assertEquals(inTheWay, plan.cause());
      assertNull(plan.gate());
    }
    fx.world.getBlockAt(2, 11, 2).setType(Material.LIGHT);
    assertEquals(AltarRoom.Verdict.OK, AltarRoom.plan(target, BlockFace.EAST).verdict(), "an unseen light is nothing");
    fx.world.getBlockAt(2, 11, 2).setType(Material.AIR);
    // Bedrock where stone belongs anyway may stay.
    fx.world.getBlockAt(-3, 9, 1).setType(Material.BEDROCK);
    AltarRoom.Plan rocky = AltarRoom.plan(target, BlockFace.EAST);
    assertEquals(AltarRoom.Verdict.OK, rocky.verdict());
    assertFalse(rocky.lay().containsKey(fx.world.getBlockAt(-3, 9, 1)));
    fx.world.getBlockAt(-3, 9, 1).setType(Material.LAVA);
    assertEquals(AltarRoom.Verdict.LIQUID, AltarRoom.plan(target, BlockFace.EAST).verdict());
    fx.world.getBlockAt(-3, 9, 1).setType(Material.STONE);
    // Water beside rock the passage would be cut through; beside the closed walls it may lie.
    fx.world.getBlockAt(9, 10, 1).setType(Material.WATER);
    assertEquals(AltarRoom.Verdict.LIQUID, AltarRoom.plan(target, BlockFace.EAST).verdict());
    fx.world.getBlockAt(9, 10, 1).setType(Material.STONE);
    fx.world.getBlockAt(-6, 10, 1).setType(Material.WATER);
    assertEquals(AltarRoom.Verdict.OK, AltarRoom.plan(target, BlockFace.EAST).verdict());

    AltarRegions.setQuery(location -> location.getBlockX() == 8 ? List.of("claim") : List.of());
    assertEquals(AltarRoom.Verdict.REGION, AltarRoom.plan(target, BlockFace.EAST).verdict());
    // One that begins above the floor counts too, but not over the ceiling.
    AltarRegions.setQuery(location -> location.getBlockY() >= 13 ? List.of("claim") : List.of());
    assertEquals(AltarRoom.Verdict.REGION, AltarRoom.plan(target, BlockFace.EAST).verdict());
    AltarRegions.setQuery(location -> location.getBlockY() >= 16 ? List.of("claim") : List.of());
    assertEquals(AltarRoom.Verdict.OK, AltarRoom.plan(target, BlockFace.EAST).verdict());
    AltarRegions.setQuery(location -> List.of());

    // A narrow shaft down into the room is closed again, a wide one opens the rock.
    fx.open(-4, 14, 3, -4, 24, 3);
    AltarRoom.Plan shaft = AltarRoom.plan(target, BlockFace.EAST);
    assertEquals(AltarRoom.Verdict.OK, shaft.verdict());
    assertTrue(shaft.lay().containsKey(fx.world.getBlockAt(-4, 14, 3)));
    fx.open(-4, 14, -4, -3, 24, 4);
    assertEquals(AltarRoom.Verdict.SHALLOW, AltarRoom.plan(target, BlockFace.EAST).verdict());
    config("placement:\n  require_underground: false\n  room:\n    design:\n      altar_light: 0\n");
    AltarRoom.Plan dark = AltarRoom.plan(target, BlockFace.EAST);
    assertEquals(AltarRoom.Verdict.OK, dark.verdict());
    assertNull(dark.glow());
    config("placement:\n  room:\n    enabled: false\n");
    AltarRoom.Plan off = AltarRoom.plan(target, BlockFace.EAST);
    assertEquals(AltarRoom.Verdict.OK, off.verdict());
    assertNull(off.gate());
    off.apply();
    off.settle(target, null);
    assertEquals(4, AltarRoom.corners(target, null).size());
  }

  @Test
  void anotherAltarsGroundRefusesTheChamber() {
    Block target = fx.room(0, 10, 0);
    BloodAltar near = BloodAltar.create("near", "o", fx.pocket(1, 10, -2), 0f, 1L);
    BloodAltars.add(near);
    assertEquals(AltarRoom.Verdict.ALTAR, AltarRoom.plan(target, BlockFace.EAST).verdict());
    BloodAltars.remove(near);
    BloodAltar beside = BloodAltar.create("beside", "o", fx.pocket(-13, 10, 0), 0f, 1L);
    BloodAltars.add(beside);
    assertEquals(AltarRoom.Verdict.ALTAR, AltarRoom.plan(target, BlockFace.EAST).verdict(), "its locked rock");
    BloodAltars.remove(beside);
    BloodAltar far = BloodAltar.create("far", "o", fx.pocket(40, 10, 40), 0f, 1L);
    far.getCorrupted().add(new BloodAltar.CorruptedBlock(0, 14, 4, "minecraft:stone", "NETHERRACK"));
    BloodAltars.add(far);
    assertEquals(AltarRoom.Verdict.OK, AltarRoom.plan(target, BlockFace.EAST).verdict());
    fx.world.getBlockAt(0, 14, 4).setType(Material.NETHERRACK);
    assertEquals(AltarRoom.Verdict.ALTAR, AltarRoom.plan(target, BlockFace.EAST).verdict());
  }

  @Test
  void whoeverStandsWhereItClosesIsSetDownBeforeTheAltar() {
    Block target = fx.room(0, 10, 0);
    PlayerMock mage = fx.player("mage");
    AltarRoom.Plan plan = AltarRoom.plan(target, BlockFace.EAST);
    // Outside its open part, the mage is brought in; inside, left where they are.
    mage.teleport(new org.bukkit.Location(fx.world, 5.5, 14, 0.5, 30f, 10f));
    PlayerMock friend = fx.server.addPlayer("Friend");
    friend.teleport(new org.bukkit.Location(fx.world, 0.5, 15.5, 4.5));
    PlayerMock buried = fx.server.addPlayer("Buried");
    buried.teleport(new org.bukkit.Location(fx.world, 5.5, 10, -2.5));
    PlayerMock ducked = fx.server.addPlayer("Ducked");
    ducked.teleport(new org.bukkit.Location(fx.world, 0.5, 13, 3.5));
    PlayerMock next = fx.server.addPlayer("Next");
    next.teleport(new org.bukkit.Location(fx.world, 0.5, 10, 6.6));
    assertTrue(plan.lay().containsKey(next.getLocation().getBlock()), "the outermost layer");
    var item = fx.world.dropItem(new org.bukkit.Location(fx.world, 5.5, 10, 1.5), new org.bukkit.inventory.ItemStack(Material.STONE));
    plan.apply();
    plan.settle(target, mage);
    assertEquals(new org.bukkit.Location(fx.world, 2.5, 10, 0.5, 30f, 10f), mage.getLocation());
    assertEquals(4.5, friend.getLocation().getZ(), "above the rock, not in it");
    assertEquals(2.5, buried.getLocation().getX());
    assertEquals(2.5, next.getLocation().getX());
    assertEquals(2.5, ducked.getLocation().getX(), "their head was in the ceiling");
    assertEquals(5.5, item.getLocation().getX());
    mage.teleport(new org.bukkit.Location(fx.world, 4.5, 15, 0.5));
    plan.settle(target, mage);
    assertEquals(2.5, mage.getLocation().getX(), "above the ceiling, shut out");
    mage.teleport(new org.bukkit.Location(fx.world, -2.5, 10, 1.5));
    plan.settle(target, mage);
    assertEquals(-2.5, mage.getLocation().getX());
  }

  @Test
  void theNichesLightOneForEachKindGiven() {
    PlayerMock player = fx.player("mage");
    BloodRecord record = fx.record("mage", BloodStage.ANIMAL);
    Block target = fx.room(0, 10, 0);
    assertEquals("blood.altar.placed",
        AltarService.place(player, BloodItems.create(BloodItemKind.ALTAR, BloodFixture.id("mage")), target));
    BloodAltar altar = BloodAltars.at(target);
    assertEquals(BlockFace.EAST, altar.getGate());
    assertEquals(0, lit());
    record.addSpecies("cow");
    record.addSpecies("pig");
    AltarService.refresh(altar);
    assertEquals(2, lit());
    var niches = ChamberShape.niches(new ChamberShape.Frame(target, BlockFace.EAST));
    assertEquals(fx.world.getBlockAt(-5, 11, 0), niches.get(0), "the first across from the gate");
    // Three unlit ones, as laid before, become one.
    var three = (org.bukkit.block.data.type.Candle) niches.get(6).getBlockData();
    three.setCandles(3);
    niches.get(6).setBlockData(three);
    AltarService.refresh(altar);
    assertEquals(4, ((org.bukkit.block.data.type.Candle) niches.get(0).getBlockData()).getCandles());
    assertEquals(1, ((org.bukkit.block.data.type.Candle) niches.get(6).getBlockData()).getCandles());
    assertEquals(-90f, altar.getYaw(), "square to its gate");
    assertEquals("plain", altar.getStyle());
    assertEquals(7, ChamberShape.niches(new ChamberShape.Frame(target, BlockFace.EAST)).stream()
        .filter(block -> block.getType() == Material.RED_CANDLE).count());
    assertEquals(0, AltarService.candles(null));
    record.setStage(BloodStage.HUNT);
    Block broken = ChamberShape.niches(new ChamberShape.Frame(target, BlockFace.EAST)).get(3);
    broken.setType(Material.STONE);
    AltarService.refresh(altar);
    assertEquals(6, lit(), "all that are left");
    // A niche in a chunk that loads after the altar's own catches up then.
    AltarRoom.light(altar, 0);
    assertEquals(0, lit());
    new BloodListener().onEntitiesLoad(new org.bukkit.event.world.EntitiesLoadEvent(fx.world.getChunkAt(-1, -1), List.of()));
    assertEquals(6, lit());
    fx.world.unloadChunk(-1, -1);
    record.setStage(BloodStage.ANIMAL);
    AltarRoom.light(altar, 0);
    altar.setGate(null);
    AltarRoom.light(altar, 7);
    BloodAltar lost = BloodAltar.create("x", "o", new org.mockbukkit.mockbukkit.world.WorldMock().getBlockAt(0, 10, 0), 0f, 1L);
    AltarRoom.light(lost, 7);
    assertTrue(lit() < 7);
  }

  int lit() {
    int count = 0;
    for (int x = -5; x <= 5; x++) {
      for (int z = -5; z <= 5; z++) {
        if (fx.world.getBlockAt(x, 11, z).getBlockData() instanceof org.bukkit.block.data.type.Candle candle && candle.isLit()) {
          count++;
        }
      }
    }
    return count;
  }

  @Test
  void aRebuiltAltarKeepsItsProgressAndTakesTheNewChamber() throws Exception {
    PlayerMock player = fx.player("mage");
    BloodRecord record = fx.record("mage", BloodStage.ANIMAL);
    record.addSpecies("cow");
    Block target = fx.room(0, 10, 0);
    target.setType(Material.BARRIER);
    // As placed before chambers had a gate: a box three high with pedestals, some of it turned.
    BloodAltar altar = BloodAltar.create(BloodFixture.id("mage"), "o", target, 90f, 1L);
    Block turned = fx.world.getBlockAt(1, 9, 0);
    turned.setType(Material.REDSTONE_ORE);
    altar.getCorrupted().add(new BloodAltar.CorruptedBlock(1, 9, 0, "minecraft:stone", "REDSTONE_ORE"));
    BloodAltars.add(altar);
    assertNull(altar.getGate());

    Block chest = fx.world.getBlockAt(2, 10, 3);
    chest.setType(Material.CHEST);
    AltarRoom.Plan refused = AltarService.rebuild(altar, RoomTemplate.style(null));
    assertEquals(AltarRoom.Verdict.FIXTURE, refused.verdict());
    assertEquals(chest, refused.cause());
    assertEquals(Material.REDSTONE_ORE, turned.getType());
    chest.setType(Material.AIR);
    Block barrier = fx.world.getBlockAt(4, 10, 0);
    barrier.setType(Material.BARRIER);
    assertEquals(AltarRoom.Verdict.FIXTURE, AltarService.rebuild(altar, RoomTemplate.style(null)).verdict(), "not one of its pedestals");
    barrier.setType(Material.AIR);

    assertEquals(AltarRoom.Verdict.OK, AltarService.rebuild(altar, RoomTemplate.style(null)).verdict());
    assertEquals(BlockFace.EAST, altar.getGate());
    assertEquals(Material.BARRIER, target.getType());
    assertEquals(1, lit());
    assertEquals(Material.POLISHED_BLACKSTONE, turned.getType());
    // Turning it again needs corruption rules; the bundled ones are loaded below.
    BloodFixture.loadBundled(fx.logger);
    altar.getCorrupted().add(new BloodAltar.CorruptedBlock(1, 9, 0, "minecraft:polished_blackstone", "REDSTONE_ORE"));
    altar.getCorrupted().add(new BloodAltar.CorruptedBlock(1, 9, 1, "minecraft:polished_blackstone", "REDSTONE_ORE"));
    turned.setType(Material.REDSTONE_ORE);
    AltarCorruption.random = new java.util.Random(4);
    assertEquals(AltarRoom.Verdict.OK, AltarService.rebuild(altar, RoomTemplate.style(null)).verdict());
    AltarCorruption.random = new java.util.Random();
    assertEquals(2, altar.getCorrupted().size());

    BloodAltar lost = BloodAltar.create("x", "o", new org.mockbukkit.mockbukkit.world.WorldMock().getBlockAt(0, 10, 0), 0f, 1L);
    assertNull(AltarService.rebuild(lost, RoomTemplate.style(null)));
    config("placement:\n  room:\n    enabled: false\n");
    assertNull(AltarService.rebuild(altar, RoomTemplate.style(null)), "with chambers switched off nothing is touched");
    assertEquals(BlockFace.EAST, altar.getGate());
    assertEquals(2, altar.getCorrupted().size());
    assertNotNull(player);
  }

  @Test
  void bedrockMayStayOnlyWhereAFullBlockBelongs() {
    assertEquals(List.of("VAULT", "CANDLE", "OPEN"), java.util.Arrays.stream(ChamberShape.Part.values())
        .filter(ChamberShape.Part::hollow).map(Enum::name).toList());
  }

  @Test
  void theGateFacesTheWayTheMageStands() {
    assertEquals(List.of(BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.EAST),
        java.util.stream.Stream.of(0f, 90f, 180f, 270f, 360f, -90f).map(AltarService::side).toList());
  }

  @Test
  void theSavedGateIsReadBackOrLeftOut() throws Exception {
    BloodAltar altar = BloodAltar.create("x", "o", fx.pocket(0, 10, 0), 0f, 1L);
    altar.setGate(BlockFace.WEST);
    BloodAltars.add(altar);
    BloodAltars.init(new BloodStore(temp.resolve("blood").toFile(), fx.logger));
    assertEquals(BlockFace.WEST, BloodAltars.byId(altar.getId()).getGate());
    var field = BloodAltar.class.getDeclaredField("gate");
    field.setAccessible(true);
    field.set(altar, "UPWARD");
    assertNull(altar.getGate());
  }

  @Test
  void aRefusalShowsTheMageAloneTheChamberAndIsLoggedOnce() {
    PlayerMock player = fx.player("mage");
    fx.record("mage", BloodStage.ANIMAL);
    var stone = BloodItems.create(BloodItemKind.ALTAR, BloodFixture.id("mage"));
    List<String> logged = new java.util.ArrayList<>();
    var handler = new java.util.logging.Handler() {
      @Override public void publish(java.util.logging.LogRecord entry) { logged.add(entry.getMessage()); }
      @Override public void flush() {}
      @Override public void close() {}
    };
    fx.logger.addHandler(handler);
    Block target = fx.pocket(0, 10, 0);
    fx.world.getBlockAt(1, 10, 1).setType(Material.BEDROCK);
    assertEquals("blood.altar.place.room_bedrock", AltarService.place(player, stone, target));
    assertEquals(13, AltarOutline.parts(player.getUniqueId()));
    var edges = fx.world.getEntitiesByClass(org.bukkit.entity.ItemDisplay.class);
    assertEquals(13, edges.size());
    for (var edge : edges) {
      assertFalse(edge.isVisibleByDefault());
      assertFalse(edge.isPersistent());
      assertTrue(player.canSee(edge));
    }
    fx.world.getBlockAt(1, 10, 1).setType(Material.CHEST);
    assertEquals("blood.altar.place.room_fixture", AltarService.place(player, stone, target));
    assertEquals("blood.altar.place.room_fixture", AltarService.place(player, stone, target));
    assertEquals(13, AltarOutline.parts(player.getUniqueId()));
    assertEquals(13, fx.world.getEntitiesByClass(org.bukkit.entity.ItemDisplay.class).size());
    assertEquals(1, logged.stream().filter(line -> line.contains("Blood altar refused (room_fixture)")).count());
    fx.server.getScheduler().performTicks(161);
    assertEquals(0, AltarOutline.parts(player.getUniqueId()));
    assertTrue(fx.world.getEntitiesByClass(org.bukkit.entity.ItemDisplay.class).isEmpty());

    fx.world.getBlockAt(1, 10, 1).setType(Material.STONE);
    AltarRegions.setQuery(location -> location.getBlockX() == 4 ? List.of("claim") : List.of());
    assertEquals("blood.altar.place.region", AltarService.place(player, stone, target));
    AltarOutline.clear();
    assertEquals(0, AltarOutline.parts(player.getUniqueId()));
    AltarService.place(player, stone, target);
    AltarService.forget(player.getUniqueId());
    assertEquals(0, AltarOutline.parts(player.getUniqueId()));
    fx.logger.removeHandler(handler);
  }

  @Test
  void onlyWhatOpensByHandIsAWayOut() {
    Block block = fx.world.getBlockAt(0, 10, 0);
    for (Material way : List.of(Material.AIR, Material.OAK_DOOR, Material.OAK_FENCE_GATE, Material.OAK_TRAPDOOR)) {
      block.setType(way);
      assertTrue(AltarRoom.passable(block), way.name());
    }
    for (Material shut : List.of(Material.STONE, Material.BARREL, Material.IRON_DOOR, Material.IRON_TRAPDOOR)) {
      block.setType(shut);
      assertFalse(AltarRoom.passable(block), shut.name());
    }
  }

  @Test
  void aRefusedChamberIsOutlinedForAWhile() throws Exception {
    PlayerMock player = fx.player("mage");
    Block target = fx.pocket(0, 10, 0);
    var id = player.getUniqueId();
    AltarOutline.show(player, target, null, null);
    assertEquals(12, AltarOutline.parts(id));
    fx.server.getScheduler().performTicks(100);
    AltarOutline.show(player, target, target.getRelative(3, 0, 0), null);
    assertEquals(13, AltarOutline.parts(id));
    fx.server.getScheduler().performTicks(100);
    assertEquals(13, AltarOutline.parts(id), "the first outline's end leaves the second alone");
    fx.server.getScheduler().performTicks(100);
    assertEquals(0, AltarOutline.parts(id));
    assertTrue(fx.world.getEntitiesByClass(org.bukkit.entity.ItemDisplay.class).stream()
        .noneMatch(display -> display.isValid()));
    AltarOutline.show(player, target, null, null);
    AltarOutline.clear();
    assertEquals(0, AltarOutline.parts(id));
  }
}
