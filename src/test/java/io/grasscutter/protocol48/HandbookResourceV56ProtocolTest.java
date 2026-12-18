package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;

import com.google.gson.*;
import com.google.protobuf.Message;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.data.common.PointData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.dungeon.*;
import emu.grasscutter.data.excels.world.WorldAreaData;
import emu.grasscutter.game.world.*;
import emu.grasscutter.scripts.ScriptLoader;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;

class HandbookResourceV56ProtocolTest extends HandbookListsProtocolTest {
    Map<Integer, WorldAreaData> areas;
    Map<Integer, DailyDungeonData> dailyTables;
    int day;

    @BeforeEach void saveAdditionalTables() throws Exception {
        areas = new HashMap<>(GameData.getWorldAreaDataMap());
        dailyTables = new HashMap<>(GameData.getDailyDungeonDataMap());
        day = Grasscutter.getCurrentDayOfWeek();
    }
    @AfterEach void restoreAdditionalTables() throws Exception {
        GameData.getWorldAreaDataMap().clear(); GameData.getWorldAreaDataMap().putAll(areas);
        GameData.getDailyDungeonDataMap().clear(); GameData.getDailyDungeonDataMap().putAll(dailyTables);
        set(null, Grasscutter.class, "currentDayOfWeek", day);
    }
    static <T> List<T> rows(String name, Class<T> type) throws Exception {
        return JsonUtils.loadToList(Path.of("resources/ExcelBinOutput/" + name + ".json"), type);
    }
    void loadAreas() throws Exception {
        GameData.getWorldAreaDataMap().clear();
        for (var row : rows("WorldAreaConfigData", WorldAreaData.class)) GameData.getWorldAreaDataMap().put(row.getId(), row);
    }
    @Test void realAreaTableRetainsAllDistinctAreasAndScenes() throws Exception {
        loadAreas();
        assertTrue(GameData.getWorldAreaDataMap().size() > 300);
        assertEquals(3, GameData.getWorldAreaDataMap().get(1).getSceneId());
        assertEquals(100, GameData.getWorldAreaDataMap().get(700).getSceneId());
    }
    @Test void citiesLoadedBeforeAreasResolveTheirSceneLazily() throws Exception {
        var city = rows("CityConfigData", CityData.class).stream().filter(c -> c.getId() == 1).findFirst().orElseThrow();
        GameData.getWorldAreaDataMap().clear();
        assertEquals(0, city.getSceneId());
        loadAreas(); assertEquals(3, city.getSceneId());
        city.setSceneId(6); assertEquals(6, city.getSceneId());
    }
    @Test void actualDailyAndFixedDomainsAllProduceNativeRows() throws Exception {
        GameData.getDungeonEntryDataMap().clear(); GameData.getDungeonDataMap().clear(); GameData.getScenePointEntryMap().clear();
        for (var d : rows("DungeonEntryExcelConfigData", DungeonEntryData.class)) GameData.getDungeonEntryDataMap().put(d.getId(), d);
        for (var d : rows("DungeonExcelConfigData", DungeonData.class)) GameData.getDungeonDataMap().put(d.getId(), d);
        GameData.getDailyDungeonDataMap().clear();
        for (var d : rows("DailyDungeonConfigData", DailyDungeonData.class)) {d.onLoad(); GameData.getDailyDungeonDataMap().put(d.getId(), d);}
        set(null, Grasscutter.class, "currentDayOfWeek", Calendar.SUNDAY);
        var points = JsonParser.parseString(Files.readString(Path.of("resources/BinOutput/Scene/Point/scene3_point.json")))
                .getAsJsonObject().getAsJsonObject("points");
        for (var e : points.entrySet()) {
            var p = JsonUtils.decode(e.getValue(), PointData.class); p.setId(Integer.parseInt(e.getKey()));
            GameData.getScenePointEntryMap().put((3 << 16) + p.getId(), new ScenePointEntry(3, p));
        }
        var entries = daily(3);
        assertEquals(38, entries.size());
        assertEquals(38, entries.stream().map(r -> field((Message) r, 2)).distinct().count());
        assertTrue(entries.stream().allMatch(r -> (Integer) field((Message) r, 14) > 0));
    }
    @Test void allOriginalBossesHaveRealPositionsAndCorrectUndergroundScenes() throws Exception {
        loadAreas(); GameData.getCityDataMap().clear(); GameData.getInvestigationMonsterDataMap().clear();
        for (var d : rows("CityConfigData", CityData.class)) GameData.getCityDataMap().put(d.getId(), d);
        for (var d : rows("InvestigationMonsterConfigData", InvestigationMonsterData.class)) {
            d.onLoad(); GameData.getInvestigationMonsterDataMap().put(d.getId(), d);
        }
        if (ScriptLoader.getEngine() == null) ScriptLoader.init();
        var defs = new WorldDataSystem(null).getWorldBossDefinitions();
        // Icewind Suite (58) is a distributed stub without monster definitions or authored positions.
        assertEquals(32, defs.size());
        assertFalse(defs.stream().anyMatch(d -> d.data().getId() == 58));
        assertEquals(30, defs.stream().filter(d -> d.sceneId() == 3).count());
        assertEquals(5, defs.stream().filter(d -> d.group().id == 155005095).findFirst().orElseThrow().sceneId());
        assertEquals(6, defs.stream().filter(d -> d.group().id == 166001287).findFirst().orElseThrow().sceneId());
        assertTrue(defs.stream().allMatch(d -> d.monster().pos != null && d.group().init_config != null));
    }
}
