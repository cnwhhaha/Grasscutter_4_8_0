package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;

import com.google.protobuf.*;
import dev.morphia.Datastore;
import emu.grasscutter.database.DatabaseManager;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.friends.FriendsList;
import emu.grasscutter.game.inventory.Inventory;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.proto48.FairyTalesNavigation48;
import emu.grasscutter.net.proto48.ActivityDetails48;
import emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;

class FairyTalesToyProtocolTest {
    static final String SCHEMA = "fairy-tales-toy-4.8.pb";
    static final int SCHEDULE = 2032001;
    public static class TestPlayer extends Player {
        TestActivities activities; List<BasePacket> packets; FriendsList friends; Inventory inventory;
        @Override public ActivityManager getActivityManager() { return activities; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public FriendsList getFriendsList() { return friends; }
        @Override public Inventory getInventory() { return inventory; }
    }
    public static class TestInventory extends Inventory {
        Map<Integer,GameItem> items;
        TestInventory() { super(null); }
        @Override public GameItem getItemById(int id) { return items.get(id); }
    }
    public static class TestActivities extends ActivityManager {
        Map<Integer,PlayerActivityData> values; boolean available; int day;
        TestActivities() { super(null); }
        @Override public Map<Integer,PlayerActivityData> getPlayerActivityDataMap() { return values; }
        @Override public boolean isActivityActive(int id) { return available && id == 2032; }
        @Override public boolean isActivityOpen(int id) { return available && id == 2032; }
        @Override public int getOpenDay(int id) { return day; }
        @Override public ActivityInfo getInfoProtoByActivityId(int id) {
            if (id != 2032 || !available) return null;
            var info=ActivityInfo.newBuilder().setActivityId(2032).setActivityType(4802).setScheduleId(SCHEDULE)
                    .setBeginTime(1546272000).setFirstDayStartTime(1546272000).setEndTime(2000000000);
            ActivityDetails48.attachToyWishes(info,values.get(2032),SCHEDULE);
            return info.build();
        }
    }
    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }
    TestPlayer player; TestSession session; PlayerActivityData data; GameServerPacketHandler router;
    Map<Integer,ActivityConfigItem> oldSchedules; Datastore oldDatastore; BlockingQueue<Object> saves;
    @BeforeEach void setup() throws Exception {
        var schedules = ActivityManager.getScheduleActivityConfigMap();
        oldSchedules = new HashMap<>(schedules); schedules.clear();
        var config = new ActivityConfigItem(); config.setActivityId(2032); config.setScheduleId(SCHEDULE);
        schedules.put(SCHEDULE, config);
        player = allocate(TestPlayer.class); player.setUid(3333); player.packets = new ArrayList<>();
        player.friends = new FriendsList(player);
        player.activities = allocate(TestActivities.class); player.activities.available = true;
        player.activities.day = 4;
        data = PlayerActivityData.of().activityId(2032).uid(3333).watcherInfoMap(new HashMap<>()).build();
        player.activities.values = new HashMap<>(Map.of(2032,data));
        session = allocate(TestSession.class); session.player = player;
        router = allocate(GameServerPacketHandler.class);
        set(router,GameServerPacketHandler.class,"handlers",new Int2ObjectOpenHashMap<PacketHandler>());
        for (var type : List.of(HandlerFairyTalesGetGiftStockReq.class,HandlerFairyTalesSetWishListReq.class,
                HandlerFairyTalesGetFriendWishListReq.class,HandlerFairyTalesGetRecvGiftListReq.class)) router.registerPacketHandler(type);
        saves = new LinkedBlockingQueue<>(); oldDatastore = DatabaseManager.getGameDatastore();
        set(null,DatabaseManager.class,"gameDatastore",Proxy.newProxyInstance(Datastore.class.getClassLoader(),
                new Class<?>[]{Datastore.class},(proxy,method,args) -> {
                    if (method.getName().equals("save")) { saves.add(args[0]); return args[0]; }
                    throw new UnsupportedOperationException(method.getName());
                }));
    }
    @AfterEach void restore() throws Exception {
        set(null,DatabaseManager.class,"gameDatastore",oldDatastore);
        var schedules=ActivityManager.getScheduleActivityConfigMap(); schedules.clear(); schedules.putAll(oldSchedules);
    }
    Message route(int cmd,Message request,int response,String raw) throws Exception {
        player.packets.clear(); router.handle(session,cmd,new byte[0],request.toByteArray());
        var packet=player.packets.stream().filter(p -> p.getOpcode()==response).findFirst().orElseThrow();
        var wire=Protocol48.outbound(packet); assertNotNull(wire);
        var parsed=parse(SCHEMA,raw,wire.getData()); assertTrue(parsed.getUnknownFields().asMap().isEmpty());
        return parsed;
    }
    Message giftStock(int schedule) throws Exception {
        return route(4853,message(SCHEMA,"PFFCOIOJJDO",8,schedule).build(),22892,"JPEKOLCIEKB");
    }
    Message setWishes(int schedule,int... ids) throws Exception {
        var request=message(SCHEMA,"JGNEFJDPHHD",1,schedule);
        var map=request.getDescriptorForType().findFieldByNumber(5);
        for(int id:ids) {
            var entry=DynamicMessage.newBuilder(map.getMessageType());
            entry.setField(map.getMessageType().findFieldByNumber(1),id);
            entry.setField(map.getMessageType().findFieldByNumber(2),1);
            request.addRepeatedField(map,entry.build());
        }
        return route(7900,request.build(),24981,"NLBKFDHNNHG");
    }
    Message nativeActivity() throws Exception {
        var nativeBytes=Protocol48.outbound("ActivityInfo",player.activities.getInfoProtoByActivityId(2032).toByteArray());
        return parse(SCHEMA,"PPEILGPDKBG",nativeBytes);
    }
    @Test void giftStockReplyDoesNotInventOwnedToys() throws Exception {
        var reply=giftStock(SCHEDULE); assertEquals(0,field(reply,4)); assertEquals(SCHEDULE,field(reply,13));
        assertTrue(((List<?>)field(reply,11)).isEmpty());
    }
    @Test void giftStockUsesOwnedCountsWithoutChangingTheWishlist() throws Exception {
        var inventory=allocate(TestInventory.class); inventory.items=new HashMap<>(); player.inventory=inventory;
        var item=new GameItem(); item.setItemId(374740); item.setCount(3); inventory.items.put(374740,item);
        setWishes(SCHEDULE,374778); assertNotNull(saves.poll(5,TimeUnit.SECONDS));
        var entries=(List<?>)field(giftStock(SCHEDULE),11); assertEquals(1,entries.size());
        var entry=(Message)entries.get(0);assertEquals(374740,field(entry,1));assertEquals(3,field(entry,2));
        assertEquals(Map.of(374778,1),data.getFairyTalesToyWishes(SCHEDULE));
    }
    @Test void savesRealToyIdsAndReturnsThemOnTheNextOpen() throws Exception {
        var reply=setWishes(SCHEDULE,374740,374778); assertEquals(0,field(reply,5));
        assertEquals(SCHEDULE,field(reply,1)); assertSame(data,saves.poll(5,TimeUnit.SECONDS));
        assertEquals(Map.of(374740,1,374778,1),data.getFairyTalesToyWishes(SCHEDULE));
        assertEquals(2,((List<?>)field(nativeActivity(),123)).size());
        assertTrue(((List<?>)field(giftStock(SCHEDULE),11)).isEmpty());
    }
    @Test void clearingTheWishlistPersistsAnEmptySelection() throws Exception {
        setWishes(SCHEDULE,374740); assertNotNull(saves.poll(5,TimeUnit.SECONDS));
        setWishes(SCHEDULE); assertNotNull(saves.poll(5,TimeUnit.SECONDS));
        assertTrue(((List<?>)field(nativeActivity(),123)).isEmpty());
    }
    @Test void invalidToyAndExcessTypesDoNotOverwriteTheSavedSelection() throws Exception {
        setWishes(SCHEDULE,374740); assertNotNull(saves.poll(5,TimeUnit.SECONDS));
        assertNotEquals(0,field(setWishes(SCHEDULE,999999),5));
        assertNotEquals(0,field(setWishes(SCHEDULE,374740,374741,374742,374743,374744,374745),5));
        assertEquals(Map.of(374740,1),data.getFairyTalesToyWishes(SCHEDULE));
    }
    @Test void wrongScheduleAndClosedActivitiesReturnErrors() throws Exception {
        assertNotEquals(0,field(giftStock(SCHEDULE+1),4));
        assertNotEquals(0,field(setWishes(SCHEDULE+1,374740),5));
        player.activities.available=false;
        assertNotEquals(0,field(giftStock(SCHEDULE),4));
        assertNotEquals(0,field(setWishes(SCHEDULE,374740),5));
        assertTrue(data.getFairyTalesToyWishes(SCHEDULE).isEmpty());
    }
    @Test void reopeningUnderANewScheduleDoesNotReuseOldWishes() throws Exception {
        setWishes(SCHEDULE,374740); assertNotNull(saves.poll(5,TimeUnit.SECONDS));
        var config=new ActivityConfigItem(); config.setActivityId(2032); config.setScheduleId(SCHEDULE+1);
        ActivityManager.getScheduleActivityConfigMap().put(SCHEDULE+1,config);
        assertTrue(data.getFairyTalesToyWishes(SCHEDULE+1).isEmpty());
    }
    @Test void friendWishAndGiftTabsReceiveTheirNativeEmptyListResponses() throws Exception {
        var friends=route(24443,message(SCHEMA,"EAGEEJMIJCO",5,SCHEDULE).build(),9078,"FFPHMEOHJLF");
        assertEquals(0,field(friends,13)); assertTrue(((List<?>)field(friends,4)).isEmpty());
        var gifts=route(1973,message(SCHEMA,"BBMPLKBAKEE",14,SCHEDULE).build(),9196,"EBNJGGANJEE");
        assertEquals(0,field(gifts,15)); assertTrue(((List<?>)field(gifts,5)).isEmpty());
    }
    @Test void verifiedActivityPointIdsAreDistinctFromTheirIconTypes() {
        boolean old=emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled;
        try {
            emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled=false;
            assertEquals(Set.of(25,27),FairyTalesNavigation48.visibleClientPoints(player,100));
            assertTrue(FairyTalesNavigation48.visibleClientPoints(player,3).isEmpty());
            assertTrue(FairyTalesNavigation48.visibleClientPoints(player,10).isEmpty());
        } finally { emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled=old; }
    }
    @Test void verifiedActivityPointVisibilityRespectsDayStatusAndQuesting() {
        boolean old=emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled;
        try {
            emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled=false;
            player.activities.day=3; assertTrue(FairyTalesNavigation48.visibleClientPoints(player,100).isEmpty());
            player.activities.day=4; player.activities.available=false;
            assertTrue(FairyTalesNavigation48.visibleClientPoints(player,100).isEmpty());
            player.activities.available=true; emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled=true;
            assertTrue(FairyTalesNavigation48.visibleClientPoints(player,100).isEmpty());
        } finally { emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled=old; }
    }
    @Test void toyAreaListAllowsTheClientToInitializeTheRequirementsDialog() throws Exception {
        boolean old=emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled;
        try {
            emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled=false;
            var detail=(Message)field(nativeActivity(),1128);
            var toy=(Message)field(detail,9);
            var areas=(List<?>)field(toy,14); assertEquals(3,areas.size());
            for(int i=0;i<3;i++) {
                var area=(Message)areas.get(i);assertEquals(i+1,field(area,2));assertEquals(true,field(area,13));
                assertTrue(((List<?>)field(area,5)).isEmpty());
            }
            assertTrue(((List<?>)field(toy,8)).isEmpty());
        } finally { emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled=old; }
    }
}
