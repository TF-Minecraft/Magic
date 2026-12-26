package net.tfminecraft.magic.blood;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.block.Block;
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

  @Test
  void aNearlyOpenRoomIsCarvedAndItsFloorHolesFilled() throws Exception {
    config("placement:\n  min_cover: 1\n  cover_scan_height: 4\n");
    assertEquals(9, AltarRoom.size());
    fx.open(-4, 10, -4, 4, 11, 4);
    fx.open(5, 10, 2, 5, 11, 2);
    Block target = fx.pocket(0, 10, 0);
    Block hole = fx.world.getBlockAt(3, 9, 3);
    hole.setType(Material.AIR);
    Block standing = fx.world.getBlockAt(0, 30, 0);
    standing.setType(Material.DEEPSLATE);

    AltarRoom.Plan plan = AltarRoom.plan(target, standing);
    assertEquals(AltarRoom.Verdict.OK, plan.verdict());
    assertEquals(81, plan.carve().size());
    assertEquals(java.util.Map.of(hole, Material.DEEPSLATE), plan.lay());
    assertTrue(plan.lights().isEmpty());
    plan.apply();
    assertEquals(Material.AIR, fx.world.getBlockAt(4, 12, -4).getType());
    assertEquals(Material.AIR, fx.world.getBlockAt(0, 12, 0).getType());
    assertEquals(Material.DEEPSLATE, hole.getType());
    assertEquals(Material.STONE, fx.world.getBlockAt(5, 11, 0).getType());
  }

  @Test
  void tooMuchRockSomethingThatWillNotMoveOrTheSkyRefuseIt() throws Exception {
    config("placement:\n  min_cover: 2\n  cover_scan_height: 4\n  room:\n    max_changes: 100\n");
    Block target = fx.pocket(0, 10, 0);
    assertEquals(AltarRoom.Verdict.TOO_MUCH, AltarRoom.plan(target, null).verdict());

    fx.open(-4, 10, -4, 4, 12, 4);
    assertEquals(AltarRoom.Verdict.SEALED, AltarRoom.plan(target, null).verdict());
    // A hole in the corner or one block high is no way out.
    fx.open(5, 10, 5, 5, 11, 5);
    fx.open(5, 10, -2, 5, 10, -2);
    assertEquals(AltarRoom.Verdict.SEALED, AltarRoom.plan(target, null).verdict());
    fx.open(5, 10, 2, 5, 11, 2);
    assertEquals(AltarRoom.Verdict.OK, AltarRoom.plan(target, null).verdict());
    for (var stubborn : java.util.Map.of(Material.WATER, AltarRoom.Verdict.LIQUID, Material.CHEST,
        AltarRoom.Verdict.FIXTURE, Material.BEDROCK, AltarRoom.Verdict.BEDROCK).entrySet()) {
      Block inTheWay = fx.world.getBlockAt(2, 11, 2);
      inTheWay.setType(stubborn.getKey());
      assertEquals(stubborn.getValue(), AltarRoom.plan(target, null).verdict());
      assertEquals(inTheWay, AltarRoom.plan(target, null).cause());
    }
    fx.world.getBlockAt(2, 11, 2).setType(Material.AIR);
    fx.world.getBlockAt(-3, 9, 1).setType(Material.LAVA);
    assertEquals(AltarRoom.Verdict.LIQUID, AltarRoom.plan(target, null).verdict());
    fx.world.getBlockAt(-3, 9, 1).setType(Material.STONE);

    Block other = fx.world.getBlockAt(1, 10, -2);
    BloodAltar rival = BloodAltar.create("rival", "o", other, 0f, 1L);
    BloodAltars.add(rival);
    other.setType(Material.STONE);
    assertEquals(AltarRoom.Verdict.ALTAR, AltarRoom.plan(target, null).verdict());
    BloodAltars.remove(rival);
    other.setType(Material.NETHERRACK);
    BloodAltar elsewhere = BloodAltar.create("far", "o", fx.pocket(40, 10, 40), 0f, 1L);
    elsewhere.getCorrupted().add(new BloodAltar.CorruptedBlock(1, 10, -2, "minecraft:stone", "NETHERRACK"));
    BloodAltars.add(elsewhere);
    assertEquals(AltarRoom.Verdict.ALTAR, AltarRoom.plan(target, null).verdict());
    other.setType(Material.AIR);

    AltarRegions.setQuery(location -> location.getBlockX() == 4 ? List.of("claim") : List.of());
    assertEquals(AltarRoom.Verdict.REGION, AltarRoom.plan(target, null).verdict());
    AltarRegions.setQuery(location -> List.of());

    // A narrow shaft down into the room is a way in, a wide one opens it, and the sky must not look down it.
    fx.open(-4, 13, 3, -4, 16, 3);
    ((org.mockbukkit.mockbukkit.block.BlockMock) fx.world.getBlockAt(-4, 13, 3)).setLightFromSky((byte) 0);
    assertEquals(AltarRoom.Verdict.OK, AltarRoom.plan(target, null).verdict());
    ((org.mockbukkit.mockbukkit.block.BlockMock) fx.world.getBlockAt(-4, 13, 3)).setLightFromSky((byte) 9);
    assertEquals(AltarRoom.Verdict.DAYLIGHT, AltarRoom.plan(target, null).verdict());
    ((org.mockbukkit.mockbukkit.block.BlockMock) fx.world.getBlockAt(-4, 13, 3)).setLightFromSky((byte) 0);
    fx.open(-4, 13, -4, -3, 16, 4);
    for (int x = -4; x <= -3; x++) {
      for (int z = -4; z <= 4; z++) {
        ((org.mockbukkit.mockbukkit.block.BlockMock) fx.world.getBlockAt(x, 13, z)).setLightFromSky((byte) 0);
      }
    }
    assertEquals(AltarRoom.Verdict.SHALLOW, AltarRoom.plan(target, null).verdict());
    config("placement:\n  require_underground: false\n");
    assertEquals(AltarRoom.Verdict.OK, AltarRoom.plan(target, null).verdict());
    config("placement:\n  room:\n    enabled: false\n");
    AltarRoom.Plan off = AltarRoom.plan(fx.pocket(-30, 10, -30), null);
    assertEquals(AltarRoom.Verdict.OK, off.verdict());
    assertTrue(off.carve().isEmpty());
  }

  @Test
  void theFloorIsThePlayersStoneElseTheAltarsElseStone() {
    Block glass = fx.world.getBlockAt(0, 40, 0);
    glass.setType(Material.GLASS);
    Block barrier = fx.world.getBlockAt(1, 40, 0);
    barrier.setType(Material.BARRIER);
    Block tuff = fx.world.getBlockAt(2, 40, 0);
    tuff.setType(Material.TUFF);
    assertEquals(Material.TUFF, AltarRoom.floorOf(null, glass, barrier, tuff));
    assertEquals(Material.STONE, AltarRoom.floorOf(glass, barrier));
  }

  @Test
  void placingTheAltarShapesTheRoomOrSaysWhy() throws Exception {
    config("placement:\n  room:\n    max_changes: 100\n");
    PlayerMock player = fx.player("mage");
    fx.record("mage", BloodStage.ANIMAL);
    Block cramped = fx.pocket(0, 10, 0);
    assertEquals("blood.altar.place.room_too_much",
        AltarService.place(player, BloodItems.create(BloodItemKind.ALTAR, BloodFixture.id("mage")), cramped));
    assertNull(BloodAltars.at(cramped));
  }

  @Test
  void aDoorIsTheWayOutAndStaysWhereItIs() throws Exception {
    config("placement:\n  room:\n    template:\n      walls: [STONE]\n");
    Block target = fx.pocket(0, 10, 0);
    Block foot = fx.world.getBlockAt(5, 10, 2);
    Block head = fx.world.getBlockAt(5, 11, 2);
    assertEquals(AltarRoom.Verdict.SEALED, AltarRoom.plan(target, null).verdict());
    foot.setType(Material.OAK_DOOR);
    head.setType(Material.OAK_DOOR);
    AltarRoom.Plan plan = AltarRoom.plan(target, null);
    assertEquals(AltarRoom.Verdict.OK, plan.verdict());
    assertEquals(242, plan.carve().size());
    assertFalse(plan.lay().containsKey(foot));
    assertFalse(plan.lay().containsKey(head));
    plan.apply();
    assertEquals(Material.OAK_DOOR, foot.getType());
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
    assertEquals("blood.altar.place.room_sealed", AltarService.place(player, stone, target));
    assertEquals(12, AltarOutline.parts(player.getUniqueId()));
    var edges = fx.world.getEntitiesByClass(org.bukkit.entity.ItemDisplay.class);
    assertEquals(12, edges.size());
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
    assertEquals(1, logged.stream().filter(line -> line.contains("refused (room_fixture)")).count());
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
    AltarOutline.show(player, target, null);
    assertEquals(12, AltarOutline.parts(id));
    fx.server.getScheduler().performTicks(100);
    AltarOutline.show(player, target, target.getRelative(3, 0, 0));
    assertEquals(13, AltarOutline.parts(id));
    fx.server.getScheduler().performTicks(100);
    assertEquals(13, AltarOutline.parts(id), "the first outline's end leaves the second alone");
    fx.server.getScheduler().performTicks(100);
    assertEquals(0, AltarOutline.parts(id));
    assertTrue(fx.world.getEntitiesByClass(org.bukkit.entity.ItemDisplay.class).stream()
        .noneMatch(display -> display.isValid()));
    AltarOutline.show(player, target, null);
    AltarOutline.clear();
    assertEquals(0, AltarOutline.parts(id));
  }
}
