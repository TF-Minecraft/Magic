package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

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

    /** Whether Cooking already told the owners that this animal was led away. */
    static boolean missed(UUID animal) {
        return Boolean.TRUE.equals(ask("isLedAway", animal));
    }

    /** What Cooking answers, or null from a version that does not know the question. */
    private static Object ask(String question, UUID animal) {
        try {
            return Class.forName(serviceClass).getMethod(question, UUID.class).invoke(null, animal);
        } catch (ReflectiveOperationException | LinkageError ex) {
            return null;
        }
    }
}
