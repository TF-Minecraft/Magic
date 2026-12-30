package net.tfminecraft.magic.blood;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.Path;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Config entries that are half right: what each blood config keeps and what it skips. */
class ConfigEdgesTest {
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

  static YamlConfiguration yaml(String... lines) throws InvalidConfigurationException {
    YamlConfiguration config = new YamlConfiguration();
    config.loadFromString(String.join("\n", lines));
    return config;
  }

  @Test
  void meditationSoundsFollowTheirNamedSliderOrFallBack() throws Exception {
    MeditationConfig.load(yaml(
        "sounds:",
        "  music: {sound: ' tfmc:music ', category: ' ambient '}",
        "  charge: {sound: tfmc:charge, category: loudest}"));
    assertEquals("tfmc:music", MeditationConfig.music().sound());
    assertEquals(SoundCategory.AMBIENT, MeditationConfig.music().category());
    assertEquals("tfmc:charge", MeditationConfig.charge().sound());
    assertEquals(SoundCategory.MASTER, MeditationConfig.charge().category(), "An unknown slider falls back");

    // A section that has no category at all (not even a blank one) keeps the fallback too.
    ConfigurationSection meditation = mock(ConfigurationSection.class);
    ConfigurationSection music = mock(ConfigurationSection.class);
    when(meditation.getConfigurationSection("sounds.music")).thenReturn(music);
    when(music.getString("sound", "")).thenReturn("tfmc:music");
    MeditationConfig.load(meditation);
    assertEquals(SoundCategory.RECORDS, MeditationConfig.music().category());
    MeditationConfig.reset();
  }

  @Test
  void solidDecorationsAreDroppedAndARuleOfOnlySolidsIsSkipped() throws Exception {
    CorruptionConfig.load(yaml(
        "decorate:",
        "  - {to: [stone, red_mushroom]}",
        "  - {at: ceiling, to: [cobblestone]}",
        "convert:",
        "  - {from: [stone], to: [netherrack]}"), fx.logger);
    List<CorruptionConfig.Rule> rules = CorruptionConfig.rules(0);
    assertEquals(2, rules.size());
    CorruptionConfig.Rule floor = rules.stream()
        .filter(rule -> rule.on() == CorruptionConfig.Placement.FLOOR).findFirst().orElseThrow();
    assertEquals(List.of(Material.RED_MUSHROOM), floor.to());
    assertTrue(rules.stream().noneMatch(rule -> rule.on() == CorruptionConfig.Placement.CEILING));
    CorruptionConfig.Rule convert = rules.stream()
        .filter(rule -> rule.on() == CorruptionConfig.Placement.CONVERT).findFirst().orElseThrow();
    assertEquals(List.of(Material.NETHERRACK), convert.to(), "Converting keeps solid blocks");
  }

  @Test
  void choiceLinesKeepOnlyOneSpeakerWithWords() throws Exception {
    ChoiceConfig.load(yaml(
        "ask:",
        "  - {god: ''}",
        "  - {self: 5}",
        "  - {witness: hello}",
        "  - {god: a, self: b}",
        "  - plain",
        "  - {self: kneel}"), null, null);
    assertEquals(List.of(new ChoiceConfig.Line(WhisperConfig.Speaker.SELF, "kneel")), ChoiceConfig.ask());
  }

  @Test
  void chamberPartsKeepOnlySolidBlocksAndTheShippedOnesMatchTheBuiltIn() throws Exception {
    RoomTemplate.load(yaml("floor: [diamond, torch, nothing_at_all, stone]"), null, fx.logger);
    for (int i = 0; i < 8; i++) {
      assertEquals(Material.STONE, RoomTemplate.block(RoomTemplate.style(null),
          ChamberShape.Part.FLOOR, org.bukkit.block.BlockFace.NORTH, org.bukkit.block.data.type.Stairs.Shape.STRAIGHT, i).getMaterial());
    }
    var shipped = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
        new java.io.File("src/main/resources/wildmagic/bloodmagic/settings.yml"));
    for (ChamberShape.Part part : ChamberShape.Part.values()) {
      if (part.key != null) {
        assertEquals(part.blocks.stream().map(Enum::name).toList(),
            shipped.getStringList("placement.room.design." + part.key), part.name());
      }
    }
    java.util.logging.Logger quiet = org.mockito.Mockito.mock(java.util.logging.Logger.class);
    RoomTemplate.load(shipped.getConfigurationSection("placement.room.design"),
        shipped.getConfigurationSection("placement.room.styles"), quiet);
    org.mockito.Mockito.verifyNoInteractions(quiet);
    assertEquals(List.of("deep", "chapel", "red", "cellar", "temple"), RoomTemplate.keys());
    RoomTemplate.Style cellar = RoomTemplate.find("cellar");
    assertEquals("the Slaughter Cellar", cellar.name());
    assertEquals(List.of(Material.BRICKS), cellar.of(ChamberShape.Part.WALL));
    assertEquals(List.of(Material.RED_CANDLE), cellar.of(ChamberShape.Part.CANDLE));
    org.junit.jupiter.api.Assertions.assertTrue(RoomTemplate.lays(Material.DARK_OAK_LOG));
    org.junit.jupiter.api.Assertions.assertFalse(RoomTemplate.lays(Material.RED_CANDLE));

    assertEquals("deep", RoomTemplate.style("gone").key());
    assertEquals("deep", RoomTemplate.next(null).key());
    assertEquals("deep", RoomTemplate.next(RoomTemplate.find("temple")).key());

    // A style is a section; its parts fall back to the design's.
    RoomTemplate.load(yaml("walls: [stone]"), yaml("broken: 3\nbare:\n  floor: [bricks]\n  candle: [red_candle]\n  walls: [torch]"), quiet);
    org.mockito.Mockito.verify(quiet).warning(org.mockito.ArgumentMatchers.contains("broken is not a section"));
    assertEquals(List.of("bare"), RoomTemplate.keys());
    assertEquals("bare", RoomTemplate.style(null).name());
    assertEquals(List.of(Material.STONE), RoomTemplate.style(null).of(ChamberShape.Part.WALL));
    RoomTemplate.load(null, null, quiet);
    assertEquals(List.of("plain"), RoomTemplate.keys());
    RoomTemplate.reset();
  }
}
