package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.bukkit.entity.Player;

/**
 * Who keeps an animal, read from Cooking's husbandry records when Cooking is installed.
 * Reflection keeps Cooking out of Magic's build; any mismatch reads as "nobody owns it".
 */
public final class HusbandryOwners {

    /** One keeper: the account, and the character when Cooking recorded one. */
    public record Owner(UUID account, UUID character) {}

    static String serviceClass = "net.tfminecraft.cooking.husbandry.HusbandryOwnershipService";

    private HusbandryOwners() {}

    public static List<Owner> of(UUID animal) {
        List<Owner> out = new ArrayList<>();
        try {
            Class<?> service = Class.forName(serviceClass);
            Object owners = service.getMethod("listOwners", UUID.class).invoke(null, animal);
            for (Object owner : (List<?>) owners) {
                UUID account = (UUID) owner.getClass().getMethod("playerUuid").invoke(owner);
                UUID character = (UUID) owner.getClass().getMethod("characterUuid").invoke(owner);
                if (account != null) {
                    out.add(new Owner(account, character));
                }
            }
        } catch (ReflectiveOperationException | ClassCastException | LinkageError ex) {
            return List.of();
        }
        return out;
    }

    /**
     * Whom an animal is taken from, for the limit per owner: its guild (guild:id) when one owns it, else
     * the account of each owner, so all of a player's characters count together.
     */
    static Set<String> keys(UUID animal, List<Owner> owners) {
        if (ask("guildOf", animal) instanceof UUID guild) {
            return Set.of("guild:" + guild);
        }
        Set<String> out = new LinkedHashSet<>();
        for (Owner owner : owners) {
            out.add(owner.account().toString());
        }
        return out;
    }

    /**
     * Whether an animal belongs to others than this player. A guild's animal often lists no owner, and is
     * not stolen in the hands of a member.
     */
    static boolean stolen(Player player, UUID animal, List<Owner> owners) {
        if (owners.stream().anyMatch(owner -> owner.account().equals(player.getUniqueId()))) {
            return false;
        }
        return ask("guildOf", animal) == null ? !owners.isEmpty()
                : !Boolean.TRUE.equals(ask("isKeeper", new Class<?>[] {Player.class, UUID.class}, player, animal));
    }

    /** Whether Cooking already told the owners that this animal was led away. */
    static boolean missed(UUID animal) {
        return Boolean.TRUE.equals(ask("isLedAway", animal));
    }

    /** Epoch millis when Cooking first marked the animal led away, or 0 if not led away / unsupported. */
    static long ledAwaySince(UUID animal) {
        return ask("ledAwaySince", animal) instanceof Long since ? since : 0L;
    }

    /** Whether the installed Cooking exposes {@code ledAwaySince(UUID)}. */
    static boolean ledAwaySinceSupported() {
        try {
            Class.forName(serviceClass).getMethod("ledAwaySince", UUID.class);
            return true;
        } catch (ReflectiveOperationException | LinkageError ex) {
            return false;
        }
    }

    /** What Cooking answers, or null from a version that does not know the question. */
    private static Object ask(String question, UUID animal) {
        return ask(question, new Class<?>[] {UUID.class}, animal);
    }

    private static Object ask(String question, Class<?>[] types, Object... about) {
        try {
            return Class.forName(serviceClass).getMethod(question, types).invoke(null, about);
        } catch (ReflectiveOperationException | LinkageError ex) {
            return null;
        }
    }
}
