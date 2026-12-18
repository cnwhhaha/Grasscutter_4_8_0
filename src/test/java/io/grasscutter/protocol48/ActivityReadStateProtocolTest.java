package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import com.mongodb.client.*;
import dev.morphia.*;
import dev.morphia.mapping.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.database.DatabaseManager;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerActivityPlayOpenAnimNotify;
import emu.grasscutter.server.packet.send.PacketGetActivityInfoRsp;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Native page-view notification -> saved BSON -> the next login's activity query. */
class ActivityReadStateProtocolTest {
    private static final int SCHEDULE = 2032001;
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static MongoClient client;
    private static Mapper mapper;
    static {
        try (var input = ActivityReadStateProtocolTest.class.getResourceAsStream(
                "/protocol48/activity-redpoint-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            var f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            MEMORY = (Unsafe) f.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static class TestPlayer extends Player {
        ActivityManager activities;
        List<BasePacket> packets;
        @Override public ActivityManager getActivityManager() { return activities; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
    }
    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
    }

    private TestPlayer player;
    private TestSession session;
    private GameServerPacketHandler router;
    private Map<Integer, ActivityConfigItem> configs;
    private Map<Integer, ActivityConfigItem> originalConfigs;
    private Map<Integer, PlayerActivityData> data;
    private Datastore originalDatastore;
    private BlockingQueue<Document> writes;

    @BeforeAll static void setupMapper() {
        // Only the BSON codecs are used. No connection to the user's database.
        client = MongoClients.create("mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100");
        mapper = Morphia.createDatastore(client, "activity_read_state_test",
                MapperOptions.builder().storeEmpties(true).storeNulls(false).build()).getMapper();
        mapper.map(PlayerActivityData.class, PlayerActivityData.WatcherInfo.class);
    }
    @AfterAll static void closeMapper() { client.close(); }

    private static void set(Object target, Class<?> owner, String name, Object value) throws Exception {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
    @SuppressWarnings("unchecked")
    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        var f = ActivityManager.class.getDeclaredField("activityConfigItemMap");
        f.setAccessible(true);
        configs = (Map<Integer, ActivityConfigItem>) f.get(null);
        originalConfigs = new HashMap<>(configs);
        configs.clear();
        writes = new LinkedBlockingQueue<>();
        originalDatastore = DatabaseManager.getGameDatastore();
        var capture = (Datastore) Proxy.newProxyInstance(Datastore.class.getClassLoader(),
                new Class<?>[]{Datastore.class}, (proxy, method, args) -> {
                    if (method.getName().equals("save")) {
                        writes.add(mapper.toDocument(args[0]));
                        return args[0];
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        set(null, DatabaseManager.class, "gameDatastore", capture);
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.packets = new ArrayList<>();
        data = new HashMap<>();
        player.activities = manager(player, data);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerActivityPlayOpenAnimNotify.class);
    }
    @AfterEach void restore() throws Exception {
        set(null, DatabaseManager.class, "gameDatastore", originalDatastore);
        configs.clear();
        configs.putAll(originalConfigs);
    }
    private ActivityManager manager(TestPlayer owner, Map<Integer, PlayerActivityData> records) throws Exception {
        var manager = (ActivityManager) MEMORY.allocateInstance(ActivityManager.class);
        set(manager, BasePlayerManager.class, "player", owner);
        set(manager, ActivityManager.class, "playerActivityDataMap", records);
        set(manager, ActivityManager.class, "conditionExecutor", new ActivityConditionExecutor() {
            @Override public List<Integer> getMeetActivitiesConditions(List<Integer> ids) { return List.of(); }
            @Override public boolean meetsCondition(int id) { return false; }
        });
        return manager;
    }
    private ActivityConfigItem activity(int id, int type) {
        var config = new ActivityConfigItem();
        config.setActivityId(id);
        config.setActivityType(type);
        config.setScheduleId(id * 1000 + 1);
        config.setBeginTime(new Date(1546272000000L));
        config.setEndTime(new Date(4132483199000L));
        config.setMeetCondList(List.of());
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(config);
        config.setActivityHandler(handler);
        configs.put(id, config);
        data.put(id, PlayerActivityData.of().uid(3333).activityId(id)
                .watcherInfoMap(new HashMap<>()).build());
        return config;
    }
    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }
    private static Message parse(String raw, byte[] bytes) throws Exception {
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), bytes);
    }
    private Message info(int id) throws Exception {
        return parse("PPEILGPDKBG", Protocol48.outbound("ActivityInfo",
                player.activities.getInfoProtoByActivityId(id).toByteArray()));
    }
    private void view(int id) {
        var type = NATIVE.findMessageTypeByName("PLFDPJLMAAP");
        var request = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(9), id).build();
        router.handle(session, 8429, new byte[0], request.toByteArray());
    }
    private Document saved() throws Exception {
        var saved = writes.poll(5, TimeUnit.SECONDS);
        assertNotNull(saved, "The real activity save path must persist the changed state");
        return saved;
    }

    @Test void nativePageViewNoticeIsRegistered() {
        assertEquals(8429, Protocol48.opcode("ActivityPlayOpenAnimNotify"));
    }

    @ParameterizedTest @ValueSource(ints = {2032, 5200, 5201, 5202, 5206, 5208})
    void viewingAnActivitySavesAndSynchronizesOnlyThatActivity(int id) throws Exception {
        int type = Map.of(2032, 4802, 5200, 4801, 5201, 2603,
                5202, 4803, 5206, 4804, 5208, 8).get(id);
        activity(id, type);
        activity(5999, 8);
        assertEquals(false, field(info(id), 5));
        view(id);
        var restored = mapper.fromDocument(PlayerActivityData.class, saved());
        assertEquals(id * 1000 + 1, restored.getOpenAnimationPlayedScheduleId());
        assertEquals(id, restored.getActivityId());
        assertEquals(3333, restored.getUid());
        assertEquals(1, player.packets.size());
        var notify = Protocol48.outbound(player.packets.get(0));
        assertEquals(29870, notify.getOpcode());
        var updated = (Message) field(parse("LDJDKKKOOAB", notify.getData()), 11);
        assertEquals(true, field(updated, 5));
        assertEquals(false, field(info(5999), 5));
        if (id == 2032) assertTrue(updated.hasField(updated.getDescriptorForType().findFieldByNumber(1128)));
    }

    @Test void savedReadStateIsReturnedAfterRelog() throws Exception {
        activity(2032, 4802);
        var document = mapper.toDocument(data.get(2032));
        document.put("openAnimationPlayedScheduleId", SCHEDULE);
        // Recreate both the persisted record and the per-login manager.
        data = new HashMap<>(Map.of(2032, mapper.fromDocument(PlayerActivityData.class, document)));
        player.activities = manager(player, data);
        var query = new PacketGetActivityInfoRsp(Set.of(2032), player.activities);
        var reply = Protocol48.outbound(query);
        assertEquals(3006, reply.getOpcode());
        var entry = (Message) ((List<?>) field(parse("PDNIDNPLGAO", reply.getData()), 1)).get(0);
        assertEquals(true, field(entry, 5), "Re-login must retain the viewed/new-activity state");
        assertTrue(writes.isEmpty(), "Reading a saved state must not rewrite it");
    }

    @Test void realSaveRoundTripRestoresTheViewedState() throws Exception {
        activity(2032, 4802);
        view(2032);
        data = new HashMap<>(Map.of(2032, mapper.fromDocument(PlayerActivityData.class, saved())));
        player.activities = manager(player, data);
        assertEquals(true, field(info(2032), 5));
    }

    @Test void readingOnePlayersActivityDoesNotClearAnotherPlayersHint() throws Exception {
        activity(2032, 4802);
        var other = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        other.packets = new ArrayList<>();
        other.activities = manager(other, new HashMap<>(Map.of(2032, PlayerActivityData.of()
                .uid(4444).activityId(2032).watcherInfoMap(new HashMap<>()).build())));
        view(2032);
        saved();
        assertEquals(true, field(info(2032), 5));
        var otherInfo = parse("PPEILGPDKBG", Protocol48.outbound("ActivityInfo",
                other.activities.getInfoProtoByActivityId(2032).toByteArray()));
        assertEquals(false, field(otherInfo, 5));
        assertTrue(other.packets.isEmpty());
    }

    @Test void repeatedViewsDoNotRepeatDatabaseWritesOrNotifications() throws Exception {
        activity(2032, 4802);
        view(2032);
        saved();
        view(2032);
        view(2032);
        assertEquals(1, player.packets.size());
        assertTrue(writes.isEmpty());
    }

    @Test void queryingActivitiesDoesNotMarkUnopenedPagesAsRead() throws Exception {
        activity(2032, 4802);
        activity(5200, 4801);
        for (int i = 0; i < 2; i++) {
            var response = new PacketGetActivityInfoRsp(Set.of(2032, 5200), player.activities);
            assertNotNull(Protocol48.outbound(response));
        }
        assertEquals(false, field(info(2032), 5));
        assertEquals(false, field(info(5200), 5));
        assertTrue(writes.isEmpty());
    }

    @Test void legacyRecordsWithoutTheReadFieldRemainUnread() throws Exception {
        activity(2032, 4802);
        var document = mapper.toDocument(data.get(2032));
        document.remove("openAnimationPlayedScheduleId");
        data.put(2032, mapper.fromDocument(PlayerActivityData.class, document));
        assertEquals(false, field(info(2032), 5));
    }

    @Test void aNewScheduleShowsItsOwnNewActivityHint() throws Exception {
        var config = activity(2032, 4802);
        view(2032);
        saved();
        config.setScheduleId(SCHEDULE + 1);
        assertEquals(false, field(info(2032), 5));
        view(2032);
        assertEquals(SCHEDULE + 1, mapper.fromDocument(PlayerActivityData.class, saved())
                .getOpenAnimationPlayedScheduleId());
        assertEquals(true, field(info(2032), 5));
    }

    @ParameterizedTest @ValueSource(ints = {0, 999999})
    void unknownActivitiesDoNotChangeAnySavedState(int id) throws Exception {
        activity(2032, 4802);
        view(id);
        assertEquals(false, field(info(2032), 5));
        assertTrue(writes.isEmpty());
        assertTrue(player.packets.isEmpty());
    }

    @Test void expiredAndMissingActivityRecordsAreIgnored() throws Exception {
        var config = activity(2032, 4802);
        config.setEndTime(new Date(1));
        view(2032);
        config.setEndTime(new Date(4132483199000L));
        data.clear();
        view(2032);
        assertTrue(writes.isEmpty());
        assertTrue(player.packets.isEmpty());
    }

    @Test void readingDoesNotCompleteWatchersClaimRewardsOrReplaceActivityDetails() throws Exception {
        activity(2032, 4802);
        var record = data.get(2032);
        record.setDetail(Map.of("progress", 17));
        record.getWatcherInfoMap().put(2032001, PlayerActivityData.WatcherInfo.of()
                .watcherId(2032001).curProgress(10).totalProgress(10).isTakenReward(false).build());
        view(2032);
        var restored = mapper.fromDocument(PlayerActivityData.class, saved());
        assertEquals(record.getDetail(), restored.getDetail());
        var watcher = restored.getWatcherInfoMap().get(2032001);
        assertEquals(10, watcher.getCurProgress());
        assertEquals(10, watcher.getTotalProgress());
        assertFalse(watcher.isTakenReward());
        assertEquals(record.getAllWatcherInfoList(), restored.getAllWatcherInfoList());
    }
}
