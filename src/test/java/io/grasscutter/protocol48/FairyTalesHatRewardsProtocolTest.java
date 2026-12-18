package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import com.google.gson.*;
import com.google.protobuf.*;
import com.mongodb.client.*;
import dev.morphia.*;
import dev.morphia.mapping.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.activity.ActivityWatcherData;
import emu.grasscutter.database.*;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Real 4.8 objectives and rewards -> native claim request -> real inventory -> BSON restore. */
class FairyTalesHatRewardsProtocolTest {
    private static final int ACTIVITY = 2032, SCHEDULE = 2032001;
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static MongoClient client;
    private static Mapper mapper;
    private static Map<Integer, ActivityWatcherData> oldWatchers;
    private static Map<Integer, RewardData> oldRewards;
    private static Map<Integer, ItemData> oldItems;
    static {
        try (var input = FairyTalesHatRewardsProtocolTest.class.getResourceAsStream("/protocol48/hat-rewards-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }
    public static class TestPlayer extends Player {
        ActivityManager activities;
        List<BasePacket> packets = new ArrayList<>();
        int saves;
        int savedPrimogems, savedMora;
        @Override public ActivityManager getActivityManager() { return activities; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() { saves++; savedPrimogems = getPrimogems(); savedMora = getMora(); }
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
    private PlayerActivityData data;
    private ActivityConfigItem config;
    private Map<Integer, ActivityConfigItem> configs, oldConfigs;
    private Datastore oldDatastore;
    private List<Document> activityWrites;
    private List<Document> itemWrites;
    private boolean oldQuesting;

    @BeforeAll static void setupResources() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        oldWatchers = new HashMap<>(GameData.getActivityWatcherDataMap());
        oldRewards = new HashMap<>(GameData.getRewardDataMap());
        oldItems = new HashMap<>(GameData.getItemDataMap());
        for (var row : rows("NewActivityWatcherConfigData")) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (id < 12032201 || id > 12032209) continue;
            var watcher = JSON.fromJson(row, ActivityWatcherData.class);
            watcher.onLoad();
            GameData.getActivityWatcherDataMap().put(id, watcher);
        }
        var itemIds = new HashSet<Integer>();
        for (var row : rows("RewardExcelConfigData")) {
            int id = row.getAsJsonObject().get("rewardId").getAsInt();
            if (id < 3103301 || id > 3103309) continue;
            var reward = JSON.fromJson(row, RewardData.class);
            reward.onLoad();
            GameData.getRewardDataMap().put(id, reward);
            reward.getRewardItemList().forEach(item -> itemIds.add(item.getItemId()));
        }
        for (var row : rows("MaterialExcelConfigData")) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (itemIds.contains(id)) GameData.getItemDataMap().put(id, JSON.fromJson(row, ItemData.class));
        }
        client = MongoClients.create("mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100");
        mapper = Morphia.createDatastore(client, "hat_reward_protocol_test",
                MapperOptions.builder().storeEmpties(true).storeNulls(false).build()).getMapper();
        mapper.map(PlayerActivityData.class, PlayerActivityData.WatcherInfo.class,
                PlayerActivityData.FairyTalesHatRecord.class, GameItem.class);
    }
    private static JsonArray rows(String name) throws Exception {
        return JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput", name + ".json"))).getAsJsonArray();
    }
    @AfterAll static void restoreResources() {
        client.close();
        GameData.getActivityWatcherDataMap().clear(); GameData.getActivityWatcherDataMap().putAll(oldWatchers);
        GameData.getRewardDataMap().clear(); GameData.getRewardDataMap().putAll(oldRewards);
        GameData.getItemDataMap().clear(); GameData.getItemDataMap().putAll(oldItems);
    }
    private static void set(Object target, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    @SuppressWarnings("unchecked")
    @BeforeEach void setup() throws Exception {
        oldQuesting = GAME_OPTIONS.questing.enabled; GAME_OPTIONS.questing.enabled = false;
        var field = ActivityManager.class.getDeclaredField("activityConfigItemMap"); field.setAccessible(true);
        configs = (Map<Integer, ActivityConfigItem>) field.get(null);
        oldConfigs = new HashMap<>(configs); configs.clear();
        config = new ActivityConfigItem(); config.setActivityId(ACTIVITY); config.setActivityType(4802);
        config.setScheduleId(SCHEDULE); config.setBeginTime(new Date(1546272000000L));
        config.setOpenTime(config.getBeginTime()); config.setEndTime(new Date(4132483199000L));
        config.setCloseTime(config.getEndTime()); config.setMeetCondList(List.of());
        var handler = new DefaultActivityHandler(); handler.setActivityConfigItem(config); config.setActivityHandler(handler);
        configs.put(ACTIVITY, config);
        player = new TestPlayer(); player.setUid(3333);
        var manager = (ActivityManager) MEMORY.allocateInstance(ActivityManager.class);
        set(manager, BasePlayerManager.class, "player", player);
        set(manager, ActivityManager.class, "playerActivityDataMap", new HashMap<Integer, PlayerActivityData>());
        set(manager, ActivityManager.class, "conditionExecutor", new ActivityConditionExecutor() {
            @Override public List<Integer> getMeetActivitiesConditions(List<Integer> ids) { return List.of(); }
            @Override public boolean meetsCondition(int id) { return false; }
        });
        player.activities = manager;
        data = freshData(); manager.getPlayerActivityDataMap().put(ACTIVITY, data);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class); session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerActivityTakeWatcherRewardBatchReq.class);
        router.registerPacketHandler(HandlerActivityTakeWatcherRewardReq.class);
        router.registerPacketHandler(HandlerActivityStartClientPlayReq.class);
        router.registerPacketHandler(HandlerActivityEndClientPlayReq.class);
        activityWrites = Collections.synchronizedList(new ArrayList<>());
        itemWrites = Collections.synchronizedList(new ArrayList<>());
        oldDatastore = DatabaseManager.getGameDatastore();
        var capture = (Datastore) Proxy.newProxyInstance(Datastore.class.getClassLoader(),
                new Class<?>[]{Datastore.class}, (proxy, method, args) -> {
                    if (method.getName().equals("save")) {
                        if (args[0] instanceof PlayerActivityData) activityWrites.add(mapper.toDocument(args[0]));
                        else if (args[0] instanceof GameItem) itemWrites.add(mapper.toDocument(args[0]));
                        return args[0];
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        set(null, DatabaseManager.class, "gameDatastore", capture);
    }
    private PlayerActivityData freshData() {
        var watchers = new HashMap<Integer, PlayerActivityData.WatcherInfo>();
        for (int id = 12032201; id <= 12032209; id++) watchers.put(id, PlayerActivityData.WatcherInfo.of()
                .watcherId(id).totalProgress(1).curProgress(0).isTakenReward(false).build());
        return PlayerActivityData.of().uid(3333).activityId(ACTIVITY).watcherInfoMap(watchers).player(player).build();
    }
    private void flushWrites() throws Exception {
        // Wait for every worker to finish prior jobs before restoring the real datastore.
        var executor = (ThreadPoolExecutor) DatabaseHelper.getEventExecutor();
        var barrier = new CyclicBarrier(executor.getCorePoolSize() + 1);
        for (int i = 0; i < executor.getCorePoolSize(); i++) executor.submit(() -> { try { barrier.await(5, TimeUnit.SECONDS); }
            catch (Exception exception) { throw new RuntimeException(exception); } });
        barrier.await(5, TimeUnit.SECONDS);
    }
    @AfterEach void restore() throws Exception {
        flushWrites();
        set(null, DatabaseManager.class, "gameDatastore", oldDatastore);
        configs.clear(); configs.putAll(oldConfigs); GAME_OPTIONS.questing.enabled = oldQuesting;
    }
    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }
    private Message packet(int opcode, String name) throws Exception {
        BasePacket last = null;
        for (var source : player.packets) { var wire = Protocol48.outbound(source);
            if (wire != null && wire.getOpcode() == opcode) last = wire; }
        assertNotNull(last, "The native request must receive its native response");
        var parsed = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(name), last.getData());
        assertTrue(parsed.getUnknownFields().asMap().isEmpty()); return parsed;
    }
    private void claim(int activity, int... ids) {
        var type = NATIVE.findMessageTypeByName("GHECLEJDLEA");
        var request = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(7), activity);
        for (int id : ids) request.addRepeatedField(type.findFieldByNumber(2), id);
        router.handle(session, 9829, new byte[0], request.build().toByteArray());
    }
    private Message claimReply() throws Exception { return packet(7118, "FAMILEAPHJB"); }
    private Message claimSingle(int activity, int id) throws Exception {
        var type = NATIVE.findMessageTypeByName("ANDNEKAJCPN");
        var request = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(6), activity)
                .setField(type.findFieldByNumber(8), id).build();
        router.handle(session, 755, new byte[0], request.toByteArray());
        var reply = packet(6879, "MJDGODEHGDB");
        assertEquals(activity, field(reply, 12)); assertEquals(id, field(reply, 6));
        return reply;
    }
    private void storedScore(int level, int score) {
        var record = new PlayerActivityData.FairyTalesHatRecord(); record.setScore(score);
        var records = new HashMap<>(data.getFairyTalesHatRecords(SCHEDULE)); records.put(level, record);
        data.setFairyTalesScheduleId(SCHEDULE); data.setFairyTalesHatRecords(records);
    }
    private void query() { player.activities.getInfoProtoByActivityId(ACTIVITY); }
    private Set<Integer> ready() {
        var result = new HashSet<Integer>(); data.getWatcherInfoMap().forEach((id, w) -> { if (w.isFinished()) result.add(id); });
        return result;
    }

    private void play(int level, int score, boolean cancel) throws Exception {
        var type = NATIVE.findMessageTypeByName("DEAGCPLMEPH");
        var start = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(11), ACTIVITY)
                .setField(type.findFieldByNumber(14), level).setField(type.findFieldByNumber(4),
                        type.findFieldByNumber(4).getEnumType().findValueByNumber(8)).build();
        router.handle(session, 3703, new byte[0], start.toByteArray());
        assertEquals(0, field(packet(596, "AHNPEOAFCIK"), 7));
        var statsType = NATIVE.findMessageTypeByName("BLABKEKPNGN");
        var stats = DynamicMessage.newBuilder(statsType).setField(statsType.findFieldByNumber(12), score).build();
        type = NATIVE.findMessageTypeByName("OKOCHBOGLKB");
        var end = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(5), ACTIVITY)
                .setField(type.findFieldByNumber(9), level).setField(type.findFieldByNumber(4), cancel)
                .setField(type.findFieldByNumber(6), type.findFieldByNumber(6).getEnumType().findValueByNumber(8))
                .setField(type.findFieldByNumber(1864), stats).build();
        router.handle(session, 552, new byte[0], end.toByteArray());
        assertEquals(0, field(packet(5984, "OMHKIJGOPFI"), 11));
    }

    @ParameterizedTest @ValueSource(ints = {12032201, 12032202, 12032203, 12032204, 12032205, 12032206, 12032207, 12032208, 12032209})
    void everyObjectiveUsesItsRealScoreThreshold(int id) throws Exception {
        var params = GameData.getActivityWatcherDataMap().get(id).getTriggerConfig().getParamList();
        int level = Integer.parseInt(params.get(0)), threshold = Integer.parseInt(params.get(1));
        for (int delta : new int[]{-1, 0, 1}) {
            data = freshData(); player.activities.getPlayerActivityDataMap().put(ACTIVITY, data);
            storedScore(level, threshold + delta); query();
            assertEquals(delta >= 0, data.getWatcherInfoMap().get(id).isFinished());
            for (var entry : data.getWatcherInfoMap().entrySet()) {
                int otherLevel = Integer.parseInt(entry.getValue().getMetadata().getTriggerConfig().getParamList().get(0));
                if (level != otherLevel) assertFalse(entry.getValue().isFinished());
            }
        }
    }
    @Test void v36ScoresBecomeClaimableAfterBsonReloadWithoutReplaying() throws Exception {
        storedScore(1, 1500); storedScore(2, 2500); storedScore(3, 3200);
        var legacy = mapper.toDocument(data); legacy.remove("fairyTalesRewardScheduleId"); legacy.remove("fairyTalesCoins");
        data = mapper.fromDocument(PlayerActivityData.class, legacy); data.setPlayer(player);
        player.activities.getPlayerActivityDataMap().put(ACTIVITY, data); query();
        assertEquals(Set.of(12032201, 12032202, 12032204, 12032205, 12032206, 12032207, 12032208), ready());
        flushWrites(); assertFalse(activityWrites.isEmpty());
        var restored = mapper.fromDocument(PlayerActivityData.class, activityWrites.get(activityWrites.size() - 1));
        assertTrue(restored.getWatcherInfoMap().get(12032208).isFinished());
        assertFalse(restored.getWatcherInfoMap().get(12032209).isFinished());
        claim(ACTIVITY, 12032201); assertEquals(0, field(claimReply(), 4));
    }
    @Test void oneRewardGrantsConfiguredInventoryAndActivityCurrency() throws Exception {
        storedScore(1, 500); claim(ACTIVITY, 12032201);
        var reply = claimReply(); assertEquals(0, field(reply, 4)); assertEquals(ACTIVITY, field(reply, 9));
        assertEquals(List.of(12032201), field(reply, 8));
        assertEquals(30, player.getPrimogems()); assertEquals(20000, player.getMora());
        assertEquals(3, player.getInventory().getItemCountById(104339));
        assertEquals(Map.of(176, 25), data.getFairyTalesCoins(SCHEDULE));
        assertEquals(30, player.savedPrimogems); assertEquals(20000, player.savedMora);
        var coin = packet(2107, "IDKGJLBDMNO"); assertEquals(ACTIVITY, field(coin, 8));
        assertEquals(SCHEDULE, field(coin, 6));
        assertTrue(data.getWatcherInfoMap().get(12032201).isTakenReward());
        flushWrites(); assertFalse(itemWrites.isEmpty());
    }
    @Test void allNineRewardsGrantExactlyTheConfiguredTotals() throws Exception {
        storedScore(1, 2000); storedScore(2, 2400); storedScore(3, 4000);
        claim(ACTIVITY, 12032201, 12032202, 12032203, 12032204, 12032205, 12032206, 12032207, 12032208, 12032209);
        assertEquals(0, field(claimReply(), 4)); assertEquals(9, ((List<?>) field(claimReply(), 8)).size());
        assertEquals(90, player.getPrimogems()); assertEquals(180000, player.getMora());
        assertEquals(135, data.getFairyTalesCoins(SCHEDULE).get(176));
        assertEquals(9, player.getInventory().getItemCountById(104003));
        assertEquals(9, player.getInventory().getItemCountById(105002));
        for (int book : new int[]{104339, 104342, 104345}) assertEquals(3, player.getInventory().getItemCountById(book));
        assertTrue(data.getWatcherInfoMap().values().stream().allMatch(PlayerActivityData.WatcherInfo::isTakenReward));
    }
    @Test void repeatedAndDuplicateIdsCannotGrantTwice() throws Exception {
        storedScore(1, 500); claim(ACTIVITY, 12032201, 12032201);
        assertEquals(0, field(claimReply(), 4)); assertEquals(List.of(12032201), field(claimReply(), 8));
        claim(ACTIVITY, 12032201); assertEquals(866, field(claimReply(), 4));
        assertEquals(30, player.getPrimogems()); assertEquals(25, data.getFairyTalesCoins(SCHEDULE).get(176));
    }
    @Test void insufficientScoreAndMixedInvalidBatchesGrantNothing() throws Exception {
        storedScore(1, 500); claim(ACTIVITY, 12032201, 12032202);
        assertEquals(867, field(claimReply(), 4)); assertEquals(0, player.getPrimogems());
        assertFalse(data.getWatcherInfoMap().get(12032201).isTakenReward());
        claim(ACTIVITY, 12032201, 123456); assertNotEquals(0, field(claimReply(), 4));
        assertEquals(0, player.getMora()); assertTrue(data.getFairyTalesCoins(SCHEDULE).isEmpty());
    }
    @Test void migrationPreservesPreviouslyClaimedFlagsAndOtherObjectives() throws Exception {
        storedScore(1, 2500); data.getWatcherInfoMap().get(12032201).setTakenReward(true);
        var other = PlayerActivityData.WatcherInfo.of().watcherId(999).totalProgress(5).curProgress(2).isTakenReward(false).build();
        data.getWatcherInfoMap().put(999, other); query();
        assertTrue(data.getWatcherInfoMap().get(12032201).isTakenReward());
        assertEquals(2, other.getCurProgress()); assertFalse(other.isTakenReward());
    }
    @Test void claimedStateAndCoinsSurviveReloadAndRemainUnclaimable() throws Exception {
        storedScore(3, 4000); claim(ACTIVITY, 12032207, 12032208, 12032209); flushWrites();
        data = mapper.fromDocument(PlayerActivityData.class, activityWrites.get(activityWrites.size() - 1));
        data.setPlayer(player); player.activities.getPlayerActivityDataMap().put(ACTIVITY, data);
        assertEquals(Map.of(176, 45), data.getFairyTalesCoins(SCHEDULE));
        claim(ACTIVITY, 12032207); assertEquals(866, field(claimReply(), 4));
        assertEquals(30, player.getPrimogems()); assertEquals(60000, player.getMora());
    }
    @Test void nextScheduleDoesNotInheritThePreviousScoreOrClaimedFlags() throws Exception {
        storedScore(1, 2000); claim(ACTIVITY, 12032201); config.setScheduleId(SCHEDULE + 1); query();
        assertTrue(ready().isEmpty()); assertFalse(data.getWatcherInfoMap().get(12032201).isTakenReward());
        assertTrue(data.getFairyTalesCoins(SCHEDULE + 1).isEmpty());
        claim(ACTIVITY, 12032201); assertEquals(867, field(claimReply(), 4));
        assertEquals(30, player.getPrimogems());
    }
    @Test void missingRewardResourcesDoNotConsumeAClaim() throws Exception {
        storedScore(1, 500); var reward = GameData.getRewardDataMap().remove(3103301);
        try { claim(ACTIVITY, 12032201); assertEquals(1, field(claimReply(), 4)); }
        finally { GameData.getRewardDataMap().put(3103301, reward); }
        assertFalse(data.getWatcherInfoMap().get(12032201).isTakenReward()); assertEquals(0, player.getMora());
    }
    @Test void fullInventoryDoesNotConsumeTheClaimOrGrantPartialCurrency() throws Exception {
        player.getInventory().createInventoryTab(ItemType.ITEM_MATERIAL, new MaterialInventoryTab(0));
        storedScore(1, 500); claim(ACTIVITY, 12032201); assertEquals(617, field(claimReply(), 4));
        assertEquals(0, player.getPrimogems()); assertTrue(data.getFairyTalesCoins(SCHEDULE).isEmpty());
        assertFalse(data.getWatcherInfoMap().get(12032201).isTakenReward());
    }
    @Test void unknownClosedAndEmptyRequestsReceiveErrors() throws Exception {
        claim(9999, 12032201); assertNotEquals(0, field(claimReply(), 4));
        claim(ACTIVITY); assertNotEquals(0, field(claimReply(), 4));
        config.setEndTime(new Date(1)); claim(ACTIVITY, 12032201); assertNotEquals(0, field(claimReply(), 4));
        assertEquals(0, player.getPrimogems());
    }
    @Test void nativeActivityQueryCarriesRewardProgressAndClaimedState() throws Exception {
        storedScore(2, 1800); claim(ACTIVITY, 12032204);
        var info = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("PPEILGPDKBG"),
                Protocol48.outbound("ActivityInfo", player.activities.getInfoProtoByActivityId(ACTIVITY).toByteArray()));
        var watchers = (List<?>) field(info, 9);
        var first = (Message) watchers.stream().filter(x -> field((Message) x, 4).equals(12032204)).findFirst().orElseThrow();
        var third = (Message) watchers.stream().filter(x -> field((Message) x, 4).equals(12032206)).findFirst().orElseThrow();
        assertEquals(1, field(first, 15)); assertEquals(true, field(first, 11));
        assertEquals(0, field(third, 15)); assertEquals(false, field(third, 11));
    }
    @Test void finishingANewRoundImmediatelyUnlocksItsEarnedRewards() throws Exception {
        play(2, 1800, false); assertEquals(Set.of(12032204, 12032205), ready());
        claim(ACTIVITY, 12032204, 12032205); assertEquals(0, field(claimReply(), 4));
        assertEquals(40000, player.getMora()); assertEquals(40, data.getFairyTalesCoins(SCHEDULE).get(176));
    }
    @Test void cancellingAHighScoringRoundDoesNotUnlockRewards() throws Exception {
        play(3, 5000, true); assertTrue(ready().isEmpty());
        claim(ACTIVITY, 12032207); assertEquals(867, field(claimReply(), 4));
        assertTrue(data.getFairyTalesHatRecords(SCHEDULE).isEmpty()); assertEquals(0, player.getPrimogems());
    }
    @Test void concurrentClaimsGrantTheRewardOnlyOnce() throws Exception {
        storedScore(1, 500); query();
        var executor = Executors.newFixedThreadPool(2);
        try {
            var results = executor.invokeAll(List.of(
                    () -> ActivityWatcherRewards.claim(player, ACTIVITY, List.of(12032201)).retcode().getNumber(),
                    () -> ActivityWatcherRewards.claim(player, ACTIVITY, List.of(12032201)).retcode().getNumber()));
            var codes = new HashSet<Integer>();
            for (var result : results) codes.add((Integer) result.get());
            assertEquals(Set.of(0, 866), codes);
        } finally { executor.shutdownNow(); }
        assertEquals(30, player.getPrimogems()); assertEquals(25, data.getFairyTalesCoins(SCHEDULE).get(176));
    }
    @Test void individualButtonsGrantAllNineRewardsAndReplyWithNativeIds() throws Exception {
        storedScore(1, 2000); storedScore(2, 2400); storedScore(3, 4000);
        for (int id = 12032201; id <= 12032209; id++) {
            assertEquals(0, field(claimSingle(ACTIVITY, id), 14));
            assertTrue(data.getWatcherInfoMap().get(id).isTakenReward());
        }
        assertEquals(90, player.getPrimogems()); assertEquals(180000, player.getMora());
        assertEquals(Map.of(176, 135), data.getFairyTalesCoins(SCHEDULE));
        assertEquals(9, player.getInventory().getItemCountById(104003));
        assertEquals(9, player.getInventory().getItemCountById(105002));
        for (int book : new int[]{104339, 104342, 104345}) assertEquals(3, player.getInventory().getItemCountById(book));
        flushWrites(); assertFalse(activityWrites.isEmpty()); assertFalse(itemWrites.isEmpty());
    }
    @Test void singleAndBatchClaimsShareDuplicateProtectionAfterReload() throws Exception {
        storedScore(1, 1000); assertEquals(0, field(claimSingle(ACTIVITY, 12032201), 14));
        claim(ACTIVITY, 12032201); assertEquals(866, field(claimReply(), 4));
        claim(ACTIVITY, 12032202); assertEquals(0, field(claimReply(), 4));
        flushWrites();
        data = mapper.fromDocument(PlayerActivityData.class, activityWrites.get(activityWrites.size() - 1));
        data.setPlayer(player); player.activities.getPlayerActivityDataMap().put(ACTIVITY, data);
        assertEquals(866, field(claimSingle(ACTIVITY, 12032201), 14));
        assertEquals(866, field(claimSingle(ACTIVITY, 12032202), 14));
        assertEquals(30, player.getPrimogems()); assertEquals(40000, player.getMora());
        assertEquals(Map.of(176, 40), data.getFairyTalesCoins(SCHEDULE));
    }
    @Test void singleClaimReportsUnmetScoreUnknownWatcherAndActivity() throws Exception {
        storedScore(1, 999);
        assertEquals(867, field(claimSingle(ACTIVITY, 12032202), 14));
        assertNotEquals(0, field(claimSingle(ACTIVITY, 123456), 14));
        assertNotEquals(0, field(claimSingle(9999, 12032201), 14));
        assertEquals(0, player.getPrimogems()); assertEquals(0, player.getMora());
        assertTrue(data.getFairyTalesCoins(SCHEDULE).isEmpty());
        assertFalse(data.getWatcherInfoMap().get(12032201).isTakenReward());
    }
    @Test void singleClaimDoesNotConsumeTheRewardWhenInventoryIsFull() throws Exception {
        storedScore(1, 500);
        player.getInventory().createInventoryTab(ItemType.ITEM_MATERIAL, new MaterialInventoryTab(0));
        assertEquals(617, field(claimSingle(ACTIVITY, 12032201), 14));
        assertFalse(data.getWatcherInfoMap().get(12032201).isTakenReward());
        assertEquals(0, player.getPrimogems()); assertTrue(data.getFairyTalesCoins(SCHEDULE).isEmpty());
    }
}
