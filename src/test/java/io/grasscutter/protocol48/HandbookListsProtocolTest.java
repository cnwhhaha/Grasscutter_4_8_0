package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.data.common.PointData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.dungeon.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;

class HandbookListsProtocolTest {
    static final String SCHEMA = "handbook-4.8.pb";
    static final Gson JSON = new Gson();

    public static class TestPlayer extends Player {
        List<BasePacket> packets;
        Set<Integer> unlocked;
        int rank;

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public Set<Integer> getUnlockedScenePoints(int scene) {
            return unlocked;
        }

        @Override
        public int getLevel() {
            return rank;
        }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;
        GameServer server;

        TestSession() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public GameServer getServer() {
            return server;
        }

        @Override
        public SessionState getState() {
            return SessionState.ACTIVE;
        }

        @Override
        public void send(BasePacket packet) {
            player.sendPacket(packet);
        }
    }

    public static class TestWorldData extends WorldDataSystem {
        Map<Integer, SceneGroup> groups;

        TestWorldData() {
            super(null);
        }

        @Override
        protected SceneGroup getInvestigationGroup(int scene, int group) {
            return groups.get(group);
        }

        @Override
        public int getMonsterLevel(SceneMonster monster, World world) {
            return monster.level;
        }
    }

    TestPlayer player;
    TestSession session;
    GameServer server;
    TestWorldData worldData;
    GameServerPacketHandler router;
    Map<Integer, DungeonEntryData> oldEntries;
    Map<Integer, DungeonData> oldDungeons;
    Map<Integer, ScenePointEntry> oldPoints;
    Map<Integer, CityData> oldCities;
    Map<Integer, InvestigationMonsterData> oldMonsters;

    @BeforeEach
    void setup() throws Exception {
        oldEntries = new HashMap<>(GameData.getDungeonEntryDataMap());
        GameData.getDungeonEntryDataMap().clear();
        oldDungeons = new HashMap<>(GameData.getDungeonDataMap());
        GameData.getDungeonDataMap().clear();
        oldPoints = new HashMap<>(GameData.getScenePointEntryMap());
        GameData.getScenePointEntryMap().clear();
        oldCities = new HashMap<>(GameData.getCityDataMap());
        GameData.getCityDataMap().clear();
        oldMonsters = new HashMap<>(GameData.getInvestigationMonsterDataMap());
        GameData.getInvestigationMonsterDataMap().clear();
        player = allocate(TestPlayer.class);
        player.setUid(3333);
        player.rank = 30;
        player.packets = new ArrayList<>();
        player.unlocked = new HashSet<>(Set.of(48));
        session = allocate(TestSession.class);
        session.player = player;
        server = allocate(GameServer.class);
        session.server = server;
        worldData = allocate(TestWorldData.class);
        worldData.groups = new HashMap<>();
        set(server, GameServer.class, "worldDataSystem", worldData);
        router = allocate(GameServerPacketHandler.class);
        set(
                router,
                GameServerPacketHandler.class,
                "handlers",
                new Int2ObjectOpenHashMap<PacketHandler>());
        for (var c :
                List.of(
                        HandlerGetDailyDungeonEntryInfoReq.class,
                        HandlerGetInvestigationMonsterReq.class,
                        HandlerGetDungeonEntryExploreConditionReq.class,
                        HandlerInteractDailyDungeonInfoNotify.class)) router.registerPacketHandler(c);
        entry(1, 3, 48, true, 25);
        entry(2, 6, 50, true, 0);
        entry(3, 3, 51, false, 0);
        entry(4, 3, 52, true, 0);
        point(3, 48, 100, 101);
        point(6, 50, 102);
        point(3, 51, 100);
        for (int id : new int[] {100, 101, 102})
            GameData.getDungeonDataMap()
                    .put(
                            id,
                            JSON.fromJson(
                                    "{\"id\":" + id + ",\"limitLevel\":" + (id == 101 ? 40 : 20) + "}",
                                    DungeonData.class));
        for (int id : new int[] {1, 2}) {
            var city = new CityData();
            city.setCityId(id);
            city.setSceneId(3);
            GameData.getCityDataMap().put(id, city);
            var monster =
                    JSON.fromJson(
                            "{\"id\":"
                                    + id
                                    + ",\"cityId\":"
                                    + id
                                    + ",\"monsterIdList\":[999,200],\"groupIdList\":[999,"
                                    + (1000 + id)
                                    + "]}",
                            InvestigationMonsterData.class);
            monster.onLoad();
            GameData.getInvestigationMonsterDataMap().put(id, monster);
            var group = SceneGroup.of(1000 + id);
            var spawn = new SceneMonster();
            spawn.monster_id = 200;
            spawn.pos = new Position(id, 2, 3);
            spawn.level = 50;
            group.monsters = Map.of(1, spawn);
            worldData.groups.put(group.id, group);
        }
    }

    void entry(int id, int scene, int point, boolean show, int rank) {
        GameData.getDungeonEntryDataMap()
                .put(
                        id,
                        JSON.fromJson(
                                "{\"id\":"
                                        + id
                                        + ",\"sceneId\":"
                                        + scene
                                        + ",\"dungeonEntryId\":"
                                        + point
                                        + ",\"isShowInAdvHandbook\":"
                                        + show
                                        + ",\"satisfiedCond\":[{\"type\":\"DUNGEON_ENTRY_CONDITION_LEVEL\",\"param1\":"
                                        + rank
                                        + "}]}",
                                DungeonEntryData.class));
    }

    void point(int scene, int id, int... dungeons) {
        var point =
                JSON.fromJson(
                        "{\"id\":" + id + ",\"dungeonIds\":" + Arrays.toString(dungeons) + "}",
                        PointData.class);
        GameData.getScenePointEntryMap().put((scene << 16) + id, new ScenePointEntry(scene, point));
    }

    @AfterEach
    void restore() {
        GameData.getDungeonEntryDataMap().clear();
        GameData.getDungeonEntryDataMap().putAll(oldEntries);
        GameData.getDungeonDataMap().clear();
        GameData.getDungeonDataMap().putAll(oldDungeons);
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointEntryMap().putAll(oldPoints);
        GameData.getCityDataMap().clear();
        GameData.getCityDataMap().putAll(oldCities);
        GameData.getInvestigationMonsterDataMap().clear();
        GameData.getInvestigationMonsterDataMap().putAll(oldMonsters);
    }

    void route(int cmd, Message request) {
        router.handle(session, cmd, new byte[0], request.toByteArray());
    }

    Message last(String name, int opcode) throws Exception {
        var wire = Protocol48.outbound(player.packets.get(player.packets.size() - 1));
        assertNotNull(wire);
        assertEquals(opcode, wire.getOpcode());
        var message = parse(SCHEMA, name, wire.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return message;
    }

    List<?> daily(int scene) throws Exception {
        route(27819, message(SCHEMA, "AOKPDMLIAMJ", 12, scene).build());
        return (List<?>) field(last("GFACBHDOGGH", 22067), 6);
    }

    Message investigation(boolean forMark, int... cities) throws Exception {
        var request = message(SCHEMA, "CCNHPLPELHD", 10, forMark ? 1 : 0);
        for (int city : cities)
            request.addRepeatedField(request.getDescriptorForType().findFieldByNumber(9), city);
        route(3943, request.build());
        return last("BLEJCMDOJGL", 24861);
    }

    @Test
    void domainRowsHaveNativeEntryIdentifiersUnlockedStateAndARealRecommendation() throws Exception {
        var rows = daily(3);
        assertEquals(1, rows.size());
        var entry = (Message) rows.get(0);
        assertEquals(48, field(entry, 14));
        assertEquals(1, field(entry, 2));
        assertEquals(true, field(entry, 4));
        assertEquals(true, field(entry, 3));
        assertEquals(100, field(entry, 1));
        assertEquals(100, field((Message) field(entry, 15), 4));
    }

    @Test
    void openingHandbookRefreshesDomainsAfterClientClearsItsList() throws Exception {
        router.handle(session, 4086, new byte[0], new byte[0]);
        var rows = (List<?>) field(last("GFACBHDOGGH", 22067), 6);
        assertEquals(2, rows.size());
    }

    @Test
    void requestFromSpecialSceneStillReturnsTheDomainCatalog() throws Exception {
        assertEquals(2, daily(2001).size());
    }

    @Test
    void recommendedDifficultyRespectsAdventureRank() throws Exception {
        player.rank = 60;
        var row = (Message) daily(3).get(0);
        assertEquals(101, field(row, 1));
        player.rank = 1;
        row = (Message) daily(3).get(0);
        assertEquals(100, field(row, 1));
    }

    @Test
    void hiddenEntrancesAndEntriesWithoutResourcesAreNotFabricated() throws Exception {
        var rows = daily(0);
        assertEquals(2, rows.size());
        assertEquals(
                Set.of(1, 2),
                rows.stream()
                        .map(r -> (Integer) field((Message) r, 2))
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void unknownSceneReturnsAnEmptySuccessfulResponse() throws Exception {
        assertTrue(daily(999999).isEmpty());
    }

    @Test
    void lockedDomainQueryReturnsConditionsWithoutChangingUnlockState() throws Exception {
        player.rank = 1;
        var before = Set.copyOf(player.unlocked);
        route(25820, message(SCHEMA, "LDPPNJGNIDA", 9, 1).build());
        var reply = last("GMJODEMONPJ", 27974);
        var cond = (Message) field(reply, 6);
        assertEquals(25, field(cond, 6));
        assertEquals(1, ((Descriptors.EnumValueDescriptor) field(cond, 8)).getNumber());
        assertEquals(before, player.unlocked);
    }

    @Test
    void unknownDomainConditionQueryReturnsAnError() throws Exception {
        route(25820, message(SCHEMA, "LDPPNJGNIDA", 9, 999999).build());
        assertNotEquals(0, field(last("GMJODEMONPJ", 27974), 1));
    }

    @Test
    void packedCityRequestReturnsRealSpawnsAndPreservesTheMarkFlag() throws Exception {
        var reply = investigation(true, 2);
        var rows = (List<?>) field(reply, 2);
        assertEquals(1, rows.size());
        var monster = (Message) rows.get(0);
        assertEquals(2, field(monster, 2));
        assertEquals(2, field(monster, 8));
        assertEquals(200, field(monster, 1768));
        assertEquals(1002, field(monster, 1341));
        assertEquals(true, field(reply, 15));
        assertEquals(50, field(monster, 6));
    }

    @Test
    void omittedCityListRequestsAllAvailableRegions() throws Exception {
        assertEquals(2, ((List<?>) field(investigation(false), 2)).size());
    }

    @Test
    void missingFirstGroupAndMonsterDoNotHideAnOtherwiseValidHunt() throws Exception {
        var monster = (Message) ((List<?>) field(investigation(false, 1), 2)).get(0);
        assertEquals(1001, field(monster, 1341));
        assertEquals(200, field(monster, 1768));
    }

    @Test
    void duplicateAndUnknownCityIdsDoNotDuplicateOrBreakRows() throws Exception {
        assertEquals(1, ((List<?>) field(investigation(false, 1, 1, 999999), 2)).size());
    }

    @Test
    void realDomainResourcesProduceTheirOwnDungeonRatherThanTheOldPlaceholder() throws Exception {
        GameData.getDungeonEntryDataMap().clear();
        GameData.getScenePointEntryMap().clear();
        GameData.getDungeonDataMap().clear();
        var entries =
                JsonParser.parseString(
                                Files.readString(
                                        Path.of("resources/ExcelBinOutput/DungeonEntryExcelConfigData.json")))
                        .getAsJsonArray();
        for (var object : entries)
            if (object.getAsJsonObject().get("id").getAsInt() == 1) {
                var row = JSON.fromJson(object, DungeonEntryData.class);
                GameData.getDungeonEntryDataMap().put(1, row);
            }
        var source =
                JsonParser.parseString(
                                Files.readString(Path.of("resources/BinOutput/Scene/Point/scene3_point.json")))
                        .getAsJsonObject()
                        .getAsJsonObject("points")
                        .get("48");
        var point = JSON.fromJson(source, PointData.class);
        point.setId(48);
        GameData.getScenePointEntryMap().put((3 << 16) + 48, new ScenePointEntry(3, point));
        for (var object :
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/DungeonExcelConfigData.json")))
                        .getAsJsonArray()) {
            var data = JSON.fromJson(object, DungeonData.class);
            GameData.getDungeonDataMap().put(data.getId(), data);
        }
        var row = (Message) daily(3).get(0);
        int dungeon = (Integer) field(row, 1);
        assertTrue(Arrays.stream(point.getDungeonIds()).anyMatch(id -> id == dungeon));
        assertNotEquals(130, dungeon);
    }
}
