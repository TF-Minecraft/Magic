package net.tfminecraft.magic;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.regex.Pattern;
import net.tfminecraft.tlibs.feedback.*;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.extension.*;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/** What players and the console were told in this test. It also fails a test that left a placeholder empty. */
public final class Said implements BeforeEachCallback, AfterEachCallback {
  private static final Pattern PLACEHOLDER = Pattern.compile("\\{[a-z_]+}");
  private static final Map<CommandSender, Integer> READ = new IdentityHashMap<>();
  private static SentMessages sent;

  @Override
  public void beforeEach(ExtensionContext context) {
    READ.clear();
    sent = SentMessages.record();
  }

  @Override
  public void afterEach(ExtensionContext context) {
    List<SentMessages.Sent> all = sent.all();
    sent.close();
    for (SentMessages.Sent one : all) {
      assertFalse(PLACEHOLDER.matcher(one.message().plain()).find(), one.toString());
    }
  }

  /** The next message to this sender that no earlier call returned, or null. */
  public static Message nextMessage(CommandSender to) {
    List<Message> all = sent.all().stream().filter(one -> one.to() == to).map(SentMessages.Sent::message).toList();
    int index = READ.getOrDefault(to, 0);
    if (index >= all.size()) return null;
    READ.put(to, index + 1);
    return all.get(index);
  }

  /** The key of {@link #nextMessage}, or else the next line sent in magic's own colours. */
  public static String next(CommandSender to) {
    Message message = nextMessage(to);
    if (message != null) return key(message);
    return to instanceof PlayerMock player ? player.nextMessage() : null;
  }

  public static void keys(CommandSender to, String... keys) {
    List<String> all = new ArrayList<>();
    for (String key = next(to); key != null; key = next(to)) all.add(key);
    assertEquals(List.of(keys), all);
  }

  /** Exactly this text, with this type. */
  public static void as(MessageType type, CommandSender to, String text) {
    sent.assertSent(to, type, text);
  }

  private static String key(Message message) {
    try {
      var id = Message.class.getDeclaredMethod("id");
      id.setAccessible(true);
      String full = (String) id.invoke(message);
      return full.substring(full.indexOf(':') + 1);
    } catch (ReflectiveOperationException changed) {
      throw new AssertionError(changed);
    }
  }
}
