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
class BirdBallScoreRewardsProtocolTest {
    private static final int ACTIVITY = 5200, SCHEDULE = 5200001;
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static MongoClient client;
    private static Mapper mapper;
    private static Map<Integer, ActivityWatcherData> oldWatchers;
    private static Map<Integer, RewardData> oldRewards;
    private static Map<Integer, ItemData> oldItems;
    static {
        try (var input = BirdBallScoreRewardsProtocolTest.class.getResourceAsStream("/protocol48/widgets-score-photo-4.8.pb")) {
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
        var itemIds = new HashSet<Integer>();
        for (var row : rows("RewardExcelConfigData")) {
            int id = row.getAsJsonObject().get("rewardId").getAsInt();
            if (id < 3110001 || id > 3110015) continue;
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
        mapper = Morphia.createDatastore(client, "bird_score_reward_protocol_test",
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
        config = new ActivityConfigItem(); config.setActivityId(ACTIVITY); config.setActivityType(4801);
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
        router.registerPacketHandler(HandlerActivityTakeScoreRewardReq.class);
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
    private Message claim(int activity, int id) throws Exception {
        var type = NATIVE.findMessageTypeByName("MJNDJEKKKKA");
        var request = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(4), activity)
                .setField(type.findFieldByNumber(7), id).build();
        router.handle(session, 22874, new byte[0], request.toByteArray());
        var reply = packet(1313, "KNPILADKAKL");
        assertEquals(activity, field(reply,9)); assertEquals(id,field(reply,14));
        return reply;
    }
    private void earn(int... levels) {
        var goals = new HashSet<Integer>();
        for (int level : levels) emu.grasscutter.net.proto48.BirdBallDetails48.goals(level)
                .forEach(goal -> goals.add(goal.id()));
        data.setBirdBallScheduleId(SCHEDULE); data.setBirdBallGoalIds(goals);
    }
    private void fullScore() { earn(1,2,3,4,5,6,7,8); }
    @ParameterizedTest @ValueSource(ints={5200001,5200002,5200003,5200004,5200005,5200006,5200007,5200008,
            5200009,5200010,5200011,5200012,5200013,5200014,5200015})
    void everyNativeRewardButtonGrantsItsRealItemsExactlyOnce(int id) throws Exception {
        fullScore(); assertEquals(2000,emu.grasscutter.net.proto48.BirdBallDetails48.totalScore(data.getBirdBallGoalIds(SCHEDULE)));
        assertEquals(0,field(claim(ACTIVITY,id),10));
        var definition=GameData.getRewardDataMap().get(3110001+id-5200001);
        for (var item:definition.getRewardItemList()) {
            // The shared inventory does not store virtual test duty points (165) in a bag.
            if (item.getItemId()==165) continue;
            int count=item.getItemId()==201 ? player.getPrimogems() : item.getItemId()==202 ? player.getMora()
                    : player.getInventory().getItemCountById(item.getItemId());
            assertEquals(item.getCount(),count,"item "+item.getItemId());
        }
        assertEquals(866,field(claim(ACTIVITY,id),10));
        assertEquals(Set.of(id),data.getBirdBallClaimedRewards(SCHEDULE));
    }
    @Test void rawRoundScoreDoesNotPretendThatExhibitionCoinObjectivesWereCompleted() throws Exception {
        data.setBirdBallScheduleId(SCHEDULE); data.setBirdBallScores(Map.of(1,999999));
        assertEquals(867,field(claim(ACTIVITY,5200001),10)); assertEquals(0,player.getPrimogems());
    }
    @Test void thresholdsUseUniqueGoalsAndCannotBeInflatedByReplayingTheSameLevel() throws Exception {
        earn(1); assertEquals(0,field(claim(ACTIVITY,5200001),10));
        assertEquals(0,field(claim(ACTIVITY,5200002),10));
        assertEquals(867,field(claim(ACTIVITY,5200003),10));
        earn(1); assertEquals(250,emu.grasscutter.net.proto48.BirdBallDetails48.totalScore(data.getBirdBallGoalIds(SCHEDULE)));
        assertEquals(867,field(claim(ACTIVITY,5200003),10));
    }
    @Test void nativeActivityCarriesEarnedCoinsClaimedRewardsAndFourRuleTabs() throws Exception {
        earn(1); claim(ACTIVITY,5200001);
        var info=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("PPEILGPDKBG"),
                Protocol48.outbound("ActivityInfo",player.activities.getInfoProtoByActivityId(ACTIVITY).toByteArray()));
        assertEquals(250,field(info,2042)); assertEquals(-1,field(info,138));
        assertEquals(List.of(5200001),field(info,1093));
        var tips=(List<?>)field(info,774);assertEquals(4,tips.size());
        var ids=new HashSet<Integer>();for(var item:tips) ids.add((Integer)field((Message)item,9));
        assertEquals(Set.of(5200001,5200002,5200003,5200004),ids);
    }
    @Test void claimSurvivesBsonRestoreAndNeverGrantsAgainAfterRelogin() throws Exception {
        earn(1); claim(ACTIVITY,5200001); flushWrites();
        data=mapper.fromDocument(PlayerActivityData.class,activityWrites.get(activityWrites.size()-1));
        data.setPlayer(player);player.activities.getPlayerActivityDataMap().put(ACTIVITY,data);
        assertEquals(866,field(claim(ACTIVITY,5200001),10));assertEquals(40,player.getPrimogems());
        assertEquals(250,emu.grasscutter.net.proto48.BirdBallDetails48.totalScore(data.getBirdBallGoalIds(SCHEDULE)));
    }
    @Test void insufficientInventorySpaceDoesNotSpendTheReward() throws Exception {
        fullScore();var tab=player.getInventory().getInventoryTab(ItemType.ITEM_MATERIAL);
        var member=tab.getClass().getDeclaredField("maxCapacity");member.setAccessible(true);member.set(tab,0);
        assertEquals(617,field(claim(ACTIVITY,5200001),10));
        assertTrue(data.getBirdBallClaimedRewards(SCHEDULE).isEmpty());assertEquals(0,player.getPrimogems());
    }
    @Test void unknownInactiveAndWrongScheduleRequestsReceiveErrors() throws Exception {
        fullScore();assertNotEquals(0,field(claim(9999,5200001),10));
        assertNotEquals(0,field(claim(ACTIVITY,5200999),10));
        config.setScheduleId(SCHEDULE+1);assertEquals(867,field(claim(ACTIVITY,5200001),10));
        config.setScheduleId(SCHEDULE);config.setEndTime(new Date(1));
        assertNotEquals(0,field(claim(ACTIVITY,5200001),10));assertEquals(0,player.getPrimogems());
    }
    @Test void concurrentClaimsCannotDuplicateRewards() throws Exception {
        fullScore();var executor=Executors.newFixedThreadPool(2);
        try {var results=executor.invokeAll(List.of(
            () -> BirdBallScoreRewards48.claim(player,ACTIVITY,List.of(5200001)).retcode().getNumber(),
            () -> BirdBallScoreRewards48.claim(player,ACTIVITY,List.of(5200001)).retcode().getNumber()));
            var codes=new HashSet<Integer>();for(var result:results)codes.add((Integer)result.get());
            assertEquals(Set.of(0,866),codes);
        } finally {executor.shutdownNow();}
        assertEquals(40,player.getPrimogems());
    }
}
