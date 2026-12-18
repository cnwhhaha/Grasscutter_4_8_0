package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.mongodb.client.*;
import com.mongodb.client.model.UpdateOneModel;
import dev.morphia.Datastore;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.reliquary.*;
import emu.grasscutter.database.*;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.utils.JsonUtils;
import it.unimi.dsi.fastutil.ints.*;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.bson.Document;
import org.junit.jupiter.api.*;

class ReliquaryAffixesV60Test {
    static final String[] DEPOTS = {
        "relicRandomMainPropDepot", "relicMainPropDepot", "relicAffixDepot"
    };
    static final Map<String, Object> previousDepots = new HashMap<>();
    static Int2ObjectMap<ItemData> items;
    static Int2ObjectMap<ReliquaryAffixData> affixes;
    static Int2ObjectMap<ReliquaryMainPropData> mains;

    @BeforeAll
    static void loadResources() throws Exception {
        assertNotNull(emu.grasscutter.Grasscutter.getConfig());
        items = new Int2ObjectOpenHashMap<>(GameData.getItemDataMap());
        affixes = new Int2ObjectOpenHashMap<>(GameData.getReliquaryAffixDataMap());
        mains = new Int2ObjectOpenHashMap<>(GameData.getReliquaryMainPropDataMap());
        for (String name : DEPOTS) {
            var field = GameDepot.class.getDeclaredField(name);
            field.setAccessible(true);
            previousDepots.put(name, field.get(null));
            set(null, GameDepot.class, name, new Int2ObjectOpenHashMap<>());
        }
        GameData.getReliquaryAffixDataMap().clear();
        GameData.getReliquaryMainPropDataMap().clear();
        for (var row :
                JsonUtils.loadToList(
                        Path.of("resources/ExcelBinOutput/ReliquaryAffixExcelConfigData.json"),
                        ReliquaryAffixData.class)) {
            row.onLoad();
            GameData.getReliquaryAffixDataMap().put(row.getId(), row);
        }
        for (var row :
                JsonUtils.loadToList(
                        Path.of("resources/ExcelBinOutput/ReliquaryMainPropExcelConfigData.json"),
                        ReliquaryMainPropData.class))
            GameData.getReliquaryMainPropDataMap().put(row.getId(), row);
        for (var row :
                JsonUtils.loadToList(
                        Path.of("resources/ExcelBinOutput/ReliquaryExcelConfigData.json"), ItemData.class)) {
            row.onLoad();
            GameData.getItemDataMap().put(row.getId(), row);
        }
        GameDepot.load();
    }

    @AfterAll
    static void restoreResources() throws Exception {
        GameData.getItemDataMap().clear();
        GameData.getItemDataMap().putAll(items);
        GameData.getReliquaryAffixDataMap().clear();
        GameData.getReliquaryAffixDataMap().putAll(affixes);
        GameData.getReliquaryMainPropDataMap().clear();
        GameData.getReliquaryMainPropDataMap().putAll(mains);
        for (var entry : previousDepots.entrySet())
            set(null, GameDepot.class, entry.getKey(), entry.getValue());
    }

    @Test
    void realClientResourcesProduceThreeOrFourDistinctSubstats() {
        for (int id : new int[] {51513, 51514}) {
            for (int i = 0; i < 20; i++) {
                var item = new GameItem(id);
                assertEquals(
                        GameData.getItemDataMap().get(id).getAppendPropNum(),
                        item.getAppendPropIdList().size());
                var types =
                        item.getAppendPropIdList().stream()
                                .map(x -> GameData.getReliquaryAffixDataMap().get(x).getFightProp())
                                .toList();
                assertEquals(types.size(), new HashSet<>(types).size());
                assertFalse(
                        types.contains(
                                GameData.getReliquaryMainPropDataMap().get(item.getMainPropId()).getFightProp()));
            }
        }
    }

    @Test
    void missingRollWeightsAreFilledButExplicitResourceWeightsStayIntact() {
        var custom =
                new Gson()
                        .fromJson(
                                "{\"id\":1,\"depotId\":501,\"propType\":\"FIGHT_PROP_CRITICAL\",\"weight\":17,\"upgradeWeight\":23}",
                                ReliquaryAffixData.class);
        custom.onLoad();
        assertEquals(17, custom.getWeight());
        assertEquals(23, custom.getUpgradeWeight());
        var disabled =
                new Gson()
                        .fromJson(
                                "{\"propType\":\"FIGHT_PROP_CRITICAL\",\"weight\":0,\"upgradeWeight\":0}",
                                ReliquaryAffixData.class);
        disabled.onLoad();
        assertEquals(0, disabled.getWeight());
        assertEquals(0, disabled.getUpgradeWeight());
        assertTrue(
                GameData.getReliquaryAffixDataMap().values().stream()
                        .allMatch(x -> x.getWeight() > 0 && x.getUpgradeWeight() > 0));
    }

    @Test
    void upgradingAddsAValidRollToAnExistingSubstat() {
        var item = new GameItem(51514);
        var types =
                new HashSet<>(
                        item.getAppendPropIdList().stream()
                                .map(x -> GameData.getReliquaryAffixDataMap().get(x).getFightProp())
                                .toList());
        item.addAppendProp();
        assertEquals(5, item.getAppendPropIdList().size());
        assertTrue(
                types.contains(
                        GameData.getReliquaryAffixDataMap()
                                .get(item.getAppendPropIdList().get(4))
                                .getFightProp()));
    }

    @Test
    void emptyLevelTwentyArtifactIsRepairedOnceWithItsPastUpgradeRolls() {
        var item = new GameItem(51514);
        item.getAppendPropIdList().clear();
        item.setLevel(21);
        item.setLocked(true);
        int main = item.getMainPropId();
        assertTrue(item.repairMissingReliquaryAffixes());
        assertEquals(9, item.getAppendPropIdList().size());
        var saved = List.copyOf(item.getAppendPropIdList());
        assertFalse(item.repairMissingReliquaryAffixes());
        assertEquals(saved, item.getAppendPropIdList());
        assertEquals(main, item.getMainPropId());
        assertEquals(21, item.getLevel());
        assertTrue(item.isLocked());
    }

    @Test
    void existingCustomStatsAndZeroStatDefinitionsArePreserved() {
        var custom = new GameItem(51514);
        custom.getAppendPropIdList().clear();
        custom.getAppendPropIdList().add(501204);
        assertFalse(custom.repairMissingReliquaryAffixes());
        assertEquals(List.of(501204), custom.getAppendPropIdList());
        var zero = new GameItem(51510);
        assertFalse(zero.repairMissingReliquaryAffixes());
        assertTrue(zero.getAppendPropIdList().isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void repairPersistenceSnapshotsOnlySubstatsAndGuardsAgainstReplacingExistingRolls()
            throws Exception {
        var old = DatabaseManager.getGameDatastore();
        var captured = new java.util.concurrent.atomic.AtomicReference<UpdateOneModel<Document>>();
        var done = new CountDownLatch(1);
        var collection =
                (MongoCollection<Document>)
                        Proxy.newProxyInstance(
                                MongoCollection.class.getClassLoader(),
                                new Class<?>[] {MongoCollection.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("bulkWrite")) {
                                        captured.set((UpdateOneModel<Document>) ((List<?>) args[0]).get(0));
                                        done.countDown();
                                    }
                                    return null;
                                });
        var database =
                (MongoDatabase)
                        Proxy.newProxyInstance(
                                MongoDatabase.class.getClassLoader(),
                                new Class<?>[] {MongoDatabase.class},
                                (proxy, method, args) ->
                                        method.getName().equals("getCollection") ? collection : null);
        var datastore =
                (Datastore)
                        Proxy.newProxyInstance(
                                Datastore.class.getClassLoader(),
                                new Class<?>[] {Datastore.class},
                                (proxy, method, args) -> method.getName().equals("getDatabase") ? database : null);
        try {
            set(null, DatabaseManager.class, "gameDatastore", datastore);
            var item = new GameItem(51514);
            set(item, GameItem.class, "id", new org.bson.types.ObjectId());
            var expected = List.copyOf(item.getAppendPropIdList());
            DatabaseHelper.saveReliquaryAffixRepairs(List.of(item));
            item.getAppendPropIdList().clear();
            assertTrue(done.await(5, TimeUnit.SECONDS));
            var update = (Document) captured.get().getUpdate();
            assertEquals(Set.of("$set"), update.keySet());
            assertEquals(new Document("appendPropIdList", expected), update.get("$set"));
            var filter = (Document) captured.get().getFilter();
            assertEquals(item.getObjectId(), filter.get("_id"));
            var guard = filter.getList("$and", Document.class).get(0).getList("$or", Document.class);
            assertEquals(new Document("appendPropIdList", new Document("$size", 0)), guard.get(0));
            assertEquals(new Document("appendPropIdList", null), guard.get(1));
        } finally {
            set(null, DatabaseManager.class, "gameDatastore", old);
        }
    }
}
