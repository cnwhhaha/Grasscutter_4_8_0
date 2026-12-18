package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.data.excels.dungeon.DungeonData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.dungeons.DungeonSystem;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.quest.QuestManager;
import emu.grasscutter.game.quest.enums.QuestContent;
import emu.grasscutter.game.world.*;
import emu.grasscutter.game.world.data.TeleportProperties;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.*;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.SceneConfig;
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

/** Native entry requests, actual resource-derived dungeons, and real World scene transfer. */
class RechargeEntryProtocolTest {
    static final Gson JSON = new Gson();
    static final Unsafe MEMORY;
    static final Descriptors.FileDescriptor NATIVE;
    static Map<Integer,ScenePointEntry> originalPoints;
    static Map<Integer,SceneData> originalScenes;
    static Map<Integer,DungeonData> originalDungeons;
    static List<Integer> originalPointIds;
    static Map<Integer,List<Integer>> originalPerScene;
    boolean originalQuesting;
    TestPlayer player; TestSession session; TestWorld world; GameServerPacketHandler router;
    static {
        try(var in=RechargeEntryProtocolTest.class.getResourceAsStream("/protocol48/recharge-entry-4.8.pb")) {
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(in),new Descriptors.FileDescriptor[0]);
            var f=Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);MEMORY=(Unsafe)f.get(null);
        } catch(Exception e) { throw new ExceptionInInitializerError(e); }
    }
    public static class TestPlayer extends Player {
        final List<BasePacket> packets=new ArrayList<>();
        final TeamManager teams=new TeamManager(this);
        TestWorld world; TestActivities activities;
        @Override public World getWorld(){return world;}
        @Override public TeamManager getTeamManager(){return teams;}
        @Override public ActivityManager getActivityManager(){return activities;}
        @Override public void sendPacket(BasePacket packet){packets.add(packet);}
        @Override public void save(){fail("Entry tests must not write player records");}
    }
    public static class TestActivities extends ActivityManager {
        ActivityConfigItem config; boolean open;
        TestActivities(){super(null);}
        @Override public Collection<ActivityConfigItem> getActivityConfigs(){return List.of(config);}
        @Override public boolean isActivityOpen(int id){return open && id==5202;}
    }
    public static class TestWorld extends World {
        TestPlayer host; TestScene scene; boolean reject; int transfers;
        TestWorld(){super(null);}
        @Override public Player getHost(){return host;}
        @Override public Scene getSceneById(int id){return id==3?scene:null;}
        @Override public boolean transferPlayerToScene(Player player,TeleportProperties teleport){
            transfers++;return !reject && super.transferPlayerToScene(player,teleport);
        }
    }
    public static class TestScene extends Scene {
        SceneData data; SceneScriptManager scripts;
        TestScene(){super(null,null);}
        @Override public int getId(){return 3;}
        @Override public SceneData getSceneData(){return data;}
        @Override public SceneScriptManager getScriptManager(){return scripts;}
        @Override public void addPlayer(Player player){player.setSceneId(3);player.setScene(this);}
        @Override public void removePlayer(Player player){player.setScene(null);}
    }
    public static class TestScripts extends SceneScriptManager {
        TestScripts(){super(null);}
        @Override public SceneConfig getConfig(){return null;}
    }
    public static class TestSession extends GameSession {
        TestPlayer player;GameServer server;
        TestSession(){super(null);}
        @Override public Player getPlayer(){return player;}
        @Override public GameServer getServer(){return server;}
        @Override public SessionState getState(){return SessionState.ACTIVE;}
        @Override public void send(BasePacket packet){player.sendPacket(packet);}
    }
    static void set(Object o,Class<?> owner,String name,Object value)throws Exception{
        var f=owner.getDeclaredField(name);f.setAccessible(true);f.set(o,value);
    }
    @BeforeAll static void resources()throws Exception{
        assertNotNull(Grasscutter.getConfig());
        originalPoints=new HashMap<>(GameData.getScenePointEntryMap());originalScenes=new HashMap<>(GameData.getSceneDataMap());
        originalDungeons=new HashMap<>(GameData.getDungeonDataMap());originalPointIds=new ArrayList<>(GameData.getScenePointIdList());
        originalPerScene=new HashMap<>(GameData.getScenePointsPerScene());
        GameData.getScenePointEntryMap().clear();GameData.getSceneDataMap().clear();GameData.getDungeonDataMap().clear();
        GameData.getScenePointIdList().clear();GameData.getScenePointsPerScene().clear();
        RechargeDiskDetails48.registerEntryPoint();
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/SceneExcelConfigData.json"))).getAsJsonArray()){
            var data=JSON.fromJson(row,SceneData.class);if(data.getId()==3)GameData.getSceneDataMap().put(3,data);
        }
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/DungeonExcelConfigData.json"))).getAsJsonArray()){
            var data=JSON.fromJson(row,DungeonData.class);if(data.getId()>=9121&&data.getId()<=9126)GameData.getDungeonDataMap().put(data.getId(),data);
        }
        assertEquals(6,GameData.getDungeonDataMap().size());
    }
    @AfterAll static void restore(){
        GameData.getScenePointEntryMap().clear();GameData.getScenePointEntryMap().putAll(originalPoints);
        GameData.getSceneDataMap().clear();GameData.getSceneDataMap().putAll(originalScenes);
        GameData.getDungeonDataMap().clear();GameData.getDungeonDataMap().putAll(originalDungeons);
        GameData.getScenePointIdList().clear();GameData.getScenePointIdList().addAll(originalPointIds);
        GameData.getScenePointsPerScene().clear();GameData.getScenePointsPerScene().putAll(originalPerScene);
    }
    @BeforeEach void setup()throws Exception{
        originalQuesting=GAME_OPTIONS.questing.enabled;GAME_OPTIONS.questing.enabled=false;
        player=new TestPlayer();player.setUid(3333);player.setSceneId(3);
        player.activities=(TestActivities)MEMORY.allocateInstance(TestActivities.class);player.activities.open=true;
        player.activities.config=new ActivityConfigItem();player.activities.config.setActivityId(5202);day(6);
        world=(TestWorld)MEMORY.allocateInstance(TestWorld.class);world.host=player;player.world=world;
        world.scene=(TestScene)MEMORY.allocateInstance(TestScene.class);world.scene.data=GameData.getSceneDataMap().get(3);
        world.scene.scripts=(TestScripts)MEMORY.allocateInstance(TestScripts.class);player.setScene(world.scene);
        session=(TestSession)MEMORY.allocateInstance(TestSession.class);session.player=player;
        session.server=(GameServer)MEMORY.allocateInstance(GameServer.class);
        set(session.server,GameServer.class,"dungeonSystem",MEMORY.allocateInstance(DungeonSystem.class));
        router=(GameServerPacketHandler)MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router,GameServerPacketHandler.class,"handlers",new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerDungeonEntryInfoReq.class);router.registerPacketHandler(HandlerSceneTransToPointReq.class);
    }
    @AfterEach void reset(){GAME_OPTIONS.questing.enabled=originalQuesting;}
    void day(int day){player.activities.config.setBeginTime(new Date(System.currentTimeMillis()-(day-1)*86400000L-60000));}
    static DynamicMessage message(String name,Object... fields){
        var d=NATIVE.findMessageTypeByName(name);var b=DynamicMessage.newBuilder(d);
        for(int i=0;i<fields.length;i+=2)b.setField(d.findFieldByNumber((Integer)fields[i]),fields[i+1]);return b.build();
    }
    static Object field(Message m,int n){return m.getField(m.getDescriptorForType().findFieldByNumber(n));}
    Message reply(Class<? extends BasePacket> type,String raw,int opcode)throws Exception{
        var packet=player.packets.stream().filter(type::isInstance).reduce((a,b)->b).orElse(null);
        assertNotNull(packet,"Native entrance request must receive its response");var wire=Protocol48.outbound(packet);
        assertNotNull(wire);assertEquals(opcode,wire.getOpcode());var m=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw),wire.getData());
        assertTrue(m.getUnknownFields().asMap().isEmpty());return m;
    }
    Message query(boolean batch,int scene,int point)throws Exception{
        var req=message("IFKHHBJGKLP",10,point,14,scene);
        if(batch){
            var b=DynamicMessage.newBuilder(NATIVE.findMessageTypeByName("IFKHHBJGKLP"));
            b.addRepeatedField(b.getDescriptorForType().findFieldByNumber(7),message("HPBDBFGACJC",1,scene,2,point));req=b.build();
        }
        router.handle(session,8842,new byte[0],req.toByteArray());return reply(PacketDungeonEntryInfoRsp.class,"GFENLGBIIIK",2485);
    }
    void levels(Message rsp,int count){
        assertEquals(0,field(rsp,13));assertEquals(1344,field(rsp,4));
        var points=(List<Message>)field(rsp,6);assertEquals(1,points.size());assertEquals(3,field(points.get(0),8));assertEquals(1344,field(points.get(0),13));
        var ids=(List<Message>)field(points.get(0),11);assertEquals(count,ids.size());
        for(int i=0;i<count;i++)assertEquals(9121+i,field(ids.get(i),4));
        assertEquals(count,((List<?>)field(rsp,14)).size());
    }
    @Test void singleEntranceAnimationQueryReceivesSixActualDungeons()throws Exception{levels(query(false,3,1344),6);}
    @Test void entranceListQueryReceivesScenePointAndDungeons()throws Exception{levels(query(true,3,1344),6);}
    @ParameterizedTest @ValueSource(ints={1,3,6})void releasedDaysGateTheEntryDungeonList(int day)throws Exception{day(day);levels(query(true,3,1344),day);}
    @Test void closedActivityReturnsFailureInsteadOfOpeningAllDungeons()throws Exception{player.activities.open=false;assertNotEquals(0,field(query(true,3,1344),13));}
    @Test void invalidPointReturnsFailure()throws Exception{assertNotEquals(0,field(query(true,3,65535),13));}
    @Test void entryRegistrationPreservesExistingResourceAndDoesNotDuplicateIds(){
        var before=GameData.getScenePointEntryById(3,1344);RechargeDiskDetails48.registerEntryPoint();
        assertSame(before,GameData.getScenePointEntryById(3,1344));assertEquals(1,Collections.frequency(GameData.getScenePointIdList(),1344));
    }
    void teleport(){router.handle(session,26871,new byte[0],message("NOFGEMKOEAL",7,3,15,1344).toByteArray());}
    @Test void mapTeleportUsesOriginal48EntranceCoordinatesAndRealSceneToken()throws Exception{
        assertEquals(26871,Protocol48.opcode("SceneTransToPointReq"));
        var point=GameData.getScenePointEntryById(3,1344).getPointData();var pos=point.getTranPos().clone();
        teleport();var rsp=reply(PacketSceneTransToPointRsp.class,"GFLGFGNNFKI",27181);
        assertEquals(0,field(rsp,13));assertEquals(3,field(rsp,12));assertEquals(1344,field(rsp,14));
        assertTrue(player.getPosition().equal3d(pos));assertEquals(1,world.transfers);
        var enter=reply(PacketPlayerEnterSceneNotify.class,"FMPEKNIDLOP",4684);
        assertEquals(3,field(enter,4));assertTrue(player.getEnterSceneToken()>0);assertEquals(player.getEnterSceneToken(),field(enter,11));
        assertTrue(point.getTranPos().equal3d(pos));
    }
    @Test void rejectedTransferRepliesWithoutReportingInternalServerError()throws Exception{
        world.reject=true;teleport();var rsp=reply(PacketSceneTransToPointRsp.class,"GFLGFGNNFKI",27181);
        assertEquals(505,field(rsp,13));assertTrue(player.packets.stream().noneMatch(PacketPlayerEnterSceneNotify.class::isInstance));
    }
}
