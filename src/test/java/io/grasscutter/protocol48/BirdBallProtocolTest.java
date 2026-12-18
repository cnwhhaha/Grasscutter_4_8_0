package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import com.mongodb.client.*;
import dev.morphia.*;
import dev.morphia.mapping.*;
import emu.grasscutter.database.DatabaseManager;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.proto48.BirdBallDetails48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Native 4.8 requests go through the real router; a fake datastore captures BSON writes. */
class BirdBallProtocolTest {
    private static final int ACTIVITY = 5200, SCHEDULE = 5200001;
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static MongoClient client;
    private static Mapper mapper;
    static {
        try (var input = BirdBallProtocolTest.class.getResourceAsStream("/protocol48/bird-ball-4.8.pb")) {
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
    private Map<Integer, ActivityConfigItem> configs, oldConfigs;
    private PlayerActivityData data;
    private Datastore oldDatastore;
    private BlockingQueue<Document> writes;
    private AtomicInteger savedCount;
    private Document saved;

    @BeforeAll static void setupMapper() {
        client = MongoClients.create("mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100");
        mapper = Morphia.createDatastore(client, "bird_ball_protocol_test",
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
        var field = ActivityManager.class.getDeclaredField("activityConfigItemMap");
        field.setAccessible(true);
        configs = (Map<Integer, ActivityConfigItem>) field.get(null);
        oldConfigs = new HashMap<>(configs);
        configs.clear();
        config = config(ACTIVITY, 4801, SCHEDULE);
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
    private ActivityConfigItem config(int activity, int type, int schedule) {
        var value = new ActivityConfigItem();
        value.setActivityId(activity); value.setActivityType(type); value.setScheduleId(schedule);
        value.setBeginTime(new Date(1546272000000L)); value.setOpenTime(value.getBeginTime());
        value.setEndTime(new Date(4132483199000L)); value.setCloseTime(value.getEndTime());
        value.setMeetCondList(List.of());
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(value); value.setActivityHandler(handler);
        configs.put(activity, value);
        return value;
    }
    private TestPlayer player(int uid) throws Exception {
        var owner = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        owner.setUid(uid); owner.packets = new ArrayList<>();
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
        configs.clear(); configs.putAll(oldConfigs);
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
        var packet = player.packets.stream().filter(p -> p.getOpcode() == cmd)
                .reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        var parsed = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(name), wire.getData());
        assertTrue(parsed.getUnknownFields().asMap().isEmpty());
        return parsed;
    }
    private int start(int activity, int type, int level) throws Exception {
        var request = message("DEAGCPLMEPH");
        integer(request, 11, activity); integer(request, 4, type); integer(request, 14, level);
        router.handle(session, 3703, new byte[0], request.build().toByteArray());
        var reply = reply(596, "AHNPEOAFCIK");
        assertEquals(activity, field(reply, 1)); assertEquals(level, field(reply, 6));
        assertEquals(type, ((Descriptors.EnumValueDescriptor) field(reply, 13)).getNumber());
        return (Integer) field(reply, 7);
    }
    private Message end(int level, boolean cancel, int score) throws Exception {
        return end(level, cancel, score, 2);
    }
    private Message end(int level, boolean cancel, int score, int statistic) throws Exception {
        var before = mapper.toDocument(data);
        router.handle(session, 552, new byte[0], endRequest(level, cancel, score, statistic));
        if (!before.equals(mapper.toDocument(data))) {
            saved = writes.poll(5, TimeUnit.SECONDS);
            assertNotNull(saved, "Completed results must persist");
        }
        return reply(5984, "OMHKIJGOPFI");
    }
    private byte[] endRequest(int level, boolean cancel, int score, int statistic) throws Exception {
        var request = message("OKOCHBOGLKB");
        integer(request, 5, ACTIVITY); integer(request, 6, 7); integer(request, 9, level);
        request.setField(request.getDescriptorForType().findFieldByNumber(4), cancel);
        if (score != -1) {
            var result = message("NCOMNOBBLBH");
            integer(result, 13, score); integer(result, 8, statistic);
            request.setField(request.getDescriptorForType().findFieldByNumber(1900), result.build());
        }
        return request.build().toByteArray();
    }
    private Message result(Message reply) { return (Message) field(reply, 1542); }
    private Message detail(TestPlayer owner) throws Exception {
        var wire = UnknownFieldSet.parseFrom(Protocol48.outbound("ActivityInfo",
                owner.activities.getInfoProtoByActivityId(ACTIVITY).toByteArray()));
        assertFalse(wire.hasField(60001));
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("NJDPOHOGCDM"),
                wire.getField(725).getLengthDelimitedList().get(0));
    }

    @ParameterizedTest @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8})
    void everySingleLevelStartsAndReceivesItsOwnSettlement(int level) throws Exception {
        assertEquals(0, start(ACTIVITY, 7, level));
        assertEquals(0, savedCount.get());
        var reply = end(level, false, level + 4);
        assertEquals(0, field(reply, 11));
        assertEquals(7, ((Descriptors.EnumValueDescriptor) field(reply, 8)).getNumber());
        assertEquals(level, field(result(reply), 7));
        assertEquals(level + 4, field(result(reply), 5));
        assertEquals(2, field(result(reply), 4));
        assertEquals(true, field(result(reply), 10));
        assertTrue(reply.hasField(reply.getDescriptorForType().findFieldByNumber(1542)));
        assertFalse(reply.hasField(reply.getDescriptorForType().findFieldByNumber(1186)));
        assertEquals(1, savedCount.get());
        assertTrue(player.packets.stream().anyMatch(p -> p.getClass().getSimpleName().equals("PacketActivityInfoNotify")));
    }
    @Test void literalNativeButtonRequestGetsASuccessfulResponse() throws Exception {
        router.handle(session, 3703, new byte[0], HexFormat.of().parseHex("200758d0287001"));
        assertEquals(0, field(reply(596, "AHNPEOAFCIK"), 7));
    }
    private UnknownFieldSet latestActivityInfo() throws Exception {
        var packet = player.packets.stream().filter(p -> p.getClass().getSimpleName().equals("PacketActivityInfoNotify"))
                .reduce((a, b) -> b).orElseThrow();
        return activityInfo(packet);
    }
    private static UnknownFieldSet activityInfo(BasePacket packet) throws Exception {
        var wire = Protocol48.outbound(packet);
        return UnknownFieldSet.parseFrom(UnknownFieldSet.parseFrom(wire.getData())
                .getField(11).getLengthDelimitedList().get(0));
    }
    @Test void startPublishesTheClientCompletionGateBeforeAcknowledgingTheStart() throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 1));
        assertEquals("PacketActivityInfoNotify", player.packets.get(0).getClass().getSimpleName());
        var state = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("OBMMEJPPDAF"),
                latestActivityInfo().getField(480).getLengthDelimitedList().get(0));
        // CMGBEJLGNPC.NAMEHEABMJK only submits completion if this type is 7.
        assertEquals(7, ((Descriptors.EnumValueDescriptor) field(state, 15)).getNumber());
        assertEquals(1, field(state, 11));
        assertEquals(0, field(end(1, false, 5), 11));
        var cleared = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("OBMMEJPPDAF"),
                latestActivityInfo().getField(480).getLengthDelimitedList().get(0));
        assertEquals(0, ((Descriptors.EnumValueDescriptor) field(cleared, 15)).getNumber());
    }
    @Test void cancellingClearsTheClientCompletionGate() throws Exception {
        start(ACTIVITY, 7, 1); end(1, true, -1);
        assertTrue(latestActivityInfo().getField(480).getLengthDelimitedList().get(0).isEmpty());
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void settlementAndPlayerLockedActivityRefreshCannotDeadlock(boolean cancel) throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 4));
        var manager = player.getActivityClientPlayManager();
        var managerHeld = new CountDownLatch(1);
        var playerHeld = new CountDownLatch(1);
        var request = UnknownFieldSet.parseFrom(endRequest(4, cancel, cancel ? -1 : 12, 2));
        var workers = Executors.newFixedThreadPool(2, task -> {
            var thread = new Thread(task, "bird-ball-settlement-regression");
            thread.setDaemon(true);
            return thread;
        });
        try {
            var finishing = workers.submit(() -> {
                synchronized (manager) {
                    managerHeld.countDown();
                    assertTrue(playerHeld.await(2, TimeUnit.SECONDS));
                    return manager.end(request);
                }
            });
            var refreshing = workers.submit(() -> {
                assertTrue(managerHeld.await(2, TimeUnit.SECONDS));
                // Player.onTick owns this monitor. Activity refreshes call
                // ActivityHandler.toProto, which reads the current-play gate.
                synchronized (player) {
                    playerHeld.countDown();
                    return Protocol48.outbound("ActivityInfo",
                            player.activities.getInfoProtoByActivityId(ACTIVITY).toByteArray());
                }
            });
            var refreshed = UnknownFieldSet.parseFrom(refreshing.get(3, TimeUnit.SECONDS));
            var gate = UnknownFieldSet.parseFrom(refreshed.getField(480).getLengthDelimitedList().get(0));
            assertEquals(List.of(7L), gate.getField(15).getVarintList());
            var response = finishing.get(3, TimeUnit.SECONDS);
            assertEquals(List.of(0L), UnknownFieldSet.parseFrom(response.getData()).getField(11).getVarintList());
            session.send(response);
            manager.sendActivityUpdate();
            assertTrue(latestActivityInfo().getField(480).getLengthDelimitedList().get(0).isEmpty());
            if (!cancel) assertNotNull(writes.poll(5, TimeUnit.SECONDS));
            assertEquals(cancel ? 0 : 1, savedCount.get());
        } finally {
            workers.shutdownNow();
        }
    }
    @Test void completionGateDoesNotDependOnTheTransientPersistenceBackReference() throws Exception {
        data.setPlayer(null);
        assertEquals(0, start(ACTIVITY, 7, 1));
        var state = UnknownFieldSet.parseFrom(latestActivityInfo().getField(480).getLengthDelimitedList().get(0));
        assertEquals(List.of(7L), state.getField(15).getVarintList());
        assertEquals(List.of(1L), state.getField(11).getVarintList());
        end(1, true, -1);
        assertTrue(latestActivityInfo().getField(480).getLengthDelimitedList().get(0).isEmpty());
    }
    @Test void maximumCoinLimitIsAnUnsigned32BitValueRatherThanAZeroBalance() throws Exception {
        start(ACTIVITY, 7, 1);
        assertEquals(List.of(0L), latestActivityInfo().getField(2042).getVarintList(),
                "Do not replace the obtained-coin counter with the acquisition limit");
        var bird = UnknownFieldSet.parseFrom(latestActivityInfo().getField(725).getLengthDelimitedList().get(0));
        assertEquals(List.of(4294967295L), latestActivityInfo().getField(138).getVarintList(),
                "The 4.8 UI cap and obtained counter were reversed; the cap belongs in tag 138");
        assertTrue(bird.getField(12).getVarintList().isEmpty(),
                "BirdBall detail tag 12 is the multiplayer total-win count");
        assertTrue(latestActivityInfo().getField(1019).getLengthDelimitedList().isEmpty());
    }
    @ParameterizedTest @ValueSource(ints = {0, 9, 999})
    void invalidLevelsCannotStart(int level) throws Exception {
        assertNotEquals(0, start(ACTIVITY, 7, level));
        assertEquals(0, savedCount.get());
    }
    @Test void unrelatedActivityOrPlayTypeCannotStart() throws Exception {
        assertNotEquals(0, start(9999, 7, 1));
        assertNotEquals(0, start(ACTIVITY, 8, 1));
    }
    @Test void closedAndFutureActivitiesCannotStart() throws Exception {
        config.setCloseTime(new Date(1));
        assertNotEquals(0, start(ACTIVITY, 7, 1));
        config.setCloseTime(config.getEndTime());
        config.setBeginTime(new Date(System.currentTimeMillis() + 86400000L));
        assertNotEquals(0, start(ACTIVITY, 7, 1));
    }
    @Test void levelOpeningDaysComeFromTheRealConfiguration() throws Exception {
        config.setBeginTime(new Date(System.currentTimeMillis() - 3600000));
        config.setOpenTime(config.getBeginTime());
        assertNotEquals(0, start(ACTIVITY, 7, 3));
        assertEquals(0, start(ACTIVITY, 7, 2));
        end(2, true, -1);
        config.setBeginTime(new Date(System.currentTimeMillis() - 86400000L - 3600000));
        config.setOpenTime(config.getBeginTime());
        assertNotEquals(0, start(ACTIVITY, 7, 5));
        assertEquals(0, start(ACTIVITY, 7, 4));
    }
    @Test void cancellationWithoutStatisticsAcknowledgesExitAndAllowsRetry() throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 1));
        var reply = end(1, true, -1);
        assertEquals(0, field(reply, 11)); assertEquals(true, field(reply, 3));
        assertEquals(0, savedCount.get());
        assertEquals(0, start(ACTIVITY, 7, 8));
    }
    @Test void missingOrOverflowingStatisticsCannotFinishButCancellationWorks() throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 1));
        assertNotEquals(0, field(end(1, false, -1), 11));
        assertNotEquals(0, field(end(1, false, Integer.MIN_VALUE), 11));
        assertEquals(0, savedCount.get());
        assertEquals(0, field(end(1, true, -1), 11));
    }
    @Test void finishWithoutStartingOrForADifferentLevelCannotSave() throws Exception {
        assertNotEquals(0, field(end(1, false, 10), 11));
        assertEquals(0, start(ACTIVITY, 7, 1));
        assertNotEquals(0, field(end(2, false, 10), 11));
        assertEquals(0, savedCount.get());
        assertEquals(0, field(end(1, false, 10), 11));
    }
    @Test void duplicateStartsAndFinishesAreIdempotent() throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 1));
        assertEquals(0, start(ACTIVITY, 7, 1));
        assertEquals(10904, start(ACTIVITY, 7, 2));
        var original = end(1, false, 10).toByteArray();
        assertArrayEquals(original, end(1, false, 10).toByteArray());
        assertEquals(1, savedCount.get());
    }
    @Test void anotherClientGameCannotReplaceARunningBirdBallLevel() throws Exception {
        config(2032, 4802, 2032001);
        player.activities.getPlayerActivityDataMap().put(2032,
                PlayerActivityData.of().uid(3333).activityId(2032).watcherInfoMap(new HashMap<>()).build());
        assertEquals(0, start(ACTIVITY, 7, 1));
        assertNotEquals(0, start(2032, 8, 1));
        assertEquals(0, field(end(1, false, 10), 11));
    }
    @Test void lowerScoresAndZeroScoresPreserveCorrectCompletionAndPersonalBests() throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 2));
        assertEquals(false, field(result(end(2, false, 0)), 10));
        assertEquals(1, savedCount.get());
        assertEquals(0, start(ACTIVITY, 7, 2));
        assertEquals(true, field(result(end(2, false, 10)), 10));
        assertEquals(0, start(ACTIVITY, 7, 2));
        assertEquals(false, field(result(end(2, false, 5)), 10));
        assertEquals(5, field(result(reply(5984, "OMHKIJGOPFI")), 5));
        assertEquals(2, savedCount.get());
        var levels = (List<?>) field(detail(player), 4);
        assertEquals(10, field((Message) levels.get(1), 3));
    }
    private static List<Integer> attained(Message result) {
        return ((List<?>) field(result, 3)).stream().map(entry -> (Integer) field((Message) entry, 1)).toList();
    }
    private Message singleLevel(TestPlayer owner, int level) throws Exception {
        return (Message) ((List<?>) field(detail(owner), 4)).get(level - 1);
    }
    @Test void twelvePointsCompletesAllThreeRealLevelFourGoals() throws Exception {
        start(ACTIVITY, 7, 4);
        var result = result(end(4, false, 12));
        assertEquals(List.of(273, 274, 275), attained(result));
        assertEquals(List.of(100, 100, 50), ((List<?>) field(result, 3)).stream()
                .map(entry -> field((Message) entry, 2)).toList());
        assertEquals(List.of(273, 274, 275), field(singleLevel(player, 4), 14));
        assertEquals(Set.of(273, 274, 275), data.getBirdBallGoalIds(SCHEDULE));
    }
    @Test void completionPublishesGoalsBeforeSettlementWithoutClearingTheRunningPlayGateEarly() throws Exception {
        start(ACTIVITY, 7, 4);
        player.packets.clear();
        end(4, false, 12);
        assertEquals(List.of("PacketActivityInfoNotify", "ClientPlayPacket", "PacketActivityInfoNotify"),
                player.packets.stream().map(packet -> packet.getClass().getSimpleName()).toList());
        var beforeResult = activityInfo(player.packets.get(0));
        var running = UnknownFieldSet.parseFrom(beforeResult.getField(480).getLengthDelimitedList().get(0));
        assertEquals(List.of(7L), running.getField(15).getVarintList());
        assertEquals(List.of(4L), running.getField(11).getVarintList());
        var bird = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("NJDPOHOGCDM"),
                beforeResult.getField(725).getLengthDelimitedList().get(0));
        assertEquals(List.of(273, 274, 275), field((Message) ((List<?>) field(bird, 4)).get(3), 14));
        assertTrue(activityInfo(player.packets.get(2)).getField(480).getLengthDelimitedList().get(0).isEmpty());
    }
    @Test void cancellationDoesNotPublishAnExtraRunningStateBeforeItsReply() throws Exception {
        start(ACTIVITY, 7, 4);
        player.packets.clear();
        end(4, true, 12);
        assertEquals(List.of("ClientPlayPacket", "PacketActivityInfoNotify"),
                player.packets.stream().map(packet -> packet.getClass().getSimpleName()).toList());
    }
    @Test void onePointBelowTheFinalThresholdDoesNotCompleteTheFinalGoal() throws Exception {
        start(ACTIVITY, 7, 4);
        assertEquals(List.of(273, 274), attained(result(end(4, false, 11))));
        assertEquals(List.of(273, 274), field(singleLevel(player, 4), 14));
    }
    @Test void kickoutGoalsUseTheSubmittedKickoutStatisticRatherThanRawScore() throws Exception {
        start(ACTIVITY, 7, 1);
        assertEquals(List.of(), attained(result(end(1, false, 999, 1))));
        start(ACTIVITY, 7, 1);
        var reached = result(end(1, false, 0, 3));
        assertEquals(List.of(282, 283), attained(reached));
        assertEquals(true, field(reached, 10));
        assertEquals(999, data.getBirdBallScores(SCHEDULE).get(1));
        assertEquals(3, data.getBirdBallStatistics(SCHEDULE).get(1));
    }
    @Test void previouslyAttainedGoalsAreNotReportedAsNewAgain() throws Exception {
        start(ACTIVITY, 7, 4); end(4, false, 11);
        start(ACTIVITY, 7, 4);
        assertEquals(List.of(275), attained(result(end(4, false, 12))));
        int before = savedCount.get();
        start(ACTIVITY, 7, 4);
        assertEquals(List.of(), attained(result(end(4, false, 12))));
        assertEquals(before, savedCount.get());
        assertEquals(List.of(273, 274, 275), field(singleLevel(player, 4), 14));
    }
    @Test void cancelledStatisticsDoNotAwardOrPersistGoals() throws Exception {
        start(ACTIVITY, 7, 4); end(4, true, 12);
        assertTrue(data.getBirdBallGoalIds(SCHEDULE).isEmpty());
        assertTrue(data.getBirdBallStatistics(SCHEDULE).isEmpty());
        assertEquals(0, savedCount.get());
    }
    @Test void bsonReloadRestoresGoalsAndStatisticsWithoutLeakingAcrossSchedules() throws Exception {
        start(ACTIVITY, 7, 1); end(1, false, 4, 3);
        var restored = mapper.fromDocument(PlayerActivityData.class, saved);
        var relogged = player(3333);
        restored.setPlayer(relogged);
        relogged.activities.getPlayerActivityDataMap().put(ACTIVITY, restored);
        assertEquals(Set.of(282, 283), restored.getBirdBallGoalIds(SCHEDULE));
        assertEquals(3, restored.getBirdBallStatistics(SCHEDULE).get(1));
        assertEquals(List.of(282, 283), field(singleLevel(relogged, 1), 14));
        assertTrue(restored.getBirdBallGoalIds(SCHEDULE + 1).isEmpty());
        assertTrue(restored.getBirdBallStatistics(SCHEDULE + 1).isEmpty());
        config.setScheduleId(SCHEDULE + 1);
        assertEquals(List.of(), field(singleLevel(relogged, 1), 14));
    }
    @Test void realEightLevelThresholdsChooseTheCorrectMetric() {
        int[][] thresholds = {{2,3,5},{8,10,14},{1,2,3},{6,8,12},
                {1,2,3},{12,14,18},{2,3,5},{16,20,24}};
        for (int level = 1; level <= thresholds.length; level++) {
            assertEquals(level % 2 == 1, BirdBallDetails48.isKickout(level));
            assertArrayEquals(thresholds[level - 1], BirdBallDetails48.goals(level).stream()
                    .mapToInt(BirdBallDetails48.Goal::threshold).toArray());
            int maximum = thresholds[level - 1][2];
            assertEquals(3, BirdBallDetails48.attainedGoals(level, maximum, maximum).size());
            assertEquals(2, BirdBallDetails48.attainedGoals(level, maximum - 1, maximum - 1).size());
        }
    }
    @Test void bsonReloadRestoresNativeScoresAndIsolatesOtherPlayersAndSchedules() throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 2)); end(2, false, 14);
        var restored = mapper.fromDocument(PlayerActivityData.class, saved);
        var relogged = player(3333);
        restored.setPlayer(relogged);
        relogged.activities.getPlayerActivityDataMap().put(ACTIVITY, restored);
        var levels = (List<?>) field(detail(relogged), 4);
        assertEquals(8, levels.size());
        assertEquals(14, field((Message) levels.get(1), 3));
        assertEquals(true, field((Message) levels.get(1), 1));
        assertEquals(false, field((Message) levels.get(0), 1));
        var other = player(4444);
        other.activities.getPlayerActivityDataMap().put(ACTIVITY,
                PlayerActivityData.of().uid(4444).activityId(ACTIVITY).watcherInfoMap(new HashMap<>()).build());
        assertEquals(0, field((Message) ((List<?>) field(detail(other), 4)).get(1), 3));
        config.setScheduleId(SCHEDULE + 1);
        assertEquals(0, field((Message) ((List<?>) field(detail(relogged), 4)).get(1), 3));
    }
    @Test void scheduleChangesRejectUnfinishedRunsAndCachedOldResults() throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 1));
        config.setScheduleId(SCHEDULE + 1);
        assertNotEquals(0, field(end(1, false, 10), 11));
        assertEquals(0, savedCount.get());
        assertEquals(0, start(ACTIVITY, 7, 1)); end(1, false, 10);
        config.setScheduleId(SCHEDULE + 2);
        assertNotEquals(0, field(end(1, false, 10), 11));
    }
    @Test void reloginCannotFinishAnUnstartedRun() throws Exception {
        assertEquals(0, start(ACTIVITY, 7, 1));
        var relogged = player(3333);
        relogged.activities.getPlayerActivityDataMap().put(ACTIVITY, data);
        session.player = relogged; player = relogged;
        assertNotEquals(0, field(end(1, false, 10), 11));
        assertEquals(0, savedCount.get());
    }
}
