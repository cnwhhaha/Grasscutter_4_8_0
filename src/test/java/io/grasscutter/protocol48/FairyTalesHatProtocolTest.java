package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import com.google.protobuf.*;
import com.mongodb.client.*;
import dev.morphia.*;
import emu.grasscutter.database.DatabaseManager;
import dev.morphia.mapping.Mapper;
import dev.morphia.mapping.MapperOptions;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.lang.reflect.Proxy;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Native requests pass through the actual router and restore saved hat scores after relogin. */
class FairyTalesHatProtocolTest {
    private static final int ACTIVITY = 2032, SCHEDULE = 2032001;
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static MongoClient client;
    private static Mapper mapper;
    static {
        try (var input = FairyTalesHatProtocolTest.class.getResourceAsStream("/protocol48/client-play-hat-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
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
        SessionState state;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return state; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }
    private TestPlayer player;
    private TestSession session;
    private GameServerPacketHandler router;
    private ActivityConfigItem config;
    private Map<Integer, ActivityConfigItem> configs;
    private Map<Integer, ActivityConfigItem> oldConfigs;
    private PlayerActivityData data;
    private Datastore oldDatastore;
    private BlockingQueue<Document> writes;
    private AtomicInteger savedCount;
    private Document savedDocument;
    private boolean oldQuesting;

    @BeforeAll static void setupMapper() {
        assertNotNull(Grasscutter.getConfig());
        client = MongoClients.create("mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100");
        mapper = Morphia.createDatastore(client, "hat_protocol_test",
                MapperOptions.builder().storeEmpties(true).storeNulls(false).build()).getMapper();
        mapper.map(PlayerActivityData.class, PlayerActivityData.FairyTalesHatRecord.class);
    }
    @AfterAll static void closeMapper() { client.close(); }
    private static void set(Object target, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
    @SuppressWarnings("unchecked")
    @BeforeEach void setup() throws Exception {
        oldQuesting = GAME_OPTIONS.questing.enabled;
        GAME_OPTIONS.questing.enabled = false;
        var field = ActivityManager.class.getDeclaredField("activityConfigItemMap");
        field.setAccessible(true);
        configs = (Map<Integer, ActivityConfigItem>) field.get(null);
        oldConfigs = new HashMap<>(configs);
        configs.clear();
        config = new ActivityConfigItem();
        config.setActivityId(ACTIVITY);
        config.setActivityType(4802);
        config.setScheduleId(SCHEDULE);
        config.setBeginTime(new Date(1546272000000L));
        config.setOpenTime(config.getBeginTime());
        config.setEndTime(new Date(4132483199000L));
        config.setCloseTime(config.getEndTime());
        config.setMeetCondList(List.of());
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(config);
        config.setActivityHandler(handler);
        configs.put(ACTIVITY, config);
        player = player(3333);
        writes = new LinkedBlockingQueue<>();
        savedCount = new AtomicInteger();
        oldDatastore = DatabaseManager.getGameDatastore();
        var capture = (Datastore) Proxy.newProxyInstance(Datastore.class.getClassLoader(),
                new Class<?>[]{Datastore.class}, (proxy, method, args) -> {
                    if (method.getName().equals("save")) {
                        savedCount.incrementAndGet();
                        writes.add(mapper.toDocument(args[0]));
                        return args[0];
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        set(null, DatabaseManager.class, "gameDatastore", capture);
        data = PlayerActivityData.of().uid(3333).activityId(ACTIVITY).watcherInfoMap(new HashMap<>()).build();
        data.setPlayer(player);
        player.activities.getPlayerActivityDataMap().put(ACTIVITY, data);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        session.state = GameSession.SessionState.ACTIVE;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerActivityStartClientPlayReq.class);
        router.registerPacketHandler(HandlerActivityEndClientPlayReq.class);
    }
    private TestPlayer player(int uid) throws Exception {
        var owner = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        owner.setUid(uid);
        owner.packets = new ArrayList<>();
        var manager = (ActivityManager) MEMORY.allocateInstance(ActivityManager.class);
        set(manager, BasePlayerManager.class, "player", owner);
        set(manager, ActivityManager.class, "playerActivityDataMap", new HashMap<Integer, PlayerActivityData>());
        set(manager, ActivityManager.class, "conditionExecutor", new ActivityConditionExecutor() {
            @Override public List<Integer> getMeetActivitiesConditions(List<Integer> ids) { return List.of(); }
            @Override public boolean meetsCondition(int id) { return false; }
        });
        owner.activities = manager;
        return owner;
    }
    @AfterEach void restore() throws Exception {
        set(null, DatabaseManager.class, "gameDatastore", oldDatastore);
        GAME_OPTIONS.questing.enabled = oldQuesting;
        configs.clear();
        configs.putAll(oldConfigs);
    }
    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }
    private static DynamicMessage.Builder message(String name) {
        return DynamicMessage.newBuilder(NATIVE.findMessageTypeByName(name));
    }
    private static void integer(DynamicMessage.Builder message, int tag, int value) {
        var field = message.getDescriptorForType().findFieldByNumber(tag);
        message.setField(field, field.getType() == Descriptors.FieldDescriptor.Type.ENUM
                ? field.getEnumType().findValueByNumber(value) : value);
    }
    private Message reply(int cmd, String name) throws Exception {
        var packet = player.packets.stream().map(p -> {
            try { return Protocol48.outbound(p); } catch (Exception e) { throw new RuntimeException(e); }
        }).filter(Objects::nonNull).filter(p -> p.getOpcode() == cmd).reduce((a, b) -> b).orElseThrow();
        var parsed = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(name), packet.getData());
        assertTrue(parsed.getUnknownFields().asMap().isEmpty());
        return parsed;
    }
    private void start(int activity, int type, int level) {
        var request = message("DEAGCPLMEPH");
        integer(request, 11, activity); integer(request, 4, type); integer(request, 14, level);
        router.handle(session, 3703, new byte[0], request.build().toByteArray());
    }
    private void end(int level, boolean cancel, int score) throws Exception {
        var before = mapper.toDocument(data);
        var request = message("OKOCHBOGLKB");
        integer(request, 5, ACTIVITY); integer(request, 6, 8); integer(request, 9, level);
        request.setField(request.getDescriptorForType().findFieldByNumber(4), cancel);
        if (score >= 0) {
            var result = message("BLABKEKPNGN");
            integer(result, 12, score);
            integer(result, 10, 120);
            request.setField(request.getDescriptorForType().findFieldByNumber(1864), result.build());
        }
        router.handle(session, 552, new byte[0], request.build().toByteArray());
        if (!before.equals(mapper.toDocument(data))) {
            savedDocument = writes.poll(5, TimeUnit.SECONDS);
            assertNotNull(savedDocument, "A completed round must persist before relogin");
        }
    }
    private Message endReply() throws Exception { return reply(5984, "OMHKIJGOPFI"); }
    private Message result() throws Exception { return (Message) field(endReply(), 1186); }

    @Test void nativeStartRequestIsRegistered() {
        assertEquals(3703, Protocol48.opcode("ActivityStartClientPlayReq"));
        assertEquals(596, Protocol48.opcode("ActivityStartClientPlayRsp"));
    }

    @Test void nativeEndRequestIsRegistered() {
        assertEquals(552, Protocol48.opcode("ActivityEndClientPlayReq"));
        assertEquals(5984, Protocol48.opcode("ActivityEndClientPlayRsp"));
    }

    @ParameterizedTest @ValueSource(ints = {1, 2, 3})
    void everyHatLevelAcknowledgesStartAndReturnsAResult(int level) throws Exception {
        start(ACTIVITY, 8, level);
        var start = reply(596, "AHNPEOAFCIK");
        assertEquals(0, field(start, 7));
        assertEquals(ACTIVITY, field(start, 1));
        assertEquals(level, field(start, 6));
        assertEquals(8, ((Descriptors.EnumValueDescriptor) field(start, 13)).getNumber());
        end(level, false, 1350 + level);
        assertEquals(0, field(endReply(), 11));
        assertEquals(level, field(endReply(), 6));
        assertEquals(1350 + level, field(result(), 12));
        assertEquals(true, field(result(), 7));
        assertEquals(true, field(result(), 9));
        assertEquals(1, savedCount.get());
    }
    @Test void finishingUpdatesActivityInfoAndSurvivesBsonReload() throws Exception {
        start(ACTIVITY, 8, 2); end(2, false, 2600);
        var restored = mapper.fromDocument(PlayerActivityData.class, savedDocument);
        assertEquals(2600, restored.getFairyTalesHatRecords(SCHEDULE).get(2).getScore());
        var other = player(3333);
        other.activities.getPlayerActivityDataMap().put(ACTIVITY, restored);
        var wire = UnknownFieldSet.parseFrom(Protocol48.outbound("ActivityInfo",
                other.activities.getInfoProtoByActivityId(ACTIVITY).toByteArray()));
        assertFalse(wire.hasField(60000));
        var detail = UnknownFieldSet.parseFrom(wire.getField(1128).getLengthDelimitedList().get(0));
        var saved = detail.getField(13).getLengthDelimitedList().stream()
                .map(bytes -> { try { return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("IFKLEFLFLFP"), bytes); }
                    catch (Exception e) { throw new RuntimeException(e); } })
                .filter(level -> field(level, 15).equals(2)).findFirst().orElseThrow();
        assertEquals(2600, field(saved, 7));
        assertEquals(true, field(saved, 13));
        assertTrue(player.packets.stream().anyMatch(p -> p.getClass().getSimpleName().equals("PacketActivityInfoNotify")));
    }
    @Test void cancelAcknowledgesExitWithoutAwardingACompletedRun() throws Exception {
        start(ACTIVITY, 8, 1); end(1, true, 2500);
        assertEquals(0, field(endReply(), 11));
        assertEquals(true, field(endReply(), 3));
        assertEquals(false, field(result(), 7));
        assertEquals(false, field(result(), 9));
        assertEquals(0, savedCount.get());
        start(ACTIVITY, 8, 3);
        assertEquals(0, field(reply(596, "AHNPEOAFCIK"), 7));
    }
    @Test void cancelMayOmitTheStatisticsObject() throws Exception {
        start(ACTIVITY, 8, 1); end(1, true, -1);
        assertEquals(0, field(endReply(), 11));
        assertEquals(false, field(result(), 7));
    }
    @Test void duplicateFinishReturnsTheSameResultWithoutSavingTwice() throws Exception {
        start(ACTIVITY, 8, 1); end(1, false, 1200);
        var original = endReply().toByteArray();
        end(1, false, 1200);
        assertArrayEquals(original, endReply().toByteArray());
        assertEquals(1, savedCount.get());
    }
    @Test void aLowerScorePreservesThePersonalBest() throws Exception {
        start(ACTIVITY, 8, 1); end(1, false, 2500);
        start(ACTIVITY, 8, 1); end(1, false, 800);
        assertEquals(800, field(result(), 12));
        assertEquals(false, field(result(), 9));
        assertEquals(2500, data.getFairyTalesHatRecords(SCHEDULE).get(1).getScore());
        assertEquals(1, savedCount.get());
    }
    @Test void zeroScoreStillRecordsACompletedRound() throws Exception {
        start(ACTIVITY, 8, 1); end(1, false, 0);
        assertEquals(true, field(result(), 7));
        assertEquals(false, field(result(), 9));
        assertEquals(1, savedCount.get());
    }
    @Test void missingStatisticsCannotFinishButThePlayerCanCancel() throws Exception {
        start(ACTIVITY, 8, 1); end(1, false, -1);
        assertNotEquals(0, field(endReply(), 11));
        assertEquals(0, savedCount.get());
        end(1, true, -1);
        assertEquals(0, field(endReply(), 11));
    }
    @Test void finishWithoutStartingIsRejectedAndCannotChangeRecords() throws Exception {
        end(1, false, 9000);
        assertNotEquals(0, field(endReply(), 11));
        assertEquals(0, savedCount.get());
    }
    @Test void finishingADifferentLevelDoesNotConsumeTheActiveRun() throws Exception {
        start(ACTIVITY, 8, 1); end(2, false, 9000);
        assertNotEquals(0, field(endReply(), 11));
        end(1, false, 1200);
        assertEquals(0, field(endReply(), 11));
        assertEquals(Set.of(1), data.getFairyTalesHatRecords(SCHEDULE).keySet());
    }
    @Test void duplicateStartIsAcknowledgedAndOtherLevelsCannotReplaceIt() throws Exception {
        start(ACTIVITY, 8, 1); start(ACTIVITY, 8, 1);
        assertEquals(0, field(reply(596, "AHNPEOAFCIK"), 7));
        start(ACTIVITY, 8, 2);
        assertEquals(10904, field(reply(596, "AHNPEOAFCIK"), 7));
        end(1, true, -1);
        assertEquals(0, field(endReply(), 11));
    }
    @ParameterizedTest @ValueSource(ints = {0, 4, 999})
    void invalidLevelsReceiveErrorsInsteadOfLeavingTheClientWaiting(int level) throws Exception {
        start(ACTIVITY, 8, level);
        assertNotEquals(0, field(reply(596, "AHNPEOAFCIK"), 7));
        assertEquals(0, savedCount.get());
    }
    @Test void unrelatedActivityAndPlayTypesAreRejected() throws Exception {
        start(9999, 8, 1);
        assertNotEquals(0, field(reply(596, "AHNPEOAFCIK"), 7));
        start(ACTIVITY, 7, 1);
        assertNotEquals(0, field(reply(596, "AHNPEOAFCIK"), 7));
    }
    @Test void closedActivityCannotStart() throws Exception {
        config.setCloseTime(new Date(1));
        start(ACTIVITY, 8, 1);
        assertNotEquals(0, field(reply(596, "AHNPEOAFCIK"), 7));
    }
    @Test void scheduleChangeCannotApplyTheOldRunToTheNewSchedule() throws Exception {
        start(ACTIVITY, 8, 1);
        config.setScheduleId(SCHEDULE + 1);
        end(1, false, 2500);
        assertNotEquals(0, field(endReply(), 11));
        assertEquals(0, savedCount.get());
    }
    @Test void savedScoresAreIsolatedBySchedule() throws Exception {
        start(ACTIVITY, 8, 1); end(1, false, 2500);
        assertTrue(data.getFairyTalesHatRecords(SCHEDULE + 1).isEmpty());
        config.setScheduleId(SCHEDULE + 1);
        start(ACTIVITY, 8, 2); end(2, false, 600);
        assertEquals(Set.of(2), data.getFairyTalesHatRecords(SCHEDULE + 1).keySet());
    }
    @Test void aNewLoginDoesNotInheritAnUnfinishedRun() throws Exception {
        start(ACTIVITY, 8, 1);
        var relogged = player(3333);
        relogged.activities.getPlayerActivityDataMap().put(ACTIVITY, data);
        session.player = relogged;
        player = relogged;
        end(1, false, 2500);
        assertNotEquals(0, field(endReply(), 11));
        assertEquals(0, savedCount.get());
    }
    @Test void inactiveSessionsCannotStartClientGames() {
        session.state = GameSession.SessionState.INACTIVE;
        start(ACTIVITY, 8, 1);
        assertTrue(player.packets.isEmpty());
    }
}
