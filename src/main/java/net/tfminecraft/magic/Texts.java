package net.tfminecraft.magic;

import java.time.Duration;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.tfminecraft.magic.gear.orb.GearOrbService;
import net.tfminecraft.tlibs.feedback.Arg;
import net.tfminecraft.tlibs.feedback.Channel;
import net.tfminecraft.tlibs.feedback.Message;
import net.tfminecraft.tlibs.feedback.MessageType;
import net.tfminecraft.tlibs.feedback.PluginMessages;

/**
 * Magic's ordinary wording, from {@code messages.yml}. Until {@link #load} it is the copy in the jar.
 * Blood magic and the lines in magic's own colours are not here: {@link Messages} shows those unchanged.
 *
 * <p>Placeholders are passed as name and value in turn. A {@link Component} value keeps its colours, anything
 * else is inserted as plain text.
 */
public final class Texts {

    private static final PluginMessages DEFAULTS = PluginMessages.bundled(Texts.class);
    private static volatile PluginMessages messages = DEFAULTS;
    private static Plugin loadedFor;

    private Texts() {}

    /** Reads the server's file. A later call reads it again and keeps the old texts if it is broken. */
    public static void load(Plugin plugin) {
        if (plugin == loadedFor) {
            messages.reload();
            return;
        }
        messages = PluginMessages.load(plugin);
        loadedFor = plugin;
    }

    /** Whether the server's file is broken or holds texts that cannot be used; the log lists them. */
    public static boolean hasProblems() {
        return !messages.problems().isEmpty();
    }

    public static Message get(MessageType type, String key, Object... values) {
        return messages.get(key, type, args(values));
    }

    public static void success(CommandSender to, String key, Object... values) {
        get(MessageType.SUCCESS, key, values).send(to);
    }

    /** Refused or failed, with something to read. These were always silent, so each one has {@code sound: none}. */
    public static void error(CommandSender to, String key, Object... values) {
        get(MessageType.ERROR, key, values).send(to);
    }

    public static void warning(CommandSender to, String key, Object... values) {
        get(MessageType.WARNING, key, values).send(to);
    }

    public static void confirm(CommandSender to, String key, Object... values) {
        get(MessageType.CONFIRM, key, values).send(to);
    }

    public static void info(CommandSender to, String key, Object... values) {
        get(MessageType.INFO, key, values).send(to);
    }

    public static void usage(CommandSender to, String key, Object... values) {
        get(MessageType.USAGE, key, values).send(to);
    }

    public static void list(CommandSender to, String key, Object... values) {
        get(MessageType.LIST, key, values).send(to);
    }

    /** Staff only; the message names the plugin. */
    public static void staff(CommandSender to, String key, Object... values) {
        get(MessageType.STAFF, key, values).send(to);
    }

    /** Destructive command notices and reload diagnostics must remain visible in chat. */
    public static void requiredStaff(CommandSender to, String key, Object... values) {
        Arg[] args = args(values);
        Message notice = messages.get(key, MessageType.STAFF, args);
        if (notice.plain().isBlank()) {
            notice = DEFAULTS.get(key, MessageType.STAFF, args);
        }
        notice.on(Channel.CHAT).send(to);
    }

    /**
     * Refused with nothing lost and an obvious reason: above the hotbar. Goes to chat during the player's own
     * attunement, whose progress keeps redrawing that line.
     */
    public static void refused(Player to, String key, Object... values) {
        if (GearOrbService.isAttuning(to.getUniqueId())) {
            refusedInMenu(to, key, values);
        } else {
            get(MessageType.DENIED, key, values).send(to);
        }
    }

    /** {@link #refused} while a menu covers the hotbar. */
    public static void refusedInMenu(Player to, String key, Object... values) {
        get(MessageType.DENIED, key, values).on(Channel.CHAT).send(to);
    }

    /** A title at once, for this many ticks, with a subtitle. The values are for the subtitle. */
    public static void title(Player to, String key, String subtitleKey, int stay, Object... values) {
        Message title = get(MessageType.INFO, key);
        Message subtitle = get(MessageType.INFO, subtitleKey, values);
        if (title.isEmpty() && subtitle.isEmpty()) return;
        to.showTitle(Title.title(title.component(), subtitle.component(),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(stay * 50L), Duration.ofMillis(500))));
    }

    /** A name or lore line of a menu item, with section codes. */
    public static String line(String key, Object... values) {
        return get(MessageType.INFO, key, values).legacy();
    }

    /** Only the characters, for a word inside another text. */
    public static String word(String key) {
        return get(MessageType.INFO, key).plain();
    }

    /** A menu title, in the colours for a light background. */
    public static Component menuTitle(String key, Object... values) {
        return get(MessageType.INFO, key, values).onLightBackground().component();
    }

    /** The shared word on a button that goes back a menu. */
    public static String back() {
        return messages.button("back").legacy();
    }

    /** "Click to ...", ending in the words of this key. */
    public static String click(String key) {
        return messages.button("click", Arg.text("action", word(key))).legacy();
    }

    /** A name with section codes. As before, the text around it never makes it italic. */
    public static Component coloured(String legacy) {
        return LegacyComponentSerializer.legacySection().deserialize(legacy)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static Arg[] args(Object... values) {
        Arg[] args = new Arg[values.length / 2];
        for (int i = 0; i < args.length; i++) {
            String name = (String) values[2 * i];
            Object value = values[2 * i + 1];
            args[i] = value instanceof Component part ? Arg.component(name, part) : Arg.text(name, value);
        }
        return args;
    }
}
