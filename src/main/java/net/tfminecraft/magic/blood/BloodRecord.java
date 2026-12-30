package net.tfminecraft.magic.blood;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** One character's blood path, saved as data/bloodmagic/characters/&lt;characterId&gt;.json. */
public final class BloodRecord {

    private String characterId;
    private String ownerUuid;
    private BloodStage stage = BloodStage.NONE;
    private BloodPath path = BloodPath.NONE;
    /** Hidden whisper meter, 0 and up. */
    private double whisper;
    /** Index of the next voice line for the current stage. */
    private int whisperLine;
    /** Animal species already sacrificed, lower-case entity type keys. */
    private List<String> species = new ArrayList<>();
    /** Sacrificed animals by whose they were: account ids, or guild:id for a guild's. */
    private Map<String, Integer> robbed = new HashMap<>();
    private long lastAnimalAt;
    private String altarId;
    private int huntPoints;
    private int finalsDone;
    /** Account of the last character sacrificed, so the same player is never taken twice in a row. */
    private String lastVictimAccount;
    /** Every character sacrificed at the altar, oldest first. */
    private List<Sacrifice> sacrifices = new ArrayList<>();
    /** Final targets still to come, least close first; the first is the one named now. */
    private List<String> finalTargets = new ArrayList<>();
    /** No final target is named before this time (after a failed sacrifice). */
    private long nextFinalAt;
    /** A failed sacrifice whose backlash waits for the mage to be where the voices reach them. */
    private boolean pendingBacklash;
    /** A newly named final target the voices have not told the mage yet (they wait for the chamber). */
    private boolean pendingNaming;
    /** The path's artefacts handed out so far, one id per place (see {@link BloodArtefacts}). */
    private List<String> artefacts = new ArrayList<>();
    /** Charge each artefact holds (by id), filled in the altar's pool and drawn by meditation. */
    private Map<String, Double> charges = new HashMap<>();
    /** Artefacts charging in the pool, given back once done (also after a restart). */
    private List<String> pending = new ArrayList<>();
    /** Blood resonance, drawn from charged artefacts in meditation. */
    private double resonance;
    /** Blood in the altar's pool once the path is complete; null until then (a full pool). */
    private Double pool;
    /** The UTC day (days since the epoch) ownAnimalWhisper counts for. */
    private long ownAnimalDay;
    /** Whisper gained on ownAnimalDay from killing the character's own animals (the daily cap). */
    private double ownAnimalWhisper;
    /** Gifts the mage needs but does not carry (item kind), and since when. */
    private Map<String, Long> missing = new HashMap<>();
    /** The lastAnimalAt whose rest the mage has been told is over. */
    private long thirstToldFor;

    /**
     * One character sacrificed at the altar. rank: the victim's closeness rank when taken (1 = closest),
     * 0 for a stranger or a record from before ranks were kept.
     */
    public record Sacrifice(String character, String account, String stage, int points, long at, int rank) {
        public Sacrifice(String character, String account, String stage, int points, long at) {
            this(character, account, stage, points, at, 0);
        }
    }

    public BloodRecord() {}

    public static BloodRecord create(String characterId, String ownerUuid) {
        BloodRecord record = new BloodRecord();
        record.characterId = characterId;
        record.ownerUuid = ownerUuid;
        return record;
    }

    /** Repairs fields a hand edit or an older file may have left empty. */
    public void normalize() {
        if (stage == null) {
            stage = BloodStage.NONE;
        }
        if (path == null) {
            path = BloodPath.NONE;
        }
        if (species == null) {
            species = new ArrayList<>();
        }
        if (robbed == null) {
            robbed = new HashMap<>();
        }
        robbed.values().removeIf(count -> count == null || count <= 0);
        if (sacrifices == null) {
            sacrifices = new ArrayList<>();
        }
        if (finalTargets == null) {
            finalTargets = new ArrayList<>();
        }
        if (artefacts == null) {
            artefacts = new ArrayList<>();
        }
        if (charges == null) {
            charges = new HashMap<>();
        }
        charges.values().removeIf(charge -> charge == null || charge.isNaN() || charge <= 0);
        if (pending == null) {
            pending = new ArrayList<>();
        }
        if (missing == null) {
            missing = new HashMap<>();
        }
        missing.values().removeIf(Objects::isNull);
        if (resonance < 0 || Double.isNaN(resonance)) {
            resonance = 0;
        }
        if (pool != null && (pool.isNaN() || pool < 0)) {
            pool = 0.0;
        }
        if (whisper < 0 || Double.isNaN(whisper)) {
            whisper = 0;
        }
        if (ownAnimalWhisper < 0 || Double.isNaN(ownAnimalWhisper)) {
            ownAnimalWhisper = 0;
        }
        whisperLine = Math.max(0, whisperLine);
        huntPoints = Math.max(0, huntPoints);
        finalsDone = Math.max(0, finalsDone);
        if (altarId != null && altarId.isBlank()) {
            altarId = null;
        }
    }

    public String getCharacterId() {
        return characterId;
    }

    public void setCharacterId(String characterId) {
        this.characterId = characterId;
    }

    public String getOwnerUuid() {
        return ownerUuid;
    }

    public BloodStage getStage() {
        return stage;
    }

    /** Moves to a stage and restarts its voice lines. */
    public void setStage(BloodStage stage) {
        if (this.stage != stage) {
            whisperLine = 0;
        }
        this.stage = stage;
    }

    public BloodPath getPath() {
        return path;
    }

    public void setPath(BloodPath path) {
        this.path = path;
    }

    public double getWhisper() {
        return whisper;
    }

    /** Whisper own animals gave on this UTC day; 0 for any other day. */
    public double getOwnAnimalWhisper(long day) {
        return day == ownAnimalDay ? ownAnimalWhisper : 0;
    }

    /** Counts whisper from own animals toward this UTC day's cap, starting afresh on a new day. */
    public void addOwnAnimalWhisper(long day, double amount) {
        if (day != ownAnimalDay) {
            ownAnimalDay = day;
            ownAnimalWhisper = 0;
        }
        ownAnimalWhisper += amount;
    }

    /** Drops an earlier day's own-animal count, so the record can empty out; true when one was dropped. */
    public boolean forgetOwnAnimalWhisperBefore(long day) {
        if (ownAnimalWhisper <= 0 || ownAnimalDay >= day) {
            return false;
        }
        ownAnimalWhisper = 0;
        return true;
    }

    public void setWhisper(double whisper) {
        this.whisper = Math.max(0, whisper);
    }

    public int getWhisperLine() {
        return whisperLine;
    }

    public void setWhisperLine(int whisperLine) {
        this.whisperLine = Math.max(0, whisperLine);
    }

    public List<String> getSpecies() {
        return species;
    }

    public boolean hasSpecies(String key) {
        return key != null && species.contains(key.toLowerCase(Locale.ROOT));
    }

    public void addSpecies(String key) {
        if (key != null && !hasSpecies(key)) {
            species.add(key.toLowerCase(Locale.ROOT));
        }
    }

    /** How many animals of this owner were sacrificed. */
    public int getRobbed(String owner) {
        return robbed.getOrDefault(owner, 0);
    }

    public void addRobbed(String owner) {
        robbed.merge(owner, 1, Integer::sum);
    }

    public long getLastAnimalAt() {
        return lastAnimalAt;
    }

    public void setLastAnimalAt(long lastAnimalAt) {
        this.lastAnimalAt = lastAnimalAt;
    }

    long getThirstToldFor() {
        return thirstToldFor;
    }

    void setThirstToldFor(long thirstToldFor) {
        this.thirstToldFor = thirstToldFor;
    }

    Map<String, Long> getMissing() {
        return missing;
    }

    public String getAltarId() {
        return altarId;
    }

    public void setAltarId(String altarId) {
        this.altarId = altarId;
    }

    public int getHuntPoints() {
        return huntPoints;
    }

    public void setHuntPoints(int huntPoints) {
        this.huntPoints = Math.max(0, huntPoints);
    }

    public int getFinalsDone() {
        return finalsDone;
    }

    public void setFinalsDone(int finalsDone) {
        this.finalsDone = Math.max(0, finalsDone);
    }

    public String getLastVictimAccount() {
        return lastVictimAccount;
    }

    public void setLastVictimAccount(String lastVictimAccount) {
        this.lastVictimAccount = lastVictimAccount;
    }

    public List<Sacrifice> getSacrifices() {
        return sacrifices;
    }

    public List<String> getFinalTargets() {
        return finalTargets;
    }

    /** The final target named now, or null. */
    public String currentTarget() {
        return finalTargets.isEmpty() ? null : finalTargets.get(0);
    }

    public long getNextFinalAt() {
        return nextFinalAt;
    }

    public void setNextFinalAt(long nextFinalAt) {
        this.nextFinalAt = nextFinalAt;
    }

    public boolean isPendingBacklash() {
        return pendingBacklash;
    }

    public void setPendingBacklash(boolean pendingBacklash) {
        this.pendingBacklash = pendingBacklash;
    }

    public boolean isPendingNaming() {
        return pendingNaming;
    }

    public void setPendingNaming(boolean pendingNaming) {
        this.pendingNaming = pendingNaming;
    }

    public List<String> getArtefacts() {
        return artefacts;
    }

    /** The charge an artefact holds; 0 for none. */
    public double getCharge(String id) {
        return charges.getOrDefault(id, 0.0);
    }

    public void setCharge(String id, double charge) {
        if (charge > 0) {
            charges.put(id, charge);
        } else {
            charges.remove(id);
        }
    }

    /** Drops the charge of every artefact but these. */
    public void keepCharges(Collection<String> ids) {
        charges.keySet().retainAll(ids);
    }

    public List<String> getPending() {
        return pending;
    }

    public double getResonance() {
        return resonance;
    }

    public void setResonance(double resonance) {
        this.resonance = Math.max(0, resonance);
    }

    /** The pool's blood, or null while it was never measured (full). */
    public Double getPool() {
        return pool;
    }

    public void setPool(Double pool) {
        this.pool = pool == null ? null : Math.max(0, pool);
    }

    /** True when the record carries nothing worth keeping on disk. */
    public boolean isEmpty() {
        return stage == BloodStage.NONE && path == BloodPath.NONE && whisper <= 0
                && species.isEmpty() && altarId == null && huntPoints == 0 && finalsDone == 0
                && sacrifices.isEmpty() && finalTargets.isEmpty() && !pendingBacklash && !pendingNaming
                && artefacts.isEmpty() && charges.isEmpty() && pending.isEmpty() && resonance <= 0
                && pool == null && ownAnimalWhisper <= 0;
    }
}
