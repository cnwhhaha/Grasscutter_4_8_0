package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.activity.*;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.data.server.ActivityCondGroup;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.server.game.GameServerPacketHandler;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.HandlerGetActivityInfoReq;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import sun.misc.Unsafe;

class PhotographUnlockProtocolTest {
    private static final Gson JSON=new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Descriptors.FileDescriptor NAVIGATION;
    static {
        try(var input=PhotographUnlockProtocolTest.class.getResourceAsStream("/protocol48/widgets-score-photo-4.8.pb")) {
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            try (var navigation = PhotographUnlockProtocolTest.class.getResourceAsStream("/protocol48/photo-navigation-v55-4.8.pb")) {
                NAVIGATION = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(navigation),
                        new Descriptors.FileDescriptor[0]);
            }
            var field=Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);MEMORY=(Unsafe)field.get(null);
        } catch(Exception exception){throw new ExceptionInInitializerError(exception);}
    }
    public static class TestHandler extends DefaultActivityHandler {
        @Override protected void triggerCondEvents(Player player) {}
    }
    public static class TestPlayer extends Player {
        QuestManager quests;
        ActivityManager activities;
        List<BasePacket> packets;
        @Override public QuestManager getQuestManager(){return quests;}
        @Override public ActivityManager getActivityManager(){return activities;}
        @Override public void sendPacket(BasePacket packet){packets.add(packet);}
    }
    public static class TestSession extends GameSession {
        TestPlayer owner;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return owner; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { owner.sendPacket(packet); }
    }
    private TestPlayer player;
    private PlayerActivityData data;
    private ActivityConfigItem config;
    private Map<Integer,ActivityConfigItem> configs,oldConfigs;
    private Map<Integer,ActivityCondGroup> oldGroups;
    private Map<Integer,ActivityCondExcelConfigData> oldConditions;
    private Map<Integer,ActivityData> oldActivities;
    private Map<Integer,QuestData> oldQuests;
    private BasicActivityConditionExecutor conditions;

    private static void set(Object target,Class<?> owner,String name,Object value)throws Exception{
        var field=owner.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    @SuppressWarnings("unchecked")
    @BeforeEach void setup()throws Exception{
        assertNotNull(Grasscutter.getConfig());
        var field=ActivityManager.class.getDeclaredField("activityConfigItemMap");field.setAccessible(true);
        configs=(Map<Integer,ActivityConfigItem>)field.get(null);oldConfigs=new HashMap<>(configs);configs.clear();
        oldGroups=new HashMap<>(GameData.getActivityCondGroupMap());
        oldConditions=new HashMap<>(GameData.getActivityCondExcelConfigDataMap());
        oldActivities=new HashMap<>(GameData.getActivityDataMap());
        oldQuests=new HashMap<>(GameData.getQuestDataMap());
        try(var input=getClass().getResourceAsStream("/proto48/activity-cond-groups-v49.json")){
            for(var group:JSON.fromJson(new InputStreamReader(input,StandardCharsets.UTF_8),ActivityCondGroup[].class))
                GameData.getActivityCondGroupMap().put(group.getCondGroupId(),group);
        }
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/NewActivityCondExcelConfigData.json"))).getAsJsonArray()){
            int id=row.getAsJsonObject().get("condId").getAsInt();
            if(id<5201001||id>5201009)continue;
            var condition=JSON.fromJson(row,ActivityCondExcelConfigData.class);condition.onLoad();
            GameData.getActivityCondExcelConfigDataMap().put(id,condition);
        }
        var metadata=JSON.fromJson("{\"activityId\":5201,\"activityType\":\"NEW_ACTIVITY_PHOTO\",\"condGroupId\":[520101]}",ActivityData.class);
        GameData.getActivityDataMap().put(5201,metadata);
        config=new ActivityConfigItem();config.setActivityId(5201);config.setActivityType(2603);config.setScheduleId(5201001);
        config.setBeginTime(new Date(1546272000000L));config.setOpenTime(config.getBeginTime());
        config.setEndTime(new Date(4132483199000L));config.setCloseTime(config.getEndTime());config.setMeetCondList(List.of());
        var handler=new TestHandler();handler.setActivityConfigItem(config);handler.setActivityData(metadata);
        config.setActivityHandler(handler);configs.put(5201,config);
        player=(TestPlayer)MEMORY.allocateInstance(TestPlayer.class);player.packets=new ArrayList<>();
        player.quests=new QuestManager(player);
        data=PlayerActivityData.of().uid(3333).activityId(5201).player(player).watcherInfoMap(new HashMap<>()).build();
        var dataMap=new HashMap<Integer,PlayerActivityData>();dataMap.put(5201,data);
        conditions=new BasicActivityConditionExecutor(configs,GameData.getActivityCondExcelConfigDataMap(),
                PlayerActivityDataMappingBuilder.buildPlayerActivityDataByActivityCondId(dataMap),
                AllActivityConditionBuilder.buildActivityConditions());
        player.activities=(ActivityManager)MEMORY.allocateInstance(ActivityManager.class);
        set(player.activities,BasePlayerManager.class,"player",player);
        set(player.activities,ActivityManager.class,"playerActivityDataMap",dataMap);
        set(player.activities,ActivityManager.class,"conditionExecutor",conditions);
    }
    @AfterEach void restore(){
        configs.clear();configs.putAll(oldConfigs);
        GameData.getActivityCondGroupMap().clear();GameData.getActivityCondGroupMap().putAll(oldGroups);
        GameData.getActivityCondExcelConfigDataMap().clear();GameData.getActivityCondExcelConfigDataMap().putAll(oldConditions);
        GameData.getActivityDataMap().clear();GameData.getActivityDataMap().putAll(oldActivities);
        GameData.getQuestDataMap().clear();GameData.getQuestDataMap().putAll(oldQuests);
    }
    private void finished(int id)throws Exception{
        var quest=(GameQuest)MEMORY.allocateInstance(GameQuest.class);quest.setState(QuestState.QUEST_STATE_FINISHED);
        int mainId=id/100;
        GameData.getQuestDataMap().put(id,JSON.fromJson("{\"subId\":"+id+",\"mainId\":"+mainId+"}",QuestData.class));
        var main=new GameMainQuest();set(main,GameMainQuest.class,"childQuests",Map.of(id,quest));
        player.quests.getMainQuests().put(mainId,main);
    }
    private static Object field(Message message,int tag){return message.getField(message.getDescriptorForType().findFieldByNumber(tag));}
    private Message info()throws Exception{
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("PPEILGPDKBG"),
                Protocol48.outbound("ActivityInfo",player.activities.getInfoProtoByActivityId(5201).toByteArray()));
    }
    private void query(int activityId) throws Exception {
        var session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.owner = player;
        var router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerGetActivityInfoReq.class);
        var request = DynamicMessage.newBuilder(NAVIGATION.findMessageTypeByName("CAKPJOLBPPN"));
        request.addRepeatedField(request.getDescriptorForType().findFieldByNumber(14), activityId);
        router.handle(session, 23697, new byte[0], request.build().toByteArray());
    }
    private List<?> bundles() throws Exception {
        var packet = player.packets.stream().filter(p -> p.getClass().getSimpleName().equals("PacketGroupLinkAllNotify"))
                .reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(23384, wire.getOpcode());
        var message = DynamicMessage.parseFrom(NAVIGATION.findMessageTypeByName("JDBGCCHNKFN"), wire.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return (List<?>) field(message, 9);
    }
    @Test void missingPrerequisitesRemainLockedAndAreNotMarkedCompleted()throws Exception{
        assertFalse(conditions.meetsCondition(5201001));assertFalse(conditions.meetsCondition(5201008));
        info();assertTrue(player.quests.getMainQuests().isEmpty());
    }
    @Test void theEventQuestIsRequiredAfterItsStoryPrerequisite()throws Exception{
        finished(39604);assertTrue(conditions.meetsCondition(5201008));assertFalse(conditions.meetsCondition(5201001));
        finished(7451401);for(int id=5201001;id<=5201009;id++)assertTrue(conditions.meetsCondition(id));
    }
    @Test void completedPrerequisitesUnlockAllFourteenNativePhotoPositions()throws Exception{
        finished(39604);finished(7451401);var info=info();
        assertTrue(((List<?>)field(info,14)).containsAll(List.of(5201001,5201007,5201008)));
        var detail=(Message)field(info,760);var rows=(List<?>)field(detail,10);assertEquals(14,rows.size());
        for(int i=0;i<14;i++){
            var row=(Message)rows.get(i);assertEquals(29+i,field(row,7));assertEquals(true,field(row,12));
            assertTrue(row.getUnknownFields().asMap().isEmpty());
        }
    }
    @Test void unfinishedEventDoesNotPublishOpenPhotoPositions()throws Exception{
        finished(39604);var rows=(List<?>)field((Message)field(info(),760),10);
        assertEquals(14,rows.size());for(var row:rows)assertEquals(false,field((Message)row,12));
    }
    @Test void finishingThePrerequisiteRefreshesTheVisibleActivityImmediately()throws Exception{
        finished(39604);finished(7451401);player.activities.onQuestFinished(7451401);
        assertEquals(2,player.packets.size());assertEquals(14,bundles().size());
        var packet=Protocol48.outbound(player.packets.get(1));
        assertNotNull(packet);assertEquals(Protocol48.opcode("ActivityInfoNotify"),packet.getOpcode());
    }
    @Test void viewingTheEventPublishesAllFourteenMapSceneAssociationsBeforeTheDetails() throws Exception {
        finished(39604); finished(7451401);
        query(5201);
        assertEquals(List.of("PacketGroupLinkAllNotify", "PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
        var bundles = bundles();
        assertEquals(14, bundles.size());
        for (int i = 0; i < bundles.size(); i++) {
            var bundle = (Message) bundles.get(i);
            assertEquals(52010101 + (i / 2) * 100 + i % 2, field(bundle, 14));
            assertEquals(3, field(bundle, 13), "The native map button returns scene 0 when this bundle is absent");
            assertEquals(20, field(bundle, 3), "Use the original 4.8 bundle's hint radius");
            assertTrue(bundle.getUnknownFields().asMap().isEmpty());
        }
    }
    @Test void partialNavigationDoesNotInventWorktopCoordinates() throws Exception {
        finished(39604); finished(7451401);
        query(5201);
        for (var value : bundles()) {
            var bundle = (Message) value;
            assertFalse(bundle.hasField(bundle.getDescriptorForType().findFieldByNumber(10)));
        }
        var rows = (List<?>) field((Message) field(info(), 760), 10);
        for (var value : rows) {
            var row = (Message) value;
            assertFalse(row.hasField(row.getDescriptorForType().findFieldByNumber(11)));
        }
    }
    @Test void loginNavigationDoesNotRequireThePlayerManagerFieldToBeAssignedYet() throws Exception {
        finished(39604); finished(7451401);
        var manager = player.activities;
        player.activities = null;
        assertDoesNotThrow(() -> PhotographActivity48.sendNavigation(player, manager));
        assertEquals(14, bundles().size());
        player.activities = manager;
    }
    @Test void viewingTheEventDoesNotAdvertiseLockedLocations() throws Exception {
        finished(39604);
        query(5201);
        assertEquals(List.of("PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
        assertFalse(conditions.meetsCondition(5201001));
    }
    @Test void theFirstDayOnlyPublishesItsTwoConfiguredLocations() throws Exception {
        config.setBeginTime(new Date(System.currentTimeMillis() - 3600000L));
        config.setOpenTime(config.getBeginTime());
        finished(39604); finished(7451401);
        query(5201);
        assertEquals(List.of(52010101, 52010102), bundles().stream().map(b -> field((Message) b, 14)).toList());
    }
    @Test void closedEventsDoNotRepublishMapLocations() throws Exception {
        finished(39604); finished(7451401);
        config.setCloseTime(new Date(1));
        query(5201);
        assertEquals(1, player.packets.size());
        assertEquals("PacketGetActivityInfoRsp", player.packets.get(0).getClass().getSimpleName());
    }
    @Test void unrelatedActivityQueriesDoNotReplaceTheMapLocationCache() throws Exception {
        finished(39604); finished(7451401);
        query(5200);
        assertEquals(List.of("PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
    }
    @Test void anAccountWithoutActivityDataDoesNotReceiveLocationBundles() throws Exception {
        finished(39604); finished(7451401);
        player.activities.getPlayerActivityDataMap().remove(5201);
        query(5201);
        assertEquals(List.of("PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
    }
    @Test void refreshingTheEventDoesNotDuplicateLocationsOrCompleteItsChallenges() throws Exception {
        finished(39604); finished(7451401);
        query(5201); query(5201);
        assertEquals(4, player.packets.size());
        assertEquals(14, bundles().size());
        assertEquals(14, bundles().stream().map(b -> field((Message) b, 14)).distinct().count());
        assertTrue(data.getWatcherInfoMap().isEmpty());
    }
    @Test void unrelatedQuestsDoNotSpamActivityUpdates()throws Exception{
        player.activities.onQuestFinished(123456);assertTrue(player.packets.isEmpty());
    }
    @Test void expiredActivitiesDoNotRefreshOnQuestCompletion()throws Exception{
        config.setEndTime(new Date(1));player.activities.onQuestFinished(7451401);assertTrue(player.packets.isEmpty());
    }
    @Test void bothMissingGroupsArePackagedWithTheirCompleteConditionIds(){
        assertEquals(17,GameData.getActivityCondGroupMap().get(520001).getCondIds().size());
        assertEquals(9,GameData.getActivityCondGroupMap().get(520101).getCondIds().size());
    }
}
