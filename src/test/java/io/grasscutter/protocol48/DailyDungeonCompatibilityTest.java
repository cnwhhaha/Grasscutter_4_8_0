package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.dungeon.*;
import emu.grasscutter.data.excels.monster.MonsterData;
import emu.grasscutter.game.activity.ActivityManager;
import emu.grasscutter.game.dungeons.*;
import emu.grasscutter.game.dungeons.enums.DungeonPassConditionType;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.WatcherTriggerType;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.proto.SelectWorktopOptionReqOuterClass.SelectWorktopOptionReq;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class DailyDungeonCompatibilityTest {
    static final Unsafe MEMORY;
    static final Descriptors.FileDescriptor NATIVE;
    static {try{var f=Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);MEMORY=(Unsafe)f.get(null);}
        catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static {try(var input=DailyDungeonCompatibilityTest.class.getResourceAsStream("/protocol48/forge-statue-4.8.pb")){
        NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),new Descriptors.FileDescriptor[0]);
    }catch(Exception error){throw new ExceptionInInitializerError(error);}}
    static <T>T allocate(Class<T> c)throws Exception{return c.cast(MEMORY.allocateInstance(c));}
    public static class TestActivities extends ActivityManager {
        TestActivities(){super(null);}
        @Override public void triggerWatcher(WatcherTriggerType type,String...args){}
    }
    public static class TestPlayer extends Player {
        TestActivities activities;
        @Override public ActivityManager getActivityManager(){return activities;}
    }
    public static class TestScripts extends SceneScriptManager {
        SceneConfig config;Map<Integer,SceneBlock> blocks;TestScene scene;
        TestScripts(){super(null);}
        @Override public SceneConfig getConfig(){return config;}
        @Override public Map<Integer,SceneBlock> getBlocks(){return blocks;}
        @Override public void loadBlockFromScript(SceneBlock block){}
        @Override public Future<?> callEvent(ScriptArgs args){return CompletableFuture.completedFuture(null);}
        @Override public void removeMonstersInGroup(SceneGroup group){
            scene.entities.values().removeIf(e->e instanceof EntityMonster && e.getGroupId()==group.id);
        }
    }
    public static class TestScene extends Scene {
        Map<Integer,GameEntity> entities;List<Player> players;List<BasePacket> packets;
        TestScripts scripts;DungeonManager dungeon;int completions;
        TestScene(){super(null,null);}
        @Override public int getId(){return 40763;}
        @Override public int getSceneTimeSeconds(){return 100;}
        @Override public Map<Integer,GameEntity> getEntities(){return entities;}
        @Override public List<Player> getPlayers(){return players;}
        @Override public SceneScriptManager getScriptManager(){return scripts;}
        @Override public DungeonManager getDungeonManager(){return dungeon;}
        @Override public synchronized void addEntity(GameEntity e){entities.put(e.getId(),e);}
        @Override public void addEntities(Collection<? extends GameEntity> list){list.forEach(this::addEntity);}
        @Override public synchronized void removeEntity(GameEntity e,VisionType type){entities.remove(e.getId());}
        @Override public void broadcastPacket(BasePacket p){packets.add(p);}
        @Override public void triggerDungeonEvent(DungeonPassConditionType type,int...args){
            if(type==DungeonPassConditionType.DUNGEON_COND_FINISH_CHALLENGE && args[0]==1){
                completions++;dungeon.getFinishedConditions()[0]=1;
            }
        }
    }
    public static class TestGadget extends EntityGadget {
        int gadgetId,state;Position pos;GadgetContent content;
        TestGadget(){super(null,0,null);}
        void initialize(int id){this.id=id;}
        @Override public int getGadgetId(){return gadgetId;}
        @Override public Position getPosition(){return pos;}
        @Override public GadgetContent getContent(){return content;}
        @Override public void setState(int state){this.state=state;}
        @Override public int getState(){return state;}
        @Override public void buildContent(){
            if(content==null)content=gadgetId==70360010?new GadgetWorktop(this):new GadgetRewardStatue(this);
        }
    }
    public static class TestMonster extends EntityMonster {
        TestMonster(){super(null,null,null,null,1);}
        void initialize(int id){this.id=id;}
    }
    public static class TestCompatibility extends DailyDungeonCompatibility {
        int nextId;TestScene target;
        TestCompatibility(DungeonManager d){super(d);target=(TestScene)d.getScene();nextId=1000;}
        @Override protected EntityGadget createGadget(int id,Position pos,int config,int state){
            try{var g=allocate(TestGadget.class);g.initialize(nextId++);g.gadgetId=id;g.pos=pos;g.setState(state);g.setConfigId(config);return g;}
            catch(Exception e){throw new AssertionError(e);}
        }
        @Override protected EntityMonster createMonster(int id,Position pos,int config){
            try{var m=allocate(TestMonster.class);m.initialize(nextId++);m.setConfigId(config);
                m.setGroupId(200000000+target.getId()*1000+999);return m;}
            catch(Exception e){throw new AssertionError(e);}
        }
    }
    TestScene scene;DungeonData data;DungeonPassConfigData oldPass;MonsterData oldMonster;
    static final Gson JSON=new Gson();
    @BeforeEach void setup()throws Exception{
        assertNotNull(Grasscutter.getConfig());
        oldPass=GameData.getDungeonPassConfigDataMap().put(51,JSON.fromJson(
            "{\"id\":51,\"logicType\":\"LOGIC_AND\",\"conds\":[{\"condType\":\"DUNGEON_COND_FINISH_CHALLENGE\",\"param\":[1,0,0]}]}",DungeonPassConfigData.class));
        oldMonster=GameData.getMonsterDataMap().put(22110302,new MonsterData());
        scene=allocate(TestScene.class);scene.entities=new HashMap<>();scene.packets=new ArrayList<>();
        var player=allocate(TestPlayer.class);player.activities=allocate(TestActivities.class);scene.players=List.of(player);
        scene.scripts=allocate(TestScripts.class);scene.scripts.scene=scene;scene.scripts.blocks=new HashMap<>();
        scene.scripts.config=new SceneConfig();scene.scripts.config.born_pos=new Position(0,9,28);
        data=domain("DUNGEON_DAILY_FIGHT","DUNGEON_SUB_TALENT",new int[]{22110302,22110302});
        scene.dungeon=new DungeonManager(scene,data);
    }
    @AfterEach void restore(){
        if(oldPass==null)GameData.getDungeonPassConfigDataMap().remove(51);else GameData.getDungeonPassConfigDataMap().put(51,oldPass);
        if(oldMonster==null)GameData.getMonsterDataMap().remove(22110302);else GameData.getMonsterDataMap().put(22110302,oldMonster);
    }
    DungeonData domain(String type,String sub,int[] roster){
        return JSON.fromJson("{\"id\":4463,\"sceneId\":40763,\"passCond\":51,\"showLevel\":88,\"type\":\""+type+
                "\",\"subType\":\""+sub+"\",\"previewMonsterList\":"+JSON.toJson(roster)+"}",DungeonData.class);
    }
    TestGadget gadget(int id){return scene.entities.values().stream().filter(e->e instanceof TestGadget g && g.gadgetId==id)
            .map(e->(TestGadget)e).findFirst().orElse(null);}
    void choose(TestGadget key,int option){((GadgetWorktop)key.getContent()).onSelectWorktopOption(
            SelectWorktopOptionReq.newBuilder().setGadgetEntityId(key.getId()).setOptionId(option).build());}
    List<EntityMonster> enemies(){return scene.entities.values().stream().filter(e->e instanceof EntityMonster).map(e->(EntityMonster)e).toList();}
    @ParameterizedTest @ValueSource(strings={"DUNGEON_SUB_TALENT","DUNGEON_SUB_WEAPON","DUNGEON_SUB_RELIQUARY"})
    void compatibilityIsAvailableForTheThreeMaterialCategories(String subtype){assertTrue(DailyDungeonCompatibility.isMaterialDomain(domain("DUNGEON_DAILY_FIGHT",subtype,new int[]{1})));}
    @ParameterizedTest @ValueSource(strings={"DUNGEON_NONE","DUNGEON_TOWER","DUNGEON_ACTIVITY","DUNGEON_PLOT"})
    void unrelatedDungeonsNeverUseThisEncounter(String type){assertFalse(DailyDungeonCompatibility.isMaterialDomain(domain(type,"DUNGEON_SUB_TALENT",new int[]{1})));}
    @Test void redKeyAppearsOnceWithTheNativeStartOption(){
        var c=new TestCompatibility(scene.dungeon);c.ensureEntry();c.ensureEntry();
        assertEquals(1,scene.entities.size());var key=gadget(70360010);assertNotNull(key);
        assertEquals(Set.of(7),((GadgetWorktop)key.getContent()).getWorktopOptions());assertEquals(202,key.getState());
        assertNull(gadget(70340012));assertNull(scene.getChallenge());
    }
    @Test void challengeStartsOnlyFromOptionSevenAndUsesTheConfiguredRoster(){
        var c=new TestCompatibility(scene.dungeon);c.ensureEntry();var key=gadget(70360010);
        choose(key,12);assertNull(scene.getChallenge());choose(key,7);
        assertTrue(scene.getChallenge().inProgress());assertEquals(2,enemies().size());assertNull(gadget(70360010));
        assertEquals(2,scene.getChallenge().getGoal());assertFalse(scene.dungeon.isFinishedSuccessfully());
    }
    @Test void onlyTrackedKillsCountAndRewardAppearsAfterSuccess(){
        var c=new TestCompatibility(scene.dungeon);c.ensureEntry();choose(gadget(70360010),7);
        var challenge=scene.getChallenge();var enemies=enemies();
        challenge.onMonsterDeath(enemies.get(0));challenge.onMonsterDeath(enemies.get(0));
        assertEquals(1,challenge.getScore().get());assertNull(gadget(70340012));
        challenge.onMonsterDeath(enemies.get(1));
        assertTrue(challenge.isSuccess());assertTrue(scene.dungeon.isFinishedSuccessfully());assertEquals(1,scene.completions);
        assertNotNull(gadget(70340012));assertEquals(401,gadget(70340012).getState());
        assertInstanceOf(GadgetRewardStatue.class,gadget(70340012).getContent());
        challenge.onMonsterDeath(enemies.get(1));assertEquals(1,scene.completions);
    }
    @Test void failedChallengeRestoresTheKeyAndNeverCreatesAReward(){
        var c=new TestCompatibility(scene.dungeon);c.ensureEntry();choose(gadget(70360010),7);scene.getChallenge().fail();
        assertFalse(scene.dungeon.isFinishedSuccessfully());assertTrue(enemies().isEmpty());
        assertNotNull(gadget(70360010));assertNull(gadget(70340012));
        choose(gadget(70360010),7);assertEquals(2,enemies().size());assertTrue(scene.getChallenge().inProgress());
    }
    @Test void completeOrPartialNativeDefinitionsArePreserved(){
        var group=SceneGroup.of(240763002);group.setLoaded(true);group.gadgets=new HashMap<>();
        var key=new SceneGadget();key.gadget_id=70360010;group.gadgets.put(1,key);
        var block=new SceneBlock();block.groups=Map.of(group.id,group);scene.scripts.blocks.put(40763,block);
        assertTrue(DailyDungeonCompatibility.hasNativeChallengeObjects(scene));
        new TestCompatibility(scene.dungeon).ensureEntry();assertTrue(scene.entities.isEmpty());
    }
    @Test void missingPreviewDefinitionsCannotCreateAFakeEncounter(){
        scene.dungeon=new DungeonManager(scene,domain("DUNGEON_DAILY_FIGHT","DUNGEON_SUB_TALENT",new int[]{99999999}));
        new TestCompatibility(scene.dungeon).ensureEntry();assertTrue(scene.entities.isEmpty());
    }
    static Object field(Message value,int tag){return value.getField(value.getDescriptorForType().findFieldByNumber(tag));}
    DynamicMessage packet(String name,String raw,int cmd)throws Exception{
        var actual=scene.packets.stream().filter(p->p.getClass().getSimpleName().equals("Packet"+name)).findFirst().orElseThrow();
        var wire=Protocol48.outbound(actual);assertNotNull(wire);assertEquals(cmd,wire.getOpcode());
        var parsed=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw),wire.getData());
        assertTrue(parsed.getUnknownFields().asMap().isEmpty());return parsed;
    }
    @Test void nativeClientReceivesTheChallengeIdentityProgressAndCompletion()throws Exception{
        var c=new TestCompatibility(scene.dungeon);c.ensureEntry();choose(gadget(70360010),7);
        var begin=packet("DungeonChallengeBeginNotify","HHIEJBHBBJK",22229);
        assertEquals(1,field(begin,8));assertEquals(1,field(begin,10));assertEquals(240763999,field(begin,15));
        assertEquals(List.of(2,240763999),field(begin,3));
        var progress=packet("ChallengeDataNotify","JIDALMGCBFH",4143);
        assertEquals(1,field(progress,15));assertEquals(1,field(progress,7));assertEquals(0,field(progress,8));
        var enemies=enemies();for(var enemy:enemies)scene.getChallenge().onMonsterDeath(enemy);
        var finish=packet("DungeonChallengeFinishNotify","ADFNGJIJLEO",9807);
        assertEquals(1,field(finish,5));assertEquals(true,field(finish,11));
    }
}
