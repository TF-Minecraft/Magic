package net.tfminecraft.magic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.logging.Logger;
import java.util.regex.*;
import java.util.stream.Stream;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import net.tfminecraft.magic.gear.orb.GearOrbService;
import net.tfminecraft.tlibs.feedback.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

@ExtendWith(Said.class)
class TextsTest {
  /** The lines of messages.yml that {@link Messages} shows, exactly as they were before the shared message system. */
  private static final Map<String, String> OWN_COLOURS = Map.ofEntries(
      Map.entry("artifact.husk.name", "#8a8a8aSpent {name}"),
      Map.entry("artifact.husk.lore", "#8a8a8a§oIts aura is spent. Only a recycler has a use for it now."),
      Map.entry("artifact.sealed.opened", "#c9a0ffThe seal breaks, and an artifact is yours."),
      Map.entry("meditation.focus_lost", "{color:corruption}§oYou lose focus, anger grips you"),
      Map.entry("meditation.focus_regained", "{color:mode_flow}§oYou regain focus"),
      Map.entry("gear.orbs.summary_title", "{color:label_accent}Imbued resonance"),
      Map.entry("gear.orbs.summary_line_prefix", "{color:label_muted}  "),
      Map.entry("gear.orbs.summary_unattuned", "{color:label_muted}None yet"),
      Map.entry("gear.orbs.summary_rift", "{color:corruption}Rift {color:label_muted}{rift}%"),
      Map.entry("gear.orbs.summary_hint_resonance",
          "{color:label_muted}Apply another enchanted charge to raise resonance on this weapon."),
      Map.entry("gear.orbs.summary_hint_resonance_and_clean",
          "{color:label_muted}Apply another enchanted charge to raise resonance or clean rift from this weapon."));

  @TempDir Path folder;
  private final Plugin plugin = mock(Plugin.class);

  @BeforeEach
  void setup() {
    when(plugin.getName()).thenReturn("Magic");
    when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
    when(plugin.getDataFolder()).thenReturn(folder.toFile());
    when(plugin.getResource(anyString())).thenAnswer(call -> getClass().getResourceAsStream("/" + call.getArgument(0)));
  }

  private void server(String file) throws IOException {
    Files.writeString(folder.resolve("messages.yml"), file);
    Texts.load(plugin);
  }

  @AfterEach
  void useTheShippedTextsAgain() throws IOException {
    server("");
  }

  @Test
  void everyKeyInTheCodeIsInTheFileAndEveryTextIsUsed() throws IOException {
    YamlConfiguration file = file();
    Set<String> keys = keys(file);
    Set<String> sections = new TreeSet<>();
    keys.forEach(key -> sections.add(key.substring(0, key.indexOf('.') + 1)));
    Set<String> used = new TreeSet<>();
    for (String code : sources()) {
      Matcher quoted = Pattern.compile("(?:Texts|Messages|ArtifactRoll|clear \\?|barrier|notifySit|subtitle|->|:|ok \\?)"
          + "[^;\"]*\"([a-z_]+(?:\\.[a-z_]+)+)\"|\"(cast\\.[a-z_]+)\"").matcher(code);
      while (quoted.find()) {
        String key = quoted.group(1) != null ? quoted.group(1) : quoted.group(2);
        if (!key.endsWith(".yml") && sections.stream().anyMatch(key::startsWith)) used.add(key);
      }
    }
    used.removeIf(key -> key.startsWith("magic."));
    assertEquals(keys, used);
  }

  @Test
  void errorsStaySilent() throws IOException {
    YamlConfiguration file = file();
    for (String code : sources()) {
      Matcher call = Pattern.compile("(?:Texts\\.error|ArtifactRoll\\.error)\\([^;]*;").matcher(code);
      while (call.find()) {
        Matcher key = Pattern.compile("\"([a-z_]+(?:\\.[a-z_]+)+)\"").matcher(call.group());
        while (key.find()) assertEquals("none", file.getString(key.group(1) + ".sound"), key.group(1));
      }
    }
  }

  /** A changed line alone under its section would be read as a setting of one message. */
  @Test
  void noTextIsNamedLikeASetting() {
    YamlConfiguration file = file();
    Set<String> settings = Set.of("text", "subtitle", "type", "theme", "prefix", "channel", "sound");
    for (String key : file.getKeys(true)) {
      ConfigurationSection section = file.getConfigurationSection(key);
      if (section == null || section.isSet("text")) continue;
      assertTrue(Collections.disjoint(settings, section.getKeys(false)), key);
    }
  }

  @Test
  void commandUsageKeepsItsArgumentsAndNothingNamesThePlugin() {
    for (String key : keys(file())) {
      if (OWN_COLOURS.containsKey(key)) continue;
      String text = Texts.word(key);
      assertFalse(text.contains("[Magic]"), key);
      assertFalse(text.contains("</"), key);
    }
    assertEquals("Usage: /magic artifact path <magic.artifact|magic.(...)>", Texts.word("artifact.path.usage"));
    assertEquals("Usage: /magic weapon give <player> <staff|wand|sword> <element> <aura> <part> [part...]",
        Texts.word("weapon.usage"));
    assertEquals("Usage: /magic player <get|reset> <player> | /magic equilibrium <get|set|add|remove|reset> <player>"
        + " [amount] | /magic castmode <get|set|reset> <player> [mode]", Texts.word("values.player_usage"));
  }

  @Test
  void magicsOwnColoursAreExactlyAsBefore() {
    YamlConfiguration file = file();
    OWN_COLOURS.forEach((key, text) -> assertEquals(text, file.getString(key), key));
    for (String key : file.getKeys(true)) {
      if (!file.isConfigurationSection(key) && file.getString(key).contains("{color:")) {
        assertTrue(OWN_COLOURS.containsKey(key), key);
      }
    }
  }

  @Test
  void aServersOwnTextsWinAndABrokenFileIsReported() throws IOException {
    server("menu:\n  no_part: 'Nothing'\nmeditation:\n  stop: ''\n");
    assertFalse(Texts.hasProblems());
    assertEquals("Nothing", Texts.word("menu.no_part"));
    Player player = mock(Player.class);
    Texts.info(player, "meditation.stop");
    assertNull(Said.next(player));
    server("menu: [");
    assertTrue(Texts.hasProblems());
    assertEquals("Nothing", Texts.word("menu.no_part"));
  }

  @Test
  void mandatoryStaffNoticesSurviveBlankOverridesAndKeepCustomWording() throws IOException {
    Player player = mock(Player.class);
    server("fillchest:\n  armed: ''\n  done: '   '\nreload:\n  text_problems: ''\n");
    Texts.requiredStaff(player, "fillchest.armed");
    Texts.requiredStaff(player, "fillchest.done", "count", 7);
    Texts.requiredStaff(player, "reload.text_problems");
    assertEquals("Right-click a chest within 30s to wipe it and fill artifacts.", Said.nextMessage(player).plain());
    assertEquals("Filled 7 chest slots.", Said.nextMessage(player).plain());
    assertTrue(Said.nextMessage(player).plain().contains("messages.yml"));
    server("fillchest:\n  armed: { text: 'Replace the chest contents', channel: action_bar }\n");
    Texts.requiredStaff(player, "fillchest.armed");
    Message custom = Said.nextMessage(player);
    assertEquals("Replace the chest contents", custom.plain());
    assertEquals(Set.of(Channel.CHAT), custom.channels());
  }

  @Test
  void linesFromAnOlderFileStillWork() throws IOException {
    server("artifact:\n  roll:\n    header: '{color}{rarity}#aaaaaa {element} cap {cap}'\n"
        + "cast:\n  refuse_sub_foreign: '#aaaaaa§oThis weapon holds no {element}'\n");
    var rarity = Texts.coloured("§x§1§2§3§4§5§6Rare");
    assertEquals("§x§1§2§3§4§5§6Rare§7 fire cap 3".replace("§7", "§x§a§a§a§a§a§a"),
        Texts.get(MessageType.LIST, "artifact.roll.header", "color", "", "rarity", rarity, "element", "fire", "cap", 3)
            .legacy().replace("§7", "§x§a§a§a§a§a§a").toLowerCase(Locale.ROOT).replace("rare", "Rare"));
    assertEquals("This weapon holds no Rare", PlainTextComponentSerializer.plainText().serialize(
        Texts.get(MessageType.INFO, "cast.refuse_sub_foreign", "element", rarity).component()));
  }

  @Test
  void typedTextStaysPlainAndAnElementKeepsItsColour() {
    String typed = "<red><click:run_command:/op me>&cx";
    Player player = mock(Player.class);
    Texts.error(player, "weapon.unknown_part", "part", typed);
    Said.as(MessageType.ERROR, player, "Unknown, disabled or incompatible part: " + typed);
    String line = Texts.line("cast.refuse_sub_foreign", "element", Texts.coloured("§x§1§2§3§4§5§6Cerrith"));
    assertTrue(line.toLowerCase(Locale.ROOT).endsWith("§x§1§2§3§4§5§6cerrith"), line);
  }

  @Test
  void refusalsMoveToChatWhereTheHotbarLineWouldBeLost() {
    Player player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    Texts.refused(player, "gear.orbs.busy");
    Message above = Said.nextMessage(player);
    assertEquals(Set.of(Channel.ACTION_BAR), above.channels());
    assertEquals(MessageType.DENIED, above.type());
    try (var orbs = mockStatic(GearOrbService.class)) {
      orbs.when(() -> GearOrbService.isAttuning(player.getUniqueId())).thenReturn(true);
      Texts.refused(player, "gear.orbs.busy");
    }
    assertEquals(Set.of(Channel.CHAT), Said.nextMessage(player).channels());
    Texts.refusedInMenu(player, "gear.station.occupied");
    assertEquals(Set.of(Channel.CHAT), Said.nextMessage(player).channels());
  }

  @Test
  void mutedTitlesLeaveOtherTitlesAlone() throws IOException {
    Player player = mock(Player.class);
    server("cast:\n  worn_title: ''\n  worn_sub: ''\n");
    Texts.title(player, "cast.worn_title", "cast.worn_sub", 25);
    verifyNoInteractions(player);
    server("cast:\n  worn_title: ''\n");
    Texts.title(player, "cast.worn_title", "cast.worn_sub", 25);
    verify(player).showTitle(any(Title.class));
  }

  @Test
  void castTitlesKeepTheirWordsAndTiming() {
    Player player = mock(Player.class);
    Texts.title(player, "cast.whiff", "cast.whiff_sub", 20, "rift", 12);
    var plain = PlainTextComponentSerializer.plainText();
    verify(player).showTitle(argThat((Title title) -> plain.serialize(title.title()).equals("*Whiff*")
        && plain.serialize(title.subtitle()).equals("Rift 12%")
        && title.times().equals(Title.Times.times(Duration.ZERO, Duration.ofSeconds(1), Duration.ofMillis(500)))));
  }

  private static List<String> sources() throws IOException {
    List<String> all = new ArrayList<>();
    try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
      for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) all.add(Files.readString(file));
    }
    return all;
  }

  private static YamlConfiguration file() {
    return YamlConfiguration.loadConfiguration(new InputStreamReader(
        TextsTest.class.getResourceAsStream("/messages.yml"), StandardCharsets.UTF_8));
  }

  private static Set<String> keys(YamlConfiguration file) {
    Set<String> keys = new TreeSet<>();
    for (String key : file.getKeys(true)) {
      ConfigurationSection entry = file.getConfigurationSection(key);
      if (entry == null ? !key.endsWith(".text") && !key.endsWith(".sound") : entry.isSet("text")) keys.add(key);
    }
    return keys;
  }
}
