package net.tfminecraft.magic.blood;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/** What a mage hears and may do in their own chamber: the knife's blow, arrivals, warnings and next steps. */
class ChamberRiteTest {
  @TempDir Path temp;
  BloodFixture fx;
  final BloodListener listener = new BloodListener();
  final AtomicLong now = new AtomicLong(10_000_000_000L);
  final UUID keeper = UUID.randomUUID();
  PlayerMock mage;
  String id;
  BloodRecord record;
  BloodAltar altar;
  Block target;

  @BeforeEach
  void setup() {
    fx = new BloodFixture(temp);
    BloodFixture.loadBundled(fx.logger);
    AnimalRiteService.clock = now::get;
    AltarService.refusalClock = now::get;
    FakeHusbandry.use();
    mage = fx.player("mage");
    id = BloodFixture.id("mage");
    record = fx.record("mage", BloodStage.ANIMAL);
    target = fx.room(0, 10, 0);
    AltarService.place(mage, BloodItems.create(BloodItemKind.ALTAR, id), target);
    altar = BloodAltars.ofCharacter(id);
    knife();
    mage.teleport(new Location(fx.world, 2.5, 10, 0.5));
  }

  @AfterEach
  void cleanup() {
    AnimalRiteService.releaseAll();
    StolenClues.clear();
    FakeHusbandry.restore();
    AnimalRiteService.clock = System::currentTimeMillis;
    AltarService.refusalClock = System::currentTimeMillis;
    fx.close();
  }

  void knife() {
    mage.getInventory().setItemInMainHand(BloodItems.create(BloodItemKind.RITUAL_KNIFE, id));
  }

  <T extends LivingEntity> T animal(Class<T> type, UUID owner, double x, double z) {
    T animal = fx.world.spawn(new Location(fx.world, x, 10, z), type);
    if (owner != null) {
      FakeHusbandry.OWNERS.put(animal.getUniqueId(), List.of(new FakeHusbandry.Owner(owner, UUID.randomUUID())));
    }
    return animal;
  }

  /** A blow as the server sends it: past the first handler, and past the last unless something stopped it. */
  boolean strike(Entity damager, Entity struck) {
    var event = new EntityDamageByEntityEvent(damager, struck, EntityDamageEvent.DamageCause.ENTITY_ATTACK,
        DamageSource.builder(DamageType.PLAYER_ATTACK).build(), 3);
    listener.onStrike(event);
    if (!event.isCancelled()) {
      listener.onAnimalHit(event);
    }
    return !event.isCancelled();
  }

  void silent() {
    assertNull(mage.nextMessage());
  }

  @Test
  void theFirstBlowOfTheKnifeTiesTheAnimalAndTheNextCutsIt() {
    Cow cow = animal(Cow.class, keeper, 4.5, 3.5);
    assertFalse(strike(mage, cow));
    assertEquals("blood.animal.bind.ok", mage.nextMessage());
    assertTrue(AnimalRiteService.isBound(cow.getUniqueId()));
    assertFalse(strike(mage, cow), "the same flurry never cuts it too");
    silent();
    now.addAndGet(500);
    assertTrue(strike(mage, cow));
    assertEquals("blood.animal.cut", mage.nextMessage());
  }

  @Test
  void aBlowThatCannotTieSaysWhyAndWoundsNothing() {
    List<String> logged = new ArrayList<>();
    var ear = new java.util.logging.Handler() {
      @Override public void publish(java.util.logging.LogRecord line) { logged.add(line.getMessage()); }
      @Override public void flush() {}
      @Override public void close() {}
    };
    fx.logger.addHandler(ear);
    Cow wild = animal(Cow.class, null, 1.5, 0.5);
    assertFalse(strike(mage, wild));
    assertFalse(strike(mage, wild));
    assertEquals("blood.animal.bind.not_stolen", mage.nextMessage());
    assertEquals("blood.animal.bind.not_stolen", mage.nextMessage());
    fx.logger.removeHandler(ear);
    assertEquals(1, logged.stream().filter(line -> line.contains("Blood animal refused (not_stolen, cow "
        + wild.getUniqueId() + ")")).count(), logged::toString);

    // Any other weapon is turned aside too; the voice asks for the knife, but not at every swing.
    mage.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
    assertFalse(strike(mage, wild));
    assertFalse(strike(mage, wild));
    assertEquals("blood.animal.use_knife", mage.nextMessage());
    silent();
    now.addAndGet(3_000);
    assertFalse(strike(mage, wild));
    assertEquals("blood.animal.use_knife", mage.nextMessage());
  }

  @Test
  void everythingElseIsHitAsAlways() {
    Cow cow = animal(Cow.class, keeper, 1.5, 0.5);
    PlayerMock friend = fx.player("friend");
    assertTrue(strike(friend, cow), "someone else's blow");
    assertTrue(strike(animal(Zombie.class, null, 1.5, 1.5), cow));
    assertTrue(strike(mage, friend));
    assertTrue(strike(mage, animal(Zombie.class, null, 1.5, 1.5)));
    var item = fx.world.dropItem(mage.getLocation(), new ItemStack(Material.STONE));
    assertTrue(strike(mage, item));
    assertTrue(strike(mage, animal(Cow.class, keeper, 30.5, 0.5)), "outside the chamber");
    record.setStage(BloodStage.HUNT);
    assertTrue(strike(mage, cow));
    record.setStage(BloodStage.ANIMAL);
    BloodConfig.setEnabled(false);
    assertTrue(strike(mage, cow));
    BloodConfig.setEnabled(true);
    BloodRecords.delete(id);
    assertTrue(strike(mage, cow));
    silent();
  }

  @Test
  void whoeverBringsAnimalsHearsOnceWhetherTheStoneWantsThem() {
    AnimalRiteService.tick();
    silent();
    Cow cow = animal(Cow.class, keeper, 1.5, 0.5);
    animal(Pig.class, keeper, 2.5, 0.5);
    animal(Sheep.class, null, 3.5, 0.5);
    animal(Zombie.class, null, 3.5, 1.5);
    animal(Cow.class, keeper, 9.5, 0.5);
    AnimalRiteService.tick();
    AnimalRiteService.tick();
    AnimalRiteService.tick();
    List<String> heard = new ArrayList<>();
    for (String line = mage.nextMessage(); line != null; line = mage.nextMessage()) {
      heard.add(line);
    }
    assertEquals(List.of("blood.animal.arrived", "blood.animal.bind.not_stolen"), heard.stream().sorted().toList());

    // Nothing new is said while one lies on the stone, nor outside the chamber.
    assertEquals(AnimalRiteService.Bind.OK, AnimalRiteService.knife(mage, cow));
    assertEquals("blood.animal.bind.ok", mage.nextMessage());
    animal(Cow.class, keeper, 1.5, 2.5);
    AnimalRiteService.tick();
    silent();
    AnimalRiteService.releaseFor(mage.getUniqueId());
    mage.teleport(new Location(fx.world, 30.5, 10, 0.5));
    AnimalRiteService.tick();
    silent();
    // Back again later, it is said anew; another's bound animal is left out.
    mage.teleport(new Location(fx.world, 2.5, 10, 0.5));
    AnimalRiteService.tick();
    assertNotNull(mage.nextMessage());
  }

  @Test
  void anAnimalAnotherMageHasTiedIsNotSpokenOf() {
    PlayerMock rival = fx.player("rival");
    String rivalId = BloodFixture.id("rival");
    fx.record("rival", BloodStage.ANIMAL);
    BloodAltars.add(BloodAltar.create(rivalId, "o", fx.pocket(6, 10, 0), 0f, 1L));
    rival.getInventory().setItemInMainHand(BloodItems.create(BloodItemKind.RITUAL_KNIFE, rivalId));
    Cow cow = animal(Cow.class, keeper, 3.5, 0.5);
    assertEquals(AnimalRiteService.Bind.OK, AnimalRiteService.bind(rival, cow));
    cow.teleport(new Location(fx.world, 3.5, 10, 0.5));
    AnimalRiteService.tick();
    silent();
  }

  @Test
  void takingSomeoneElsesAnimalByTheLeadSaysOnceWhetherItIsWanted() {
    Cow cow = animal(Cow.class, keeper, 30.5, 0.5);
    AnimalRiteService.onLeash(mage, cow);
    AnimalRiteService.onLeash(mage, cow);
    assertEquals("blood.animal.wanted", mage.nextMessage());
    silent();
    AnimalRiteService.onLeash(mage, animal(Cow.class, null, 30.5, 0.5));
    AnimalRiteService.onLeash(mage, animal(Cow.class, mage.getUniqueId(), 30.5, 0.5));
    silent();
    record.setLastAnimalAt(now.get() - 1000);
    AnimalRiteService.onLeash(mage, animal(Pig.class, keeper, 30.5, 0.5));
    assertEquals("blood.animal.bind.cooldown_too_early", mage.nextMessage());
    record.setLastAnimalAt(0);
    BloodAltars.remove(altar);
    AnimalRiteService.onLeash(mage, animal(Pig.class, keeper, 30.5, 0.5));
    silent();
  }

  @Test
  void theMageIsWarnedBeforeItSlipsFreeAndBeforeSteppingTooFar() throws Exception {
    Cow cow = animal(Cow.class, keeper, 1.5, 0.5);
    AnimalRiteService.bind(mage, cow);
    now.addAndGet(19_000);
    AnimalRiteService.tick();
    silent();
    now.addAndGet(1_000);
    AnimalRiteService.tick();
    AnimalRiteService.tick();
    assertEquals("blood.animal.slipping", mage.nextMessage());
    silent();
    assertTrue(strike(mage, cow));
    assertEquals("blood.animal.cut", mage.nextMessage());
    AnimalRiteService.tick();
    silent();
    mage.teleport(new Location(fx.world, 5.7, 10, 0.5));
    AnimalRiteService.tick();
    AnimalRiteService.tick();
    assertEquals("blood.animal.stay", mage.nextMessage());
    silent();
    mage.teleport(new Location(fx.world, 6.9, 10, 0.5));
    AnimalRiteService.tick();
    assertEquals("blood.animal.left", mage.nextMessage());

    // A binding too short to warn of, and one whose mage is gone from the server.
    AnimalConfig.load(org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
        new java.io.StringReader("species: [COW]\nbind_seconds: 10\n")), fx.logger);
    mage.teleport(new Location(fx.world, 2.5, 10, 0.5));
    AnimalRiteService.bind(mage, animal(Cow.class, keeper, 1.5, 0.5));
    AnimalRiteService.tick();
    silent();
    AnimalRiteService.releaseAll();
    BloodFixture.loadBundled(fx.logger);
    AnimalRiteService.bind(mage, animal(Cow.class, keeper, 1.5, 0.5));
    now.addAndGet(21_000);
    mage.disconnect();
    AnimalRiteService.tick();
    silent();
  }

  @Test
  void itSaysHowLongItStillDrinks() {
    long day = AnimalConfig.cooldownMillis();
    for (var left : java.util.Map.of(day, "blood.animal.wait.hours", 90 * 60_000L, "blood.animal.wait.hours",
        89 * 60_000L, "blood.animal.wait.hour", 51 * 60_000L, "blood.animal.wait.hour",
        50 * 60_000L, "blood.animal.wait.minutes", 1L, "blood.animal.wait.minutes",
        -5L, "blood.animal.wait.minutes").entrySet()) {
      record.setLastAnimalAt(now.get() - day + left.getKey());
      assertEquals(left.getValue(), AnimalRiteService.wait(record), left.getKey().toString());
    }
  }

  @Test
  void touchingTheStoneSaysWhatItWaitsFor() {
    record.addSpecies("pig");
    AltarService.touch(mage, altar);
    assertEquals("blood.altar.touch.animal", mage.nextMessage());
    assertEquals("blood.altar.next.ready", mage.nextMessage());
    assertEquals("blood.altar.next.given", mage.nextMessage());
    record.setLastAnimalAt(now.get() - 1000);
    AltarService.touch(mage, altar);
    mage.nextMessage();
    assertEquals("blood.altar.next.cooldown", mage.nextMessage());
    mage.nextMessage();
    record.setLastAnimalAt(0);
    Cow cow = animal(Cow.class, keeper, 1.5, 0.5);
    AnimalRiteService.bind(mage, cow);
    AltarService.touch(mage, altar);
    mage.nextMessage();
    assertEquals("blood.altar.next.bound", mage.nextMessage());
    mage.nextMessage();
    strike(mage, cow);
    mage.nextMessage();
    AltarService.touch(mage, altar);
    assertEquals("blood.altar.touch.animal", mage.nextMessage());
    silent();
    record.setStage(BloodStage.CHOICE);
    AltarService.touch(mage, altar);
    assertEquals("blood.altar.touch.choice", mage.nextMessage());
    silent();
  }

  @Test
  void theNumberOfKindsLeftIsFilledIn() {
    fx.messages.when(() -> net.tfminecraft.magic.Messages.getRaw("blood.altar.next.ready")).thenReturn("{god}Left: {left}");
    WhisperService.tell(mage, "blood.altar.next.ready", "left", "6");
    assertTrue(mage.nextMessage().replaceAll("§x(§.){6}|§.", "").contains("Left: 6"));
  }

  @Test
  void anAnimalKilledLooseInTheChamberIsSaidToBeWasted() {
    AnimalRiteService.onDeath(death(animal(Cow.class, keeper, 1.5, 0.5), mage));
    assertEquals("blood.animal.spoiled", mage.nextMessage());
    AnimalRiteService.onDeath(death(animal(Cow.class, keeper, 30.5, 0.5), mage));
    AnimalRiteService.onDeath(death(animal(Zombie.class, null, 1.5, 0.5), mage));
    AnimalRiteService.onDeath(death(animal(Cow.class, keeper, 1.5, 0.5), null));
    silent();
  }

  EntityDeathEvent death(LivingEntity animal, PlayerMock killer) {
    ((org.mockbukkit.mockbukkit.entity.LivingEntityMock) animal).setKiller(killer);
    return new EntityDeathEvent(animal, DamageSource.builder(DamageType.GENERIC).build(), new ArrayList<>(), 5);
  }
}
