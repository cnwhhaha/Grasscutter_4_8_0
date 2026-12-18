package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.data.common.PointData;
import emu.grasscutter.data.excels.dungeon.*;
import emu.grasscutter.game.dungeons.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.QuestManager;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.Uint32PairOuterClass.Uint32Pair;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;

class DungeonQuickChallengeV62Test {
    static final Gson JSON = new Gson();
    static final String SCHEMA = "recharge-entry-4.8.pb";
    Map<Integer, ScenePointEntry> points;
    Map<Integer, DungeonData> dungeons;
    Map<Integer, DungeonEntryData> entries;
    Map<Integer, DailyDungeonData> daily;
    TestPlayer player;
    DungeonSystem system;

    public static class TestPlayer extends Player {
        List<BasePacket> packets;
        QuestManager quests;

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public QuestManager getQuestManager() {
            return quests;
        }

        @Override
        public int getLevel() {
            return 60;
        }

        @Override
        public Set<Integer> getUnlockedScenePoints(int scene) {
            return Set.of(271, 131);
        }
    }

    <T extends emu.grasscutter.data.GameResource> void load(
            String name, Class<T> type, Map<Integer, T> map) throws Exception {
        for (var element :
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/" + name + ".json")))
                        .getAsJsonArray()) {
            var row = JSON.fromJson(element, type);
            row.onLoad();
            map.put(row.getId(), row);
        }
    }

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        Grasscutter.updateDayOfWeek();
        points = new HashMap<>(GameData.getScenePointEntryMap());
        dungeons = new HashMap<>(GameData.getDungeonDataMap());
        entries = new HashMap<>(GameData.getDungeonEntryDataMap());
        daily = new HashMap<>(GameData.getDailyDungeonDataMap());
        GameData.getScenePointEntryMap().clear();
        GameData.getDungeonDataMap().clear();
        GameData.getDungeonEntryDataMap().clear();
        GameData.getDailyDungeonDataMap().clear();
        load("DungeonExcelConfigData", DungeonData.class, GameData.getDungeonDataMap());
        load("DungeonEntryExcelConfigData", DungeonEntryData.class, GameData.getDungeonEntryDataMap());
        load("DailyDungeonConfigData", DailyDungeonData.class, GameData.getDailyDungeonDataMap());
        var raw =
                JsonParser.parseString(
                                Files.readString(Path.of("resources/BinOutput/Scene/Point/scene3_point.json")))
                        .getAsJsonObject()
                        .getAsJsonObject("points");
        for (var entry : raw.entrySet()) {
            var point = JSON.fromJson(entry.getValue(), PointData.class);
            point.setId(Integer.parseInt(entry.getKey()));
            GameData.getScenePointEntryMap()
                    .put((3 << 16) + point.getId(), new ScenePointEntry(3, point));
        }
        player = allocate(TestPlayer.class);
        player.packets = new ArrayList<>();
        player.quests = new QuestManager(player);
        system = allocate(DungeonSystem.class);
    }

    @AfterEach
    void restore() {
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointEntryMap().putAll(points);
        GameData.getDungeonDataMap().clear();
        GameData.getDungeonDataMap().putAll(dungeons);
        GameData.getDungeonEntryDataMap().clear();
        GameData.getDungeonEntryDataMap().putAll(entries);
        GameData.getDailyDungeonDataMap().clear();
        GameData.getDailyDungeonDataMap().putAll(daily);
    }

    Message query(int point, boolean batch) throws Exception {
        if (batch)
            system.sendEntryInfoFor(
                    player, List.of(Uint32Pair.newBuilder().setKey(3).setValue(point).build()));
        else system.sendEntryInfoFor(player, point, 3);
        var wire = Protocol48.outbound(player.packets.get(player.packets.size() - 1));
        assertEquals(2485, wire.getOpcode());
        return parse(SCHEMA, "GFENLGBIIIK", wire.getData());
    }

    List<Integer> ids(Message reply) {
        return ((List<Message>) field(reply, 14)).stream().map(m -> (Integer) field(m, 4)).toList();
    }

    @Test
    void weeklyBossQuickChallengeReturnsTheActualDifficulties() throws Exception {
        assertNull(GameData.getScenePointEntryById(3, 271).getPointData().getDungeonIds());
        var reply = query(271, false);
        assertEquals(0, field(reply, 13));
        assertEquals(271, field(reply, 4));
        assertEquals(java.util.stream.IntStream.rangeClosed(110, 125).boxed().toList(), ids(reply));
        var rows = (List<Message>) field(reply, 6);
        assertEquals(1, rows.size());
        assertEquals(3, field(rows.get(0), 8));
        assertEquals(271, field(rows.get(0), 13));
        assertEquals(16, ((List<?>) field(rows.get(0), 11)).size());
    }

    @Test
    void weeklyBossBatchQueryUsesTheSameRoster() throws Exception {
        assertEquals(ids(query(271, false)), ids(query(271, true)));
    }

    @Test
    void directDailyDomainQueryRefreshesTheCurrentRotationWithoutOpeningTheHandbook()
            throws Exception {
        var point = GameData.getScenePointEntryById(3, 131).getPointData();
        assertNull(point.getDungeonIds());
        var reply = query(131, false);
        assertEquals(0, field(reply, 13));
        var expected = new LinkedHashSet<Integer>();
        for (int id : point.getDungeonRandomList())
            for (int dungeon :
                    GameData.getDailyDungeonDataMap()
                            .get(id)
                            .getDungeonsByDay(Grasscutter.getCurrentDayOfWeek())) expected.add(dungeon);
        assertFalse(expected.isEmpty());
        assertEquals(List.copyOf(expected), ids(reply));
    }

    @Test
    void handbookRecommendationCanBeSelectedFromTheQuickChallengeResponse() throws Exception {
        var wire = Protocol48.outbound(new PacketGetDailyDungeonEntryInfoRsp(player, 3));
        var book = parse("handbook-4.8.pb", "GFACBHDOGGH", wire.getData());
        var rows = (List<Message>) field(book, 6);
        for (int point : new int[] {271, 131}) {
            var row =
                    rows.stream().filter(m -> (Integer) field(m, 14) == point).findFirst().orElseThrow();
            assertTrue(ids(query(point, true)).contains((Integer) field(row, 1)));
        }
    }

    @Test
    void missingDungeonResourcesReturnFailureInsteadOfAnEmptySuccessfulPanel() throws Exception {
        GameData.getDungeonDataMap().clear();
        assertNotEquals(0, field(query(271, true), 13));
    }

    @Test
    void duplicateDifficultyIdsAreOnlyListedOnce() throws Exception {
        var entry = GameData.getDungeonEntryDataMap().get(1023);
        entry.setCooldownTipsDungeonId(new int[] {110, 110, 111, 111});
        assertEquals(List.of(110, 111), ids(query(271, false)));
    }
}
