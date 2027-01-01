package com.maidoverdrive.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

/**
 * World-level SavedData storing bounded household records with zero per-tick cost:
 * - Funny/notable master deaths ring buffer (MAX_DEATHS = 10 per player)
 * - Household Chronicle milestones (MAX_CHRONICLE = 64)
 * - Notice Board Activity Feed (MAX_ACTIVITY = 40)
 * - Lifetime household work statistics
 */
public class HouseholdSavedData extends SavedData {
    private static final String DATA_NAME = "maidoverdrive_household_data";
    public static final int MAX_DEATHS_PER_PLAYER = 10;
    public static final int MAX_CHRONICLE = 64;
    public static final int MAX_ACTIVITY = 40;

    public record MasterDeathRecord(long gameTime, String playerName, String damageId,
                                    String heldItem, String biome, String snarkyQuote) {}

    public record ChronicleEntry(long gameTime, String category, String text) {}

    public record ActivityEntry(long gameTime, String maidName, String message) {}

    private final Map<UUID, List<MasterDeathRecord>> deathsByPlayer = new HashMap<>();
    private final List<ChronicleEntry> chronicle = new ArrayList<>();
    private final List<ActivityEntry> activityFeed = new ArrayList<>();

    private long logsFelled = 0;
    private long oresMined = 0;
    private long blocksRepaired = 0;
    private long itemsSorted = 0;
    private long trashCleaned = 0;
    private long tradesCompleted = 0;

    public static HouseholdSavedData get(ServerLevel level) {
        ServerLevel overworld = level.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(
                HouseholdSavedData::load,
                HouseholdSavedData::new,
                DATA_NAME
        );
    }

    public static HouseholdSavedData load(CompoundTag tag) {
        HouseholdSavedData data = new HouseholdSavedData();
        data.logsFelled = tag.getLong("LogsFelled");
        data.oresMined = tag.getLong("OresMined");
        data.blocksRepaired = tag.getLong("BlocksRepaired");
        data.itemsSorted = tag.getLong("ItemsSorted");
        data.trashCleaned = tag.getLong("TrashCleaned");
        data.tradesCompleted = tag.getLong("TradesCompleted");

        if (tag.contains("Deaths", Tag.TAG_COMPOUND)) {
            CompoundTag deathsTag = tag.getCompound("Deaths");
            for (String key : deathsTag.getAllKeys()) {
                try {
                    UUID uuid = UUID.fromString(key);
                    ListTag list = deathsTag.getList(key, Tag.TAG_COMPOUND);
                    List<MasterDeathRecord> records = new ArrayList<>();
                    for (int i = 0; i < list.size(); i++) {
                        CompoundTag r = list.getCompound(i);
                        records.add(new MasterDeathRecord(
                                r.getLong("Time"),
                                r.getString("Player"),
                                r.getString("Damage"),
                                r.getString("Held"),
                                r.getString("Biome"),
                                r.getString("Quote")
                        ));
                    }
                    data.deathsByPlayer.put(uuid, records);
                } catch (IllegalArgumentException ignored) {}
            }
        }

        if (tag.contains("Chronicle", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Chronicle", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag c = list.getCompound(i);
                data.chronicle.add(new ChronicleEntry(
                        c.getLong("Time"),
                        c.getString("Cat"),
                        c.getString("Text")
                ));
            }
        }

        if (tag.contains("Activity", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Activity", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag a = list.getCompound(i);
                data.activityFeed.add(new ActivityEntry(
                        a.getLong("Time"),
                        a.getString("Maid"),
                        a.getString("Msg")
                ));
            }
        }

        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLong("LogsFelled", logsFelled);
        tag.putLong("OresMined", oresMined);
        tag.putLong("BlocksRepaired", blocksRepaired);
        tag.putLong("ItemsSorted", itemsSorted);
        tag.putLong("TrashCleaned", trashCleaned);
        tag.putLong("TradesCompleted", tradesCompleted);

        CompoundTag deathsTag = new CompoundTag();
        for (Map.Entry<UUID, List<MasterDeathRecord>> entry : deathsByPlayer.entrySet()) {
            ListTag list = new ListTag();
            for (MasterDeathRecord r : entry.getValue()) {
                CompoundTag rt = new CompoundTag();
                rt.putLong("Time", r.gameTime());
                rt.putString("Player", r.playerName());
                rt.putString("Damage", r.damageId());
                rt.putString("Held", r.heldItem());
                rt.putString("Biome", r.biome());
                rt.putString("Quote", r.snarkyQuote());
                list.add(rt);
            }
            deathsTag.put(entry.getKey().toString(), list);
        }
        tag.put("Deaths", deathsTag);

        ListTag chronicleList = new ListTag();
        for (ChronicleEntry c : chronicle) {
            CompoundTag ct = new CompoundTag();
            ct.putLong("Time", c.gameTime());
            ct.putString("Cat", c.category());
            ct.putString("Text", c.text());
            chronicleList.add(ct);
        }
        tag.put("Chronicle", chronicleList);

        ListTag actList = new ListTag();
        for (ActivityEntry a : activityFeed) {
            CompoundTag at = new CompoundTag();
            at.putLong("Time", a.gameTime());
            at.putString("Maid", a.maidName());
            at.putString("Msg", a.message());
            actList.add(at);
        }
        tag.put("Activity", actList);

        return tag;
    }

    public void recordMasterDeath(UUID playerId, MasterDeathRecord record) {
        List<MasterDeathRecord> list = deathsByPlayer.computeIfAbsent(playerId, k -> new ArrayList<>());
        list.add(record);
        while (list.size() > MAX_DEATHS_PER_PLAYER) {
            list.remove(0);
        }
        setDirty();
    }

    public List<MasterDeathRecord> getDeaths(UUID playerId) {
        List<MasterDeathRecord> list = deathsByPlayer.get(playerId);
        return list == null ? List.of() : Collections.unmodifiableList(list);
    }

    public Optional<MasterDeathRecord> getRandomDeath(UUID playerId, Random rng) {
        List<MasterDeathRecord> list = deathsByPlayer.get(playerId);
        if (list == null || list.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(list.get(rng.nextInt(list.size())));
    }

    public void addChronicleEntry(long gameTime, String category, String text) {
        chronicle.add(new ChronicleEntry(gameTime, category, text));
        while (chronicle.size() > MAX_CHRONICLE) {
            chronicle.remove(0);
        }
        setDirty();
    }

    public List<ChronicleEntry> getChronicle() {
        return Collections.unmodifiableList(chronicle);
    }

    public void addActivity(long gameTime, String maidName, String message) {
        activityFeed.add(new ActivityEntry(gameTime, maidName, message));
        while (activityFeed.size() > MAX_ACTIVITY) {
            activityFeed.remove(0);
        }
        setDirty();
    }

    public List<ActivityEntry> getActivityFeed() {
        return Collections.unmodifiableList(activityFeed);
    }

    public void incrementLogsFelled(long amount) { logsFelled += amount; setDirty(); }
    public void incrementOresMined(long amount) { oresMined += amount; setDirty(); }
    public void incrementBlocksRepaired(long amount) { blocksRepaired += amount; setDirty(); }
    public void incrementItemsSorted(long amount) { itemsSorted += amount; setDirty(); }
    public void incrementTrashCleaned(long amount) { trashCleaned += amount; setDirty(); }
    public void incrementTradesCompleted(long amount) { tradesCompleted += amount; setDirty(); }

    public long getLogsFelled() { return logsFelled; }
    public long getOresMined() { return oresMined; }
    public long getBlocksRepaired() { return blocksRepaired; }
    public long getItemsSorted() { return itemsSorted; }
    public long getTrashCleaned() { return trashCleaned; }
    public long getTradesCompleted() { return tradesCompleted; }
}
