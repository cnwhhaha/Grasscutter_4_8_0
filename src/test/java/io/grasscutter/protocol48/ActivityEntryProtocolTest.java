package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.OpenStateData;
import emu.grasscutter.data.excels.activity.ActivityData;
import emu.grasscutter.data.server.ActivityCondGroup;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Exercise activity entry unlocks, native requests, and the complete activity header. */
class ActivityEntryProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Descriptors.FileDescriptor OPEN_STATES;
    private static final int BEGIN = 1651334400;
    private static final int END = 1893456000;

    static {
        try {
            var f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            MEMORY = (Unsafe) f.get(null);
            NATIVE = descriptor("activity-entry-4.8.pb");
            OPEN_STATES = descriptor("openstate-4.8.pb");
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    private static Descriptors.FileDescriptor descriptor(String name) throws Exception {
        try (var input = ActivityEntryProtocolTest.class.getResourceAsStream("/protocol48/" + name)) {
            return Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
        }
    }

    public static class TestPlayer extends Player {
        Map<Integer, Integer> states;
        List<BasePacket> packets;
        ActivityManager activities;
        PlayerProgressManager progress;
        QuestManager quests;
        @Override public Map<Integer, Integer> getOpenStates() { return states; }
        @Override public ActivityManager getActivityManager() { return activities; }
        @Override public PlayerProgressManager getProgressManager() { return progress; }
        @Override public QuestManager getQuestManager() { return quests; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    private TestPlayer player;
    private TestSession session;
    private GameServerPacketHandler router;
    private Map<Integer, ActivityConfigItem> configs;
    private Map<Integer, ActivityConfigItem> originalConfigs;
    private Map<Integer, ActivityCondGroup> originalGroups;
    private List<OpenStateData> originalStates;
    private Set<Integer> originalDefaults;
    private boolean originalQuesting;

    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(object, value);
    }

    @SuppressWarnings("unchecked")
    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        originalQuesting = GAME_OPTIONS.questing.enabled;
        originalStates = new ArrayList<>(GameData.getOpenStateList());
        originalDefaults = new HashSet<>(PlayerProgressManager.DEFAULT_OPEN_STATES);
        originalGroups = new HashMap<>(GameData.getActivityCondGroupMap());
        var f = ActivityManager.class.getDeclaredField("activityConfigItemMap");
        f.setAccessible(true);
        configs = (Map<Integer, ActivityConfigItem>) f.get(null);
        originalConfigs = new HashMap<>(configs);
        configs.clear();
        GameData.getOpenStateList().clear();
        PlayerProgressManager.DEFAULT_OPEN_STATES.clear();
        GameData.getActivityCondGroupMap().clear();
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.states = new HashMap<>();
        player.packets = new ArrayList<>();
        player.progress = new PlayerProgressManager(player);
        player.quests = new QuestManager(player);
        player.activities = (ActivityManager) MEMORY.allocateInstance(ActivityManager.class);
        set(player.activities, ActivityManager.class, "playerActivityDataMap", new HashMap<Integer, PlayerActivityData>());
        set(player.activities, ActivityManager.class, "conditionExecutor", new ActivityConditionExecutor() {
            @Override public List<Integer> getMeetActivitiesConditions(List<Integer> ids) { return ids; }
            @Override public boolean meetsCondition(int id) { return true; }
        });
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerGetActivityInfoReq.class);
        router.registerPacketHandler(HandlerGetActivityScheduleReq.class);
    }

    @AfterEach void restore() {
        GAME_OPTIONS.questing.enabled = originalQuesting;
        configs.clear();
        configs.putAll(originalConfigs);
        GameData.getOpenStateList().clear();
        GameData.getOpenStateList().addAll(originalStates);
        PlayerProgressManager.DEFAULT_OPEN_STATES.clear();
        PlayerProgressManager.DEFAULT_OPEN_STATES.addAll(originalDefaults);
        GameData.getActivityCondGroupMap().clear();
        GameData.getActivityCondGroupMap().putAll(originalGroups);
    }

    private ActivityConfigItem activity() {
        var config = new ActivityConfigItem();
        config.setActivityId(5072);
        config.setActivityType(2202);
        config.setScheduleId(5072001);
        config.setBeginTime(new Date(BEGIN * 1000L));
        config.setEndTime(new Date(END * 1000L));
        config.setMeetCondList(List.of(5072001, 5072002));
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(config);
        config.setActivityHandler(handler);
        configs.put(config.getActivityId(), config);
        return config;
    }

    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }

    private static Message first(Message message, int tag) {
        return (Message) ((List<?>) field(message, tag)).get(0);
    }

    private static DynamicMessage wire(BasePacket packet, int cmd, String raw) throws Exception {
        var converted = Protocol48.outbound(packet);
        assertNotNull(converted);
        assertEquals(cmd, converted.getOpcode());
        var result = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), converted.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    private void request(List<Integer> ids) {
        assertEquals(23697, Protocol48.opcode("GetActivityInfoReq"));
        var type = NATIVE.findMessageTypeByName("CAKPJOLBPPN");
        var request = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(14), ids).build();
        router.handle(session, 23697, new byte[0], request.toByteArray());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void activityEntryUnlockRespectsQuestingMode(boolean questing) throws Exception {
        GAME_OPTIONS.questing.enabled = questing;
        JSON.fromJson("{\"id\":1403,\"cond\":[{\"condType\":\"OPEN_STATE_COND_QUEST\",\"param\":35311}]}",
                OpenStateData.class).onLoad();
        player.progress.tryUnlockOpenStates(false);
        assertEquals(questing ? 0 : 1, player.progress.getOpenState(1403));
        var converted = Protocol48.outbound(new PacketOpenStateUpdateNotify(player));
        assertEquals(7645, converted.getOpcode());
        var snapshot = DynamicMessage.parseFrom(OPEN_STATES.findMessageTypeByName("DFLJNLJIFEM"), converted.getData());
        var entries = (List<?>) field(snapshot, 11);
        assertEquals(questing ? 0 : 1, entries.size());
        if (!questing) {
            assertEquals(1403, field((Message) entries.get(0), 1));
            assertEquals(1, field((Message) entries.get(0), 2));
        }
    }

    @Test void alreadyUnlockedActivityEntryIsNotResetOrReprocessed() {
        GAME_OPTIONS.questing.enabled = true;
        JSON.fromJson("{\"id\":1403,\"cond\":[{\"condType\":\"OPEN_STATE_COND_QUEST\",\"param\":35311}]}",
                OpenStateData.class).onLoad();
        player.states.put(1403, 7);
        // An existing nonzero state must skip both quest lookup and event delivery.
        player.quests = null;
        player.progress.tryUnlockOpenStates(false);
        assertEquals(7, player.progress.getOpenState(1403));
    }

    @Test void nativeInfoRequestRoutesAndPreservesTheActivityHeader() throws Exception {
        activity();
        request(List.of(5072));
        assertEquals(1, player.packets.size());
        var reply = wire(player.packets.get(0), 3006, "PDNIDNPLGAO");
        var info = first(reply, 1);
        assertEquals(0, field(reply, 9));
        assertEquals(2202, field(info, 1));
        assertEquals(5072, field(info, 10));
        assertEquals(5072001, field(info, 8));
        assertEquals(BEGIN, field(info, 15));
        assertEquals(END, field(info, 3));
        assertEquals(BEGIN, field(info, 1157));
        assertEquals(List.of(5072001, 5072002), field(info, 14));
        assertTrue(((List<?>) field(info, 2)).isEmpty(), "Met conditions must not become expired conditions");
    }

    @Test void configuredConditionsCombineWithEvaluatedConditionsWithoutDuplicates() {
        var config = activity();
        var group = JSON.fromJson("{\"condGroupId\":507201,\"condIds\":[5072002,5072003]}", ActivityCondGroup.class);
        GameData.getActivityCondGroupMap().put(507201, group);
        config.getActivityHandler().setActivityData(JSON.fromJson("{\"condGroupId\":[507201]}", ActivityData.class));
        assertEquals(List.of(5072001, 5072002, 5072003), player.activities.getInfoProtoByActivityId(5072).getMeetCondListList());
    }

    @Test void unknownAndRepeatedIdsStillReceiveOneCompleteReply() throws Exception {
        activity();
        request(List.of(5072, 5342, 5072));
        assertEquals(1, player.packets.size());
        var reply = wire(player.packets.get(0), 3006, "PDNIDNPLGAO");
        assertEquals(1, ((List<?>) field(reply, 1)).size());
        assertEquals(5072, field(first(reply, 1), 10));
    }

    @Test void emptyInfoQueryReceivesAnEmptySuccessReply() throws Exception {
        request(List.of());
        var reply = wire(player.packets.get(0), 3006, "PDNIDNPLGAO");
        assertEquals(0, field(reply, 9));
        assertTrue(((List<?>) field(reply, 1)).isEmpty());
    }

    @Test void scheduleQueryRoutesAndMatchesTheLoginNotification() throws Exception {
        var config = activity();
        assertEquals(2749, Protocol48.opcode("GetActivityScheduleReq"));
        router.handle(session, 2749, new byte[0], new byte[0]);
        assertEquals(1, player.packets.size());
        var reply = wire(player.packets.get(0), 23827, "EOPAOKAIDEO");
        var login = wire(new PacketActivityScheduleInfoNotify(List.of(config)), 28447, "GOIBOFCAPBN");
        var schedule = first(reply, 15);
        assertEquals(first(login, 10), schedule);
        assertEquals(5072, field(schedule, 7));
        assertEquals(5072001, field(schedule, 2));
        assertEquals(BEGIN, field(schedule, 3));
        assertEquals(END, field(schedule, 1));
        assertEquals(true, field(schedule, 15));
    }

    @ParameterizedTest @ValueSource(strings = {"expired", "future", "closed"})
    void unavailableSchedulesAreMarkedClosed(String state) throws Exception {
        var config = activity();
        if (state.equals("expired")) config.setEndTime(Date.from(Instant.now().minusSeconds(86400)));
        if (state.equals("future")) config.setBeginTime(Date.from(Instant.now().plusSeconds(86400)));
        if (state.equals("closed")) config.setCloseTime(Date.from(Instant.now().minusSeconds(3600)));
        var login = wire(new PacketActivityScheduleInfoNotify(List.of(config)), 28447, "GOIBOFCAPBN");
        assertEquals(false, field(first(login, 10), 15));
    }

    @Test void watcherIdsAndProgressSurviveTheNativeActivityNotification() throws Exception {
        var config = activity();
        var progress = PlayerActivityData.WatcherInfo.of().watcherId(15072001)
                .curProgress(1200).totalProgress(2000).isTakenReward(true).build();
        var data = PlayerActivityData.of().activityId(5072).watcherInfoMap(Map.of(15072001, progress)).build();
        var info = config.getActivityHandler().toProto(data, player.activities.getConditionExecutor());
        var wire = wire(new PacketActivityInfoNotify(info), 29870, "LDJDKKKOOAB");
        var watcher = first((Message) field(wire, 11), 9);
        assertEquals(15072001, field(watcher, 4));
        assertEquals(2000, field(watcher, 5));
        assertEquals(1200, field(watcher, 15));
        assertEquals(true, field(watcher, 11));
    }

    @Test void musicScoresSurviveInsideTheActivityDetails() throws Exception {
        var record = MusicGameRecordOuterClass.MusicGameRecord.newBuilder()
                .setIsUnlock(true).setMaxScore(54321).setMaxCombo(321);
        var info = ActivityInfoOuterClass.ActivityInfo.newBuilder().setActivityId(5072).setActivityType(2202)
                .setMusicGameInfo(MusicGameActivityDetailInfoOuterClass.MusicGameActivityDetailInfo.newBuilder()
                        .putMusicGameRecordMap(7001, record.build())).build();
        var notify = wire(new PacketActivityInfoNotify(info), 29870, "LDJDKKKOOAB");
        var music = (Message) field((Message) field(notify, 11), 351);
        var entry = first(music, 11);
        assertEquals(7001, field(entry, 1));
        var score = (Message) field(entry, 2);
        assertEquals(54321, field(score, 4));
        assertEquals(321, field(score, 11));
        assertEquals(true, field(score, 6));
    }
}
