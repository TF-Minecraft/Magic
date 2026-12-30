package net.tfminecraft.magic.blood;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Stands in for Cooking's HusbandryOwnershipService, which Magic reaches by reflection. */
public final class FakeHusbandry {
  public static final Map<UUID, List<Owner>> OWNERS = new HashMap<>();

  public static final Map<UUID, UUID> GUILDS = new HashMap<>();
  public static final java.util.Set<UUID> KEEPERS = new java.util.HashSet<>();
  public static final java.util.Set<UUID> LED_AWAY = new java.util.HashSet<>();
  public static final Map<UUID, Long> LED_AWAY_SINCE = new HashMap<>();

  private FakeHusbandry() {}

  public static UUID guildOf(UUID animal) {
    return GUILDS.get(animal);
  }

  public static boolean isKeeper(org.bukkit.entity.Player player, UUID animal) {
    return KEEPERS.contains(player.getUniqueId());
  }

  public static boolean isLedAway(UUID animal) {
    return LED_AWAY.contains(animal) || LED_AWAY_SINCE.containsKey(animal);
  }

  public static long ledAwaySince(UUID animal) {
    return LED_AWAY_SINCE.getOrDefault(animal, 0L);
  }

  public static List<Owner> listOwners(UUID animal) {
    return OWNERS.getOrDefault(animal, List.of());
  }

  /** Same accessors as Cooking's HusbandryOwner. */
  public static final class Owner {
    private final UUID account;
    private final UUID character;

    public Owner(UUID account, UUID character) {
      this.account = account;
      this.character = character;
    }

    public UUID playerUuid() {
      return account;
    }

    public UUID characterUuid() {
      return character;
    }
  }

  /** A service whose answer is not a list. */
  public static final class Broken {
    private Broken() {}

    public static Object listOwners(UUID animal) {
      return "nope";
    }
  }

  /** Simulates an older Cooking jar that exposes listOwners/guildOf/isKeeper but not ledAwaySince. */
  public static final class NoLedAwaySince {
    private NoLedAwaySince() {}

    public static List<Owner> listOwners(UUID animal) {
      return FakeHusbandry.listOwners(animal);
    }

    public static UUID guildOf(UUID animal) {
      return FakeHusbandry.guildOf(animal);
    }

    public static boolean isKeeper(org.bukkit.entity.Player player, UUID animal) {
      return FakeHusbandry.isKeeper(player, animal);
    }
  }

  static void use() {
    HusbandryOwners.serviceClass = FakeHusbandry.class.getName();
  }

  static void restore() {
    HusbandryOwners.serviceClass = "net.tfminecraft.cooking.husbandry.HusbandryOwnershipService";
    OWNERS.clear();
    GUILDS.clear();
    LED_AWAY.clear();
    LED_AWAY_SINCE.clear();
    KEEPERS.clear();
  }
}
