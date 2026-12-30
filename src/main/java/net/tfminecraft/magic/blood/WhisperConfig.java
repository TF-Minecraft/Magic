package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Collections;
import java.util.TreeMap;
import java.util.NavigableMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;

/** The whisper meter and the two voices, from the whispers: and voices: sections of the wildmagic/bloodmagic config. */
public final class WhisperConfig {

    /** Who speaks. The god until a mage refuses it; after that only the mage's own dark self. */
    public enum Speaker {
        GOD,
        SELF
    }

    /**
     * How a speaker sounds, and its lines per stage. With colours, a line is a gradient that drifts
     * from the start stops to the end ones along the path, style (e.g. italics) after each colour;
     * without, style is the whole prefix. unplaced lines take the place of the animal stage's while the
     * mage still carries the stone.
     */
    public record Voice(String style, String sound, float pitch, Map<BloodStage, List<String>> lines,
            List<String> start, List<String> end, Map<BloodStage, NavigableMap<Integer, List<String>>> tiers,
            List<String> unplaced) {
        /** Every line of the stage, all tiers together. */
        public List<String> lines(BloodStage stage) {
            return lines.getOrDefault(stage, List.of());
        }

        /** Whether the stage's lines come in tiers by progress. */
        public boolean tiered(BloodStage stage) {
            return tiers.containsKey(stage);
        }

        /** The tier for this much progress: the highest one reached, else the lowest. */
        public List<String> lines(BloodStage stage, int progress) {
            NavigableMap<Integer, List<String>> tier = tiers.get(stage);
            if (tier == null) {
                return lines(stage);
            }
            Map.Entry<Integer, List<String>> reached = tier.floorEntry(progress);
            return reached != null ? reached.getValue() : tier.firstEntry().getValue();
        }

        public boolean coloured() {
            return !start.isEmpty() || !end.isEmpty();
        }
    }

    private static final String UNPLACED = "unplaced";

    private static double threshold = 30;
    private static double decayPerHour = 1;
    private static Set<String> fastTraits = Set.of();
    private static double fastMultiplier = 3;
    private static double animalOthers = 4;
    private static double animalOwn = 1;
    private static double animalOwnDailyCap = 2;
    private static double characterKill = 15;
    private static double robbery = 4;
    private static double corruption = 1;
    private static double corruptionBelow = -40;
    private static Set<EntityType> animals = Set.of();
    private static int minInterval = 10;
    private static int maxInterval = 25;
    private static boolean requireAlone = true;
    private static double aloneRadius = 24;
    private static final Map<Speaker, Voice> VOICES = new EnumMap<>(Speaker.class);

    static {
        reset();
    }

    private WhisperConfig() {}

    static void reset() {
        threshold = 30;
        decayPerHour = 1;
        fastTraits = Set.of();
        fastMultiplier = 3;
        animalOthers = 4;
        animalOwn = 1;
        animalOwnDailyCap = 2;
        characterKill = 15;
        robbery = 4;
        corruption = 1;
        corruptionBelow = -40;
        animals = Set.of();
        minInterval = 10;
        maxInterval = 25;
        requireAlone = true;
        aloneRadius = 24;
        VOICES.clear();
        VOICES.put(Speaker.GOD, new Voice("", "", 1f, Map.of(), List.of(), List.of(), Map.of(), List.of()));
        VOICES.put(Speaker.SELF, new Voice("", "", 1f, Map.of(), List.of(), List.of(), Map.of(), List.of()));
    }

    static void load(ConfigurationSection whispers, ConfigurationSection voices, Logger log) {
        reset();
        if (whispers != null) {
            threshold = Math.max(1, whispers.getDouble("threshold", 30));
            decayPerHour = Math.max(0, whispers.getDouble("decay_per_hour", 1));
            Set<String> traits = new HashSet<>();
            for (String trait : whispers.getStringList("fast_traits")) {
                traits.add(trait.trim().toLowerCase(Locale.ROOT));
            }
            fastTraits = Set.copyOf(traits);
            fastMultiplier = Math.max(1, whispers.getDouble("fast_multiplier", 3));
            ConfigurationSection kills = whispers.getConfigurationSection("sources.animal_kills");
            if (kills != null) {
                animalOthers = Math.max(0, kills.getDouble("others", 4));
                animalOwn = Math.max(0, kills.getDouble("own_fast_trait", 1));
                animalOwnDailyCap = Math.max(0, kills.getDouble("own_daily_cap", 2));
            } else if (whispers.isSet("sources.animal_kill")) {
                // The older single value: it now prices other keepers' animals only, and own ones give nothing.
                animalOthers = Math.max(0, whispers.getDouble("sources.animal_kill"));
                animalOwn = 0;
            }
            characterKill = Math.max(0, whispers.getDouble("sources.character_kill", 15));
            robbery = Math.max(0, whispers.getDouble("sources.robbery", 4));
            corruption = Math.max(0, whispers.getDouble("sources.corruption", 1));
            corruptionBelow = whispers.getDouble("sources.corruption_below", -40);
            Set<EntityType> types = new HashSet<>();
            for (String raw : whispers.getStringList("animal_types")) {
                try {
                    types.add(EntityType.valueOf(raw.trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ex) {
                    log.warning("[Magic] blood magic config whispers.animal_types: unknown entity '" + raw + "'");
                }
            }
            animals = Set.copyOf(types);
        }
        if (voices != null) {
            List<Integer> interval = voices.getIntegerList("interval_minutes");
            if (interval.size() == 2) {
                minInterval = Math.max(1, Math.min(interval.get(0), interval.get(1)));
                maxInterval = Math.max(minInterval, Math.max(interval.get(0), interval.get(1)));
            }
            requireAlone = voices.getBoolean("require_alone", true);
            aloneRadius = Math.max(1, voices.getDouble("alone_radius", 24));
            for (Speaker speaker : Speaker.values()) {
                ConfigurationSection section = voices.getConfigurationSection(speaker.name().toLowerCase(Locale.ROOT));
                if (section != null) {
                    VOICES.put(speaker, voice(section, log));
                }
            }
        }
    }

    private static Voice voice(ConfigurationSection section, Logger log) {
        Map<BloodStage, List<String>> lines = new EnumMap<>(BloodStage.class);
        Map<BloodStage, NavigableMap<Integer, List<String>>> tiers = new EnumMap<>(BloodStage.class);
        ConfigurationSection stages = section.getConfigurationSection("lines");
        if (stages != null) {
            for (String key : stages.getKeys(false)) {
                BloodStage stage = BloodStage.parse(key);
                if (stage == null) {
                    log.warning("[Magic] blood magic config voice lines: unknown stage '" + key + "'");
                    continue;
                }
                ConfigurationSection tiered = stages.getConfigurationSection(key);
                if (tiered == null) {
                    lines.put(stage, List.copyOf(new ArrayList<>(stages.getStringList(key))));
                    continue;
                }
                NavigableMap<Integer, List<String>> byProgress = new TreeMap<>();
                List<String> all = new ArrayList<>();
                for (String from : tiered.getKeys(false)) {
                    if (UNPLACED.equals(from)) {
                        continue;
                    }
                    try {
                        List<String> tier = List.copyOf(tiered.getStringList(from));
                        byProgress.put(Integer.parseInt(from.trim()), tier);
                        all.addAll(tier);
                    } catch (NumberFormatException ex) {
                        log.warning("[Magic] blood magic config voice lines." + key + ": tier '" + from + "' is not a number");
                    }
                }
                if (!byProgress.isEmpty()) {
                    tiers.put(stage, Collections.unmodifiableNavigableMap(byProgress));
                    lines.put(stage, List.copyOf(all));
                }
            }
        }
        return new Voice(section.getString("style", ""), section.getString("sound", ""),
                (float) section.getDouble("pitch", 1.0), lines,
                colours(section, "colors.start", log), colours(section, "colors.end", log), tiers,
                List.copyOf(section.getStringList("lines.animal." + UNPLACED)));
    }

    private static List<String> colours(ConfigurationSection section, String path, Logger log) {
        List<String> out = new ArrayList<>();
        for (String raw : section.getStringList(path)) {
            if (VoiceColours.valid(raw)) {
                out.add(raw.trim());
            } else {
                log.warning("[Magic] blood magic config voice " + path + ": '" + raw + "' is not a #rrggbb colour");
            }
        }
        return List.copyOf(out);
    }

    public static double threshold() {
        return threshold;
    }

    public static double decayPerHour() {
        return decayPerHour;
    }

    public static boolean fastTrait(Set<String> traits) {
        for (String trait : traits) {
            if (trait != null && fastTraits.contains(trait.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public static double fastMultiplier() {
        return fastMultiplier;
    }

    /** Killing an animal another player keeps (before the fast-trait multiplier). */
    public static double animalOthers() {
        return animalOthers;
    }

    /** Killing an animal you keep yourself; fast-trait characters only, never multiplied. */
    public static double animalOwn() {
        return animalOwn;
    }

    /** Most whisper own animals give a character per UTC day; 0 = no cap. */
    public static double animalOwnDailyCap() {
        return animalOwnDailyCap;
    }

    public static double characterKill() {
        return characterKill;
    }

    /** An evil RP session started by robbing, pickpocketing, lockpicking or grave looting. */
    public static double robbery() {
        return robbery;
    }

    public static double corruption() {
        return corruption;
    }

    public static double corruptionBelow() {
        return corruptionBelow;
    }

    public static boolean isAnimal(EntityType type) {
        return animals.contains(type);
    }

    public static int minInterval() {
        return minInterval;
    }

    public static int maxInterval() {
        return maxInterval;
    }

    public static boolean requireAlone() {
        return requireAlone;
    }

    public static double aloneRadius() {
        return aloneRadius;
    }

    public static Voice voice(Speaker speaker) {
        return VOICES.get(speaker);
    }
}
