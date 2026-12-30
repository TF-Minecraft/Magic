package net.tfminecraft.magic.blood;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class BloodGiftsTest {
  static final long HOUR = 3_600_000L;
  @TempDir Path temp;
  BloodFixture fx;
  PlayerMock mage;
  BloodRecord record;
  final AtomicLong now = new AtomicLong(1_000 * HOUR);

  @BeforeEach
  void setup() {
    fx = new BloodFixture(temp);
    mage = fx.player("mage");
    record = fx.record("mage", BloodStage.ANIMAL);
    BloodGifts.clock = now::get;
    AnimalRiteService.clock = now::get;
  }

  @AfterEach
  void cleanup() {
    BloodGifts.clock = System::currentTimeMillis;
    AnimalRiteService.clock = System::currentTimeMillis;
    fx.close();
  }

  ItemStack item(BloodItemKind kind, String owner) {
    return BloodItems.create(kind, BloodFixture.id(owner));
  }

  void after(long hours) {
    now.addAndGet(hours * HOUR);
    BloodGifts.tick(mage, record);
  }

  @Test
  void whatIsLostComesBackAfterADay() {
    // Neither a stranger's knife nor a plain one counts.
    mage.getInventory().addItem(item(BloodItemKind.RITUAL_KNIFE, "other"), new ItemStack(Material.IRON_SWORD));
    BloodGifts.tick(mage, record);
    assertEquals(2, record.getMissing().size());
    after(23);
    assertNull(mage.nextMessage());
    after(1);
    assertEquals("blood.gift_returns.altar", mage.nextMessage());
    assertEquals("blood.gift_returns.ritual_knife", mage.nextMessage());
    assertNull(mage.nextMessage());
    assertTrue(record.getMissing().isEmpty());
    after(100);
    assertNull(mage.nextMessage(), "both are carried now");
  }

  @Test
  void whereverTheMageKeepsItItIsNotLost() {
    BloodAltars.add(BloodAltar.create(BloodFixture.id("mage"), "o", fx.pocket(0, 10, 0), 0f, 1L));
    BloodGifts.tick(mage, record);
    assertEquals(java.util.Set.of("ritual_knife"), record.getMissing().keySet(), "their stone stands");
    mage.getEnderChest().addItem(item(BloodItemKind.RITUAL_KNIFE, "mage"));
    after(30);
    assertTrue(record.getMissing().isEmpty());
    mage.getEnderChest().clear();
    mage.setItemOnCursor(item(BloodItemKind.RITUAL_KNIFE, "mage"));
    after(30);
    assertTrue(record.getMissing().isEmpty());
    assertNull(mage.nextMessage());
  }

  @Test
  void itWaitsForRoomAndForTheLiving() {
    BloodAltars.add(BloodAltar.create(BloodFixture.id("mage"), "o", fx.pocket(0, 10, 0), 0f, 1L));
    record.setStage(BloodStage.HUNT);
    BloodGifts.tick(mage, record);
    for (int slot = 0; slot < mage.getInventory().getSize(); slot++) {
      mage.getInventory().setItem(slot, new ItemStack(Material.DIRT, 64));
    }
    after(25);
    assertNull(mage.nextMessage());
    mage.getInventory().setItem(3, null);
    mage.setHealth(0);
    while (mage.nextMessage() != null) { }
    after(1);
    assertNull(mage.nextMessage());
    mage.respawn();
    mage.getInventory().setItem(3, null);
    after(1);
    assertEquals("blood.gift_returns.blood_knife", mage.nextMessage());
    assertTrue(fx.world.getEntitiesByClass(org.bukkit.entity.Item.class).stream()
        .noneMatch(dropped -> BloodItems.kind(dropped.getItemStack()) != null));
  }

  @Test
  void switchedOffOrBeforeTheGiftNothingIsGiven() throws Exception {
    record.setStage(BloodStage.WHISPERED);
    BloodGifts.tick(mage, record);
    assertTrue(record.getMissing().isEmpty());
    record.setStage(BloodStage.ANIMAL);
    Files.writeString(temp.resolve("s.yml"), "enabled: true\ngifts:\n  return_hours: 0\n");
    assertTrue(BloodConfig.load(temp.resolve("s.yml").toFile(), fx.logger));
    BloodGifts.tick(mage, record);
    after(500);
    assertTrue(record.getMissing().isEmpty());
    assertNull(mage.nextMessage());
  }

  @Test
  void onceItsRestIsOverTheStoneSaysSo() throws Exception {
    mage.getInventory().addItem(item(BloodItemKind.RITUAL_KNIFE, "mage"), item(BloodItemKind.ALTAR, "mage"));
    BloodGifts.tick(mage, record);
    assertNull(mage.nextMessage(), "nothing given yet");
    record.setLastAnimalAt(now.get());
    after(23);
    assertNull(mage.nextMessage());
    after(1);
    assertEquals("blood.animal.thirsty", mage.nextMessage());
    after(1);
    assertNull(mage.nextMessage());
    // Without a rest between two there is nothing to say.
    Files.writeString(temp.resolve("s.yml"), "enabled: true\nanimal:\n  cooldown_hours: 0\n");
    assertTrue(BloodConfig.load(temp.resolve("s.yml").toFile(), fx.logger));
    record.setLastAnimalAt(now.get());
    after(1);
    assertNull(mage.nextMessage());
    assertEquals(record.getLastAnimalAt(), record.getThirstToldFor());
  }

  @Test
  void theMinuteTickLooksAfterThem() {
    WhisperService.tick(WhisperServiceTest.minute(1));
    assertEquals(2, record.getMissing().size());
  }

  @Test
  void aFileWithoutTheListIsRepaired() {
    BloodRecord read = new com.google.gson.Gson().fromJson("{\"missing\": null}", BloodRecord.class);
    read.normalize();
    assertTrue(read.getMissing().isEmpty());
    read = new com.google.gson.Gson().fromJson("{\"missing\": {\"altar\": null, \"ritual_knife\": 5}}", BloodRecord.class);
    read.normalize();
    assertEquals(java.util.Map.of("ritual_knife", 5L), read.getMissing());
  }
}
