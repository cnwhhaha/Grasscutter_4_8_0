package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ChapterData;
import emu.grasscutter.data.excels.PersonalLineData;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.activity.ActivityManager;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/**
 * Frozen native messages exercise the actual request router and the player's saved quest states.
 */
class StoryRechargeProtocolTest {
    static final Gson JSON = new Gson();
    static final Unsafe MEMORY;
    static final Descriptors.FileDescriptor NATIVE;
    static Map<Integer, PersonalLineData> originalLines;
    static Map<Integer, QuestData> originalQuests;
    static Map<Integer, ChapterData> originalChapters;
    boolean originalQuesting;
    TestPlayer player;
    TestSession session;
    GameServerPacketHandler router;

    static {
        try (var in =
                StoryRechargeProtocolTest.class.getResourceAsStream("/protocol48/story-recharge-4.8.pb")) {
            NATIVE =
                    Descriptors.FileDescriptor.buildFrom(
                            DescriptorProtos.FileDescriptorProto.parseFrom(in),
                            new Descriptors.FileDescriptor[0]);
            var f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            MEMORY = (Unsafe) f.get(null);
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static class TestPlayer extends Player {
        List<BasePacket> packets = new ArrayList<>();
        int rank = 60, keys = 3, saves;

        @Override
        public int getLevel() {
            return rank;
        }

        @Override
        public int getLegendaryKey() {
            return keys;
        }

        @Override
        public synchronized void addLegendaryKey(int n) {
            keys += n;
        }

        @Override
        public synchronized void useLegendaryKey(int n) {
            keys -= n;
        }

        @Override
        public void addPersonalLine(int id) {
            getPersonalLineList().add(id);
        }

        @Override
        public void sendPacket(BasePacket p) {
            packets.add(p);
        }

        @Override
        public void save() {
            saves++;
        }

        ActivityManager activities;

        @Override
        public ActivityManager getActivityManager() {
            return activities;
        }
    }

    public static class TestActivities extends ActivityManager {
        boolean open = true;

        TestActivities() {
            super(null);
        }

        @Override
        public boolean isActivityOpen(int id) {
            return id == 5202 && open;
        }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;

        TestSession() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public SessionState getState() {
            return SessionState.ACTIVE;
        }

        @Override
        public void send(BasePacket p) {
            player.sendPacket(p);
        }
    }

    static void set(Object o, Class<?> owner, String name, Object value) throws Exception {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, value);
    }

    static Object field(Message m, int tag) {
        return m.getField(m.getDescriptorForType().findFieldByNumber(tag));
    }

    @BeforeAll
    static void load() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        originalLines = new HashMap<>(GameData.getPersonalLineDataMap());
        originalQuests = new HashMap<>(GameData.getQuestDataMap());
        originalChapters = new HashMap<>(GameData.getChapterDataMap());
        GameData.getChapterDataMap().clear();
        for (var row :
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/ChapterExcelConfigData.json")))
                        .getAsJsonArray()) {
            var chapter = JSON.fromJson(row, ChapterData.class);
            GameData.getChapterDataMap().put(chapter.getId(), chapter);
        }
        GameData.getPersonalLineDataMap().clear();
        GameData.getQuestDataMap().clear();
        for (var row :
                JsonParser.parseString(
                                Files.readString(
                                        Path.of("resources/ExcelBinOutput/PersonalLineExcelConfigData.json")))
                        .getAsJsonArray()) {
            var line = JSON.fromJson(row, PersonalLineData.class);
            GameData.getPersonalLineDataMap().put(line.getId(), line);
        }
        for (var row :
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/QuestExcelConfigData.json")))
                        .getAsJsonArray()) {
            var quest = JSON.fromJson(row, QuestData.class);
            GameData.getQuestDataMap().put(quest.getId(), quest);
        }
        assertTrue(GameData.getPersonalLineDataMap().size() > 30);
    }

    @AfterAll
    static void restore() {
        GameData.getPersonalLineDataMap().clear();
        GameData.getPersonalLineDataMap().putAll(originalLines);
        GameData.getQuestDataMap().clear();
        GameData.getQuestDataMap().putAll(originalQuests);
        GameData.getChapterDataMap().clear();
        GameData.getChapterDataMap().putAll(originalChapters);
    }

    @BeforeEach
    void setup() throws Exception {
        originalQuesting = GAME_OPTIONS.questing.enabled;
        GAME_OPTIONS.questing.enabled = false;
        player = new TestPlayer();
        var activities = (TestActivities) MEMORY.allocateInstance(TestActivities.class);
        activities.open = true;
        player.activities = activities;
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(
                router,
                GameServerPacketHandler.class,
                "handlers",
                new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerPersonalLineAllDataReq.class);
        router.registerPacketHandler(HandlerUnlockPersonalLineReq.class);
        router.registerPacketHandler(HandlerRedeemLegendaryKeyReq.class);
    }

    @AfterEach
    void reset() {
        GAME_OPTIONS.questing.enabled = originalQuesting;
    }

    Message packet(Class<? extends BasePacket> type, String raw, int opcode) throws Exception {
        var p = player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElse(null);
        assertNotNull(p, "Native story request must receive a response");
        var wire = Protocol48.outbound(p);
        assertNotNull(wire);
        assertEquals(opcode, wire.getOpcode());
        var m = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), wire.getData());
        assertTrue(m.getUnknownFields().asMap().isEmpty());
        return m;
    }

    Message list() throws Exception {
        router.handle(session, 4937, new byte[0], new byte[0]);
        return packet(PacketPersonalLineAllDataRsp.class, "GAHPMEMAMAK", 27462);
    }

    Message redeem() throws Exception {
        router.handle(session, 774, new byte[0], new byte[0]);
        return packet(PacketRedeemLegendaryKeyRsp.class, "EDGELEOKMJL", 29553);
    }

    @Test
    void openingStoryMenuUsesTheListCommandAndDoesNotRedeemKeys() throws Exception {
        player.keys = 2;
        player.setProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM, 8, false);
        assertEquals(4937, Protocol48.opcode("PersonalLineAllDataReq"));
        list();
        list();
        assertEquals(2, player.keys);
        assertEquals(8, player.getProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM));
        assertEquals(0, player.saves);
        assertFalse(player.packets.stream().anyMatch(PacketRedeemLegendaryKeyRsp.class::isInstance));
    }

    @Test
    void redeemingAKeyConsumesEightCommissionsOnlyOnce() throws Exception {
        player.keys = 1;
        player.setProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM, 8, false);
        var rsp = redeem();
        assertEquals(0, field(rsp, 10));
        assertEquals(2, field(rsp, 9));
        assertEquals(0, player.getProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM));
        assertEquals(1, player.saves);
        assertEquals(8003, field(redeem(), 10));
        assertEquals(2, player.keys);
        assertEquals(1, player.saves);
    }

    @Test
    void keyCapPreservesExistingExcessKeysAndDailyProgress() throws Exception {
        player.keys = 29997;
        player.setProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM, 8, false);
        var rsp = redeem();
        assertEquals(8002, field(rsp, 10));
        assertEquals(29997, field(rsp, 9));
        assertEquals(8, player.getProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM));
        assertEquals(0, player.saves);
    }

    Message unlock(int id) throws Exception {
        var type = NATIVE.findMessageTypeByName("LMILLBCPOHO");
        router.handle(
                session,
                29582,
                new byte[0],
                DynamicMessage.newBuilder(type)
                        .setField(type.findFieldByNumber(11), id)
                        .build()
                        .toByteArray());
        return packet(PacketUnlockPersonalLineRsp.class, "JPLOCPLJJHM", 27701);
    }

    void progress(int id, QuestState state, boolean finished) throws Exception {
        var data = GameData.getQuestDataMap().get(id);
        assertNotNull(data);
        var main = (GameMainQuest) MEMORY.allocateInstance(GameMainQuest.class);
        set(main, GameMainQuest.class, "parentQuestId", data.getMainId());
        set(main, GameMainQuest.class, "isFinished", finished);
        set(main, GameMainQuest.class, "childQuests", new HashMap<Integer, GameQuest>());
        var child = (GameQuest) MEMORY.allocateInstance(GameQuest.class);
        set(child, GameQuest.class, "state", state);
        main.getChildQuests().put(id, child);
        player.getQuestManager().getMainQuests().put(data.getMainId(), main);
    }

    @Test
    void freshRank60PlayerReceivesActualStoryLinesWithoutStartingQuests() throws Exception {
        var m = list();
        assertEquals(
                new TreeSet<>(GameData.getPersonalLineDataMap().keySet()),
                new TreeSet<>((List<Integer>) field(m, 14)));
        assertEquals(3, field(m, 8));
        assertTrue(player.getQuestManager().getMainQuests().isEmpty());
        assertTrue(player.getPersonalLineList().isEmpty());
        assertEquals(0, player.saves);
    }

    @Test
    void loadedButUnstartedQuestDoesNotHideStory() throws Exception {
        var line = GameData.getPersonalLineDataMap().get(1);
        progress(line.getStartQuestId(), QuestState.QUEST_STATE_UNSTARTED, false);
        assertTrue(((List<?>) field(list(), 14)).contains(1));
    }

    @Test
    void ongoingAndFinishedStoriesUseTheirNativeLists() throws Exception {
        player.getPersonalLineList().add(1);
        var line = GameData.getPersonalLineDataMap().get(2);
        progress(
                GameData.getChapterDataMap().get(line.getChapterId()).getEndQuestId(),
                QuestState.QUEST_STATE_FINISHED,
                true);
        var m = list();
        assertTrue(((List<?>) field(m, 1)).contains(1));
        assertTrue(((List<?>) field(m, 11)).contains(2));
        assertFalse(((List<?>) field(m, 14)).contains(1));
        assertFalse(((List<?>) field(m, 14)).contains(2));
    }

    @Test
    void finishingIntroParentDoesNotCompleteTheWholeStoryChapter() throws Exception {
        var line = GameData.getPersonalLineDataMap().get(1);
        progress(line.getStartQuestId(), QuestState.QUEST_STATE_FINISHED, true);
        var m = list();
        assertTrue(((List<?>) field(m, 1)).contains(1));
        assertFalse(((List<?>) field(m, 11)).contains(1));
    }

    @Test
    void levelLocksContainNativeIdAndRequiredRank() throws Exception {
        player.rank = 1;
        var m = list();
        var locks = (List<Message>) field(m, 2);
        assertFalse(locks.isEmpty());
        for (var lock : locks) {
            assertTrue((int) field(lock, 1) > 0);
            assertEquals(0, ((Descriptors.EnumValueDescriptor) field(lock, 2)).getNumber());
            assertTrue((int) field(lock, 11) > 1);
        }
    }

    @Test
    void questModePreservesPrerequisitesAndNativeNestedQuestIds() throws Exception {
        GAME_OPTIONS.questing.enabled = true;
        var locks = (List<Message>) field(list(), 2);
        var lock = locks.stream().filter(x -> (int) field(x, 1) == 1).findFirst().orElseThrow();
        assertEquals(1, ((Descriptors.EnumValueDescriptor) field(lock, 2)).getNumber());
        assertEquals(
                GameData.getPersonalLineDataMap().get(1).getPreQuestId().get(0),
                field((Message) field(lock, 8), 10));
        assertEquals(8007, field(unlock(1), 7));
        assertEquals(3, player.keys);
    }

    @Test
    void successfulUnlockConsumesOneKeyAndIsIdempotent() throws Exception {
        assertEquals(0, field(unlock(1), 7));
        assertEquals(2, player.keys);
        assertEquals(1, player.saves);
        assertTrue(player.getPersonalLineList().contains(1));
        assertEquals(8006, field(unlock(1), 7));
        assertEquals(2, player.keys);
        assertEquals(1, player.saves);
    }

    @Test
    void insufficientKeysDoNotUnlockOrSave() throws Exception {
        player.keys = 0;
        assertEquals(8001, field(unlock(1), 7));
        assertTrue(player.getPersonalLineList().isEmpty());
        assertEquals(0, player.saves);
    }

    @Test
    void insufficientRankDoesNotConsumeKeys() throws Exception {
        player.rank = 1;
        assertEquals(117, field(unlock(1), 7));
        assertEquals(3, player.keys);
        assertEquals(0, player.saves);
    }

    @Test
    void unknownStoryReturnsError() throws Exception {
        assertNotEquals(0, field(unlock(99999), 7));
        assertEquals(3, player.keys);
    }

    emu.grasscutter.net.proto.GetScenePointRspOuterClass.GetScenePointRsp map(int scene)
            throws Exception {
        return emu.grasscutter.net.proto.GetScenePointRspOuterClass.GetScenePointRsp.parseFrom(
                new PacketGetScenePointRsp(player, scene).getData());
    }

    @Test
    void rechargeMapEntryIsVisibleOnlyForActiveSandboxActivity() throws Exception {
        assertTrue(map(3).getUnhidePointListList().contains(1344));
        assertTrue(map(3).getUnlockedPointListList().contains(1344));
        var wire = Protocol48.outbound(new PacketGetScenePointRsp(player, 3));
        assertEquals(8529, wire.getOpcode());
        var nativeMap =
                DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("OBCEMDEACJO"), wire.getData());
        assertTrue(((List<?>) field(nativeMap, 1)).contains(1344));
        assertTrue(((List<?>) field(nativeMap, 4)).contains(1344));
        assertTrue(nativeMap.getUnknownFields().asMap().isEmpty());
        assertFalse(map(1004).getUnhidePointListList().contains(1344));
        ((TestActivities) player.activities).open = false;
        assertFalse(map(3).getUnhidePointListList().contains(1344));
        ((TestActivities) player.activities).open = true;
        GAME_OPTIONS.questing.enabled = true;
        assertFalse(map(3).getUnhidePointListList().contains(1344));
    }

    Message activity(int day, boolean active) throws Exception {
        int now = (int) (System.currentTimeMillis() / 1000);
        var info =
                ActivityInfo.newBuilder()
                        .setActivityId(5202)
                        .setActivityType(4803)
                        .setBeginTime(now - (day - 1) * 86400 - 60)
                        .setFirstDayStartTime(now - (day - 1) * 86400 - 60)
                        .setEndTime(active ? now + 86400 : now - 1)
                        .build();
        return DynamicMessage.parseFrom(
                NATIVE.findMessageTypeByName("PPEILGPDKBG"),
                Protocol48.outbound("ActivityInfo", info.toByteArray()));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 6})
    void rechargeDetailsSupplyOnlyReleasedLevelsWithoutScores(int day) throws Exception {
        var levels = (List<Message>) field((Message) field(activity(day, true), 2025), 6);
        assertEquals(6, levels.size());
        for (int i = 0; i < 6; i++) {
            assertEquals(i + 1, field(levels.get(i), 1));
            assertEquals(i < day, field(levels.get(i), 4));
            assertEquals(0, field(levels.get(i), 2));
            assertEquals(false, field(levels.get(i), 5));
        }
    }

    @Test
    void endedActivityDoesNotOpenLevels() throws Exception {
        for (var level : (List<Message>) field((Message) field(activity(6, false), 2025), 6))
            assertEquals(false, field(level, 4));
    }

    @Test
    void questModeDoesNotFabricateActivityPrerequisiteCompletion() throws Exception {
        GAME_OPTIONS.questing.enabled = true;
        for (var level : (List<Message>) field((Message) field(activity(6, true), 2025), 6))
            assertEquals(false, field(level, 4));
    }
}
