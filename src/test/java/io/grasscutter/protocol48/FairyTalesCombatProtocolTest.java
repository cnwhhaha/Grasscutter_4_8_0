package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.dungeon.*;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.dungeons.DungeonSystem;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo;
import emu.grasscutter.net.proto48.*;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerFairyTalesEnterDungeonReq;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Native archive descriptors -> actual router -> real DungeonSystem and temporary teams. */
class FairyTalesCombatProtocolTest {
    static final Unsafe MEMORY;
    static final Descriptors.FileDescriptor NATIVE;
    static final Gson JSON = new Gson();
    static final int A=10000021, B=10000022, C=10000023;
    static Map<Integer,DungeonData> oldDungeons;
    static Map<Integer,SceneData> oldScenes;
    static Map<Integer,DungeonPassConfigData> oldPasses;
    TestPlayer player; TestSession session; TestWorld world; TestScene source;
    GameServerPacketHandler router; boolean oldQuesting;
    static {
        try (var input=FairyTalesCombatProtocolTest.class.getResourceAsStream("/protocol48/fairy-tales-combat-4.8.pb")) {
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            var field=Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
            MEMORY=(Unsafe)field.get(null);
        } catch(Exception error) { throw new ExceptionInInitializerError(error); }
    }
    public static class TestAvatar extends Avatar {
        int avatarId; long guid;
        @Override public int getAvatarId(){return avatarId;}
        @Override public long getGuid(){return guid;}
        @Override public boolean sendSkillExtraChargeMap(){return false;}
        @Override public void save(){fail("Entry must not save avatars");}
    }
    public static class TestEntity extends EntityAvatar {
        TestAvatar avatar; TestEntity(){super((Avatar)null);}
        @Override public Avatar getAvatar(){return avatar;}
        @Override public boolean isAlive(){return true;}
    }
    public static class TestStorage extends AvatarStorage {
        final Map<Integer,Avatar> values=new HashMap<>();
        TestStorage(Player player){super(player);}
        @Override public Avatar getAvatarById(int id){return values.get(id);}
        @Override public Avatar getAvatarByGuid(long guid){return values.values().stream()
                .filter(avatar->avatar.getGuid()==guid).findFirst().orElse(null);}
    }
    public static class TestActivities extends ActivityManager {
        ActivityInfo info; boolean available=true;
        TestActivities(){super(null);}
        @Override public boolean isActivityOpen(int id){return available && id==2032;}
        @Override public boolean isActivityActive(int id){return available && id==2032;}
        @Override public ActivityInfo getInfoProtoByActivityId(int id){return id==2032?info:null;}
    }
    public static class TestPlayer extends Player {
        TestActivities activities; TestStorage storage; TeamManager teams;
        TestWorld world; Scene scene; List<BasePacket> packets;
        @Override public ActivityManager getActivityManager(){return activities;}
        @Override public AvatarStorage getAvatars(){return storage;}
        @Override public TeamManager getTeamManager(){return teams;}
        @Override public World getWorld(){return world;}
        @Override public Scene getScene(){return scene;}
        @Override public boolean isInMultiplayer(){return false;}
        @Override public void sendPacket(BasePacket packet){packets.add(packet);}
        @Override public void save(){fail("Entry must not save players");}
    }
    public static class TestWorld extends World {
        TestPlayer player; boolean reject; int transfers, requestedDungeon;
        TestWorld(){super(null);}
        @Override public boolean isMultiplayer(){return false;}
        @Override public List<Player> getPlayers(){return List.of();}
        @Override public void broadcastPacket(BasePacket packet){player.sendPacket(packet);}
        @Override public boolean transferPlayerToScene(Player ignored,int sceneId,DungeonData dungeon){
            transfers++;requestedDungeon=dungeon.getId();
            if(reject)return false;
            try {var destination=allocate(TestScene.class);destination.id=sceneId;destination.world=this;
                player.scene=destination;return true;} catch(Exception error){throw new RuntimeException(error);}
        }
    }
    public static class TestScene extends Scene {
        int id; TestWorld world; TestScene(){super(null,null);}
        @Override public int getId(){return id;}
        @Override public World getWorld(){return world;}
    }
    public static class TestSession extends GameSession {
        TestPlayer player; GameServer server; TestSession(){super(null);}
        @Override public Player getPlayer(){return player;}
        @Override public GameServer getServer(){return server;}
        @Override public SessionState getState(){return SessionState.ACTIVE;}
        @Override public void send(BasePacket packet){player.sendPacket(packet);}
    }
    static <T>T allocate(Class<T> type)throws Exception{return type.cast(MEMORY.allocateInstance(type));}
    static void set(Object target,Class<?> owner,String name,Object value)throws Exception{
        var field=owner.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    @BeforeAll static void resources()throws Exception {
        assertNotNull(Grasscutter.getConfig());
        oldDungeons=new HashMap<>(GameData.getDungeonDataMap());oldScenes=new HashMap<>(GameData.getSceneDataMap());
        oldPasses=new HashMap<>(GameData.getDungeonPassConfigDataMap());
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/DungeonExcelConfigData.json"))).getAsJsonArray()){
            var data=JSON.fromJson(row,DungeonData.class);
            if(data.getId()>=9113&&data.getId()<=9116)GameData.getDungeonDataMap().put(data.getId(),data);
        }
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/SceneExcelConfigData.json"))).getAsJsonArray()){
            var data=JSON.fromJson(row,SceneData.class);
            if(data.getId()>=47817&&data.getId()<=47820)GameData.getSceneDataMap().put(data.getId(),data);
        }
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/DungeonPassExcelConfigData.json"))).getAsJsonArray()){
            var data=JSON.fromJson(row,DungeonPassConfigData.class);
            if(data.getId()==51)GameData.getDungeonPassConfigDataMap().put(51,data);
        }
    }
    @AfterAll static void restoreResources(){
        GameData.getDungeonDataMap().clear();GameData.getDungeonDataMap().putAll(oldDungeons);
        GameData.getSceneDataMap().clear();GameData.getSceneDataMap().putAll(oldScenes);
        GameData.getDungeonPassConfigDataMap().clear();GameData.getDungeonPassConfigDataMap().putAll(oldPasses);
    }
    @BeforeEach void setup()throws Exception {
        oldQuesting=GAME_OPTIONS.questing.enabled;GAME_OPTIONS.questing.enabled=false;
        player=allocate(TestPlayer.class);player.packets=new ArrayList<>();
        player.activities=allocate(TestActivities.class);player.activities.available=true;
        player.activities.info=ActivityInfo.newBuilder().setActivityId(2032).setActivityType(4802)
                .setScheduleId(2032001).setBeginTime(1546272000).setEndTime(2100000000).build();
        player.storage=new TestStorage(player);player.teams=new TeamManager(player);
        world=allocate(TestWorld.class);world.player=player;player.world=world;
        source=allocate(TestScene.class);source.id=100;source.world=world;player.scene=source;
        for(int id:new int[]{A,B,C}){
            var avatar=allocate(TestAvatar.class);avatar.avatarId=id;avatar.guid=0x100000000L+id;
            player.storage.values.put(id,avatar);
            if(id!=C){var entity=allocate(TestEntity.class);entity.avatar=avatar;player.teams.getActiveTeam().add(entity);}
        }
        var server=allocate(GameServer.class);set(server,GameServer.class,"dungeonSystem",allocate(DungeonSystem.class));
        session=allocate(TestSession.class);session.player=player;session.server=server;
        router=allocate(GameServerPacketHandler.class);
        set(router,GameServerPacketHandler.class,"handlers",new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerFairyTalesEnterDungeonReq.class);
    }
    @AfterEach void restoreQuesting(){GAME_OPTIONS.questing.enabled=oldQuesting;}
    DynamicMessage request(int level,int difficulty,int[] first,int[] second){
        var type=NATIVE.findMessageTypeByName("ALOBOJGLIFF");var message=DynamicMessage.newBuilder(type)
                .setField(type.findFieldByNumber(2),level).setField(type.findFieldByNumber(4),difficulty);
        for(int id:first)message.addRepeatedField(type.findFieldByNumber(7),id);
        for(int id:second)message.addRepeatedField(type.findFieldByNumber(3),id);
        return message.build();
    }
    int route(byte[] request)throws Exception{
        player.packets.clear();router.handle(session,26922,new byte[0],request);
        var replies=player.packets.stream().filter(packet->packet.getOpcode()==22789).toList();
        assertEquals(1,replies.size(),"Every request must release the client's wait state");
        var wire=Protocol48.outbound(replies.get(0));assertNotNull(wire);
        var message=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("FJABHIMPDHL"),wire.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return (Integer)message.getField(message.getDescriptorForType().findFieldByNumber(10));
    }
    byte[] request(int level,int difficulty){return request(level,difficulty,new int[]{A,B},new int[]{C,A}).toByteArray();}
    @ParameterizedTest @CsvSource({"1,1,9113,47817,39","1,2,9113,47817,69","1,3,9113,47817,89",
            "2,1,9114,47818,39","2,2,9114,47818,69","2,3,9114,47818,89",
            "3,1,9115,47819,39","3,2,9115,47819,69","3,3,9115,47819,89",
            "4,1,9116,47820,39","4,2,9116,47820,69","4,3,9116,47820,89"})
    void entersActualConfiguredDungeonWithSelectedDifficultyAndTeams(int level,int difficulty,int dungeon,int scene,int monster)throws Exception{
        assertEquals(0,route(request(level,difficulty)));assertEquals(1,world.transfers);
        assertEquals(dungeon,world.requestedDungeon);assertEquals(scene,player.getScene().getId());
        var manager=player.getScene().getDungeonManager();assertNotNull(manager);
        assertEquals(monster,manager.getLevelForMonster(1));assertEquals(2032001,manager.getFairyTalesCombat().scheduleId());
        assertEquals(List.of(A,B),manager.getFairyTalesCombat().firstTeam());
        assertEquals(List.of(C,A),manager.getFairyTalesCombat().secondTeam());
        assertEquals(List.of(A,B),player.teams.getCurrentTeamInfo().getAvatars());
        assertEquals(100,player.getScene().getPrevScene());assertEquals(25,player.getScene().getPrevScenePoint());
    }
    @ParameterizedTest @ValueSource(ints={0,5,999,-1})
    void rejectsUnknownLevelsWithoutTransferring(int level)throws Exception{
        assertNotEquals(0,route(request(level,1)));assertEquals(0,world.transfers);
    }
    @ParameterizedTest @ValueSource(ints={0,4,999,-1})
    void rejectsUnknownDifficultiesWithoutTransferring(int difficulty)throws Exception{
        assertNotEquals(0,route(request(1,difficulty)));assertEquals(0,world.transfers);
    }
    @Test void rejectsEmptyDuplicateUnknownAndOversizedTeams()throws Exception{
        for(int[] first:new int[][]{{},{A,A},{999},{A,B,C,10000024,10000025}})
            assertNotEquals(0,route(request(1,1,first,new int[]{C}).toByteArray()));
        assertNotEquals(0,route(request(1,1,new int[]{A},new int[]{}).toByteArray()));
        assertEquals(0,world.transfers);assertSame(source,player.getScene());
    }
    @Test void rejectsClosedFinishedAndNotYetOpenLevels()throws Exception{
        player.activities.available=false;assertEquals(13496,route(request(1,1)));
        player.activities.available=true;player.activities.info=player.activities.info.toBuilder().setIsFinished(true).build();
        assertEquals(13496,route(request(1,1)));
        player.activities.info=player.activities.info.toBuilder().setIsFinished(false)
                .setBeginTime((int)(System.currentTimeMillis()/1000-86400)).build();
        assertEquals(13496,route(request(1,1)));assertEquals(0,world.transfers);
    }
    @Test void doesNotBypassStoryPrerequisitesWhenQuestingIsEnabled()throws Exception{
        GAME_OPTIONS.questing.enabled=true;assertEquals(13496,route(request(1,1)));assertEquals(0,world.transfers);
    }
    @Test void rejectedTeleportDoesNotReturnSuccessOrReplaceTheTeam()throws Exception{
        world.reject=true;assertNotEquals(0,route(request(1,1)));
        assertSame(source,player.getScene());assertNull(source.getDungeonManager());
        assertTrue(player.teams.getCurrentTeamInfo().getAvatars().isEmpty());
    }
    @Test void repeatedNativeStartDoesNotCreateAnotherDungeonOrResetTheRun()throws Exception{
        var bytes=request(1,2);assertEquals(0,route(bytes));var manager=player.getScene().getDungeonManager();
        assertEquals(0,route(bytes));assertEquals(1,world.transfers);assertSame(manager,player.getScene().getDungeonManager());
    }
    @Test void missingSceneResourceAndWrongSourceAreRejected()throws Exception{
        source.id=3;assertNotEquals(0,route(request(1,1)));source.id=100;
        var data=GameData.getSceneDataMap().remove(47817);
        try{assertNotEquals(0,route(request(1,1)));}finally{GameData.getSceneDataMap().put(47817,data);}
        assertEquals(0,world.transfers);
    }
    @Test void malformedNativePayloadStillReceivesAnErrorReply()throws Exception{
        assertNotEquals(0,route(new byte[]{0x12,(byte)0xff}));assertEquals(0,world.transfers);
    }
}
