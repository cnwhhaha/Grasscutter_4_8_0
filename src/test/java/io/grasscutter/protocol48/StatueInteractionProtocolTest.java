package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.city.CityInfoData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.net.proto.QuestOuterClass.Quest;
import emu.grasscutter.net.proto.LevelupCityReqOuterClass.LevelupCityReq;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketQuestListNotify;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import sun.misc.Unsafe;

class StatueInteractionProtocolTest {
    static final Unsafe MEMORY;
    static final Descriptors.FileDescriptor NATIVE;
    static {
        try(var in=StatueInteractionProtocolTest.class.getResourceAsStream("/protocol48/forge-statue-4.8.pb")) {
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(in),
                    new Descriptors.FileDescriptor[0]);
            var f=Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); MEMORY=(Unsafe)f.get(null);
        } catch(Exception error) { throw new ExceptionInInitializerError(error); }
    }
    public static class TestPlayer extends Player {
        Map<Integer,Set<Integer>> points,areas; QuestManager quests;
        @Override public Set<Integer> getUnlockedScenePoints(int scene){return points.computeIfAbsent(scene,k->new HashSet<>());}
        @Override public Set<Integer> getUnlockedSceneAreas(int scene){return areas.computeIfAbsent(scene,k->new HashSet<>());}
        @Override public QuestManager getQuestManager(){return quests;}
    }
    public static class TestQuest extends GameQuest {
        TestPlayer owner; Quest value;
        @Override public Player getOwner(){return owner;}
        @Override public int getSubQuestId(){return value.getQuestId();}
        @Override public QuestState getState(){return QuestState.values()[value.getState()];}
        @Override public Quest toProto(){return value;}
    }
    TestPlayer player; boolean questing;
    static <T>T allocate(Class<T> type)throws Exception{return type.cast(MEMORY.allocateInstance(type));}
    @BeforeEach void setup()throws Exception{
        assertNotNull(Grasscutter.getConfig()); questing=GAME_OPTIONS.questing.enabled;GAME_OPTIONS.questing.enabled=false;
        player=allocate(TestPlayer.class);player.points=new HashMap<>();player.areas=new HashMap<>();
        player.quests=allocate(QuestManager.class);
        var quests=QuestManager.class.getDeclaredField("mainQuests");quests.setAccessible(true);
        quests.set(player.quests,new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<GameMainQuest>());
    }
    @AfterEach void restore(){GAME_OPTIONS.questing.enabled=questing;}
    static Stream<StatueInteraction48.Rule> rules(){return StatueInteraction48.rules().stream();}
    void unlock(StatueInteraction48.Rule r){player.getUnlockedScenePoints(r.sceneId()).add(r.pointId());player.getUnlockedSceneAreas(r.sceneId()).add(r.areaId());}
    static Object field(Message m,int n){return m.getField(m.getDescriptorForType().findFieldByNumber(n));}
    DynamicMessage login()throws Exception{
        var wire=Protocol48.outbound(new PacketQuestListNotify(player));assertNotNull(wire);assertEquals(9266,wire.getOpcode());
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("EGBDJGCKJFE"),wire.getData());
    }
    @ParameterizedTest @MethodSource("rules")
    void everyNativeStatueMenuReceivesItsFinishedUnlockCondition(StatueInteraction48.Rule rule)throws Exception{
        unlock(rule);var list=(List<?>)field(login(),11);assertEquals(1,list.size());
        var q=(Message)list.get(0);assertEquals(rule.questId(),field(q,1));assertEquals(3,field(q,2));
        assertTrue(q.getUnknownFields().asMap().isEmpty());assertTrue(player.quests.getMainQuests().isEmpty(),"No saved quest completion or rewards");
    }
    @Test void aLockedPointDoesNotGainAStatueMenuFromItsAreaAlone()throws Exception{
        var rule=StatueInteraction48.rules().get(0);player.getUnlockedSceneAreas(rule.sceneId()).add(rule.areaId());
        assertEquals(List.of(),field(login(),11));
    }
    @Test void anUnlockedPointStillNeedsItsActualArea()throws Exception{
        var rule=StatueInteraction48.rules().get(0);player.getUnlockedScenePoints(rule.sceneId()).add(rule.pointId());
        assertEquals(List.of(),field(login(),11));
    }
    @Test void storyServersRetainTheirActualQuestStates()throws Exception{
        StatueInteraction48.rules().forEach(this::unlock);GAME_OPTIONS.questing.enabled=true;
        assertEquals(List.of(),field(login(),11));
    }
    @Test void laterUpdatesPreserveProgressAndCannotRelockAnAlreadyUnlockedStatue()throws Exception{
        var rule=StatueInteraction48.rules().get(0);unlock(rule);
        var actual=Quest.newBuilder().setQuestId(rule.questId()).setState(2).setStartTime(1234).addFinishProgressList(9).build();
        var projected=StatueInteraction48.snapshot(player,actual);
        assertEquals(3,projected.getState());assertEquals(1234,projected.getStartTime());assertEquals(List.of(9),projected.getFinishProgressListList());
        assertEquals(2,actual.getState());
    }
    @Test void unrelatedQuestsAreNotModified(){
        StatueInteraction48.rules().forEach(this::unlock);
        var quest=Quest.newBuilder().setQuestId(123456).setState(2).build();assertSame(quest,StatueInteraction48.snapshot(player,quest));
    }
    @Test void theFirstLakeStatueUsesItsReal35205Prerequisite(){
        var first=StatueInteraction48.rules().stream().filter(r->r.questId()==35205).findFirst().orElseThrow();
        assertEquals(7,first.pointId());assertEquals(1,first.areaId());assertEquals(31141,first.talkId());
        assertEquals(62,StatueInteraction48.rules().size());
    }
    @Test void cityCrystalProgressAndOfferingCountUseNativeTags()throws Exception{
        var city=new CityInfoData(5);city.setLevel(4);city.setNumCrystal(37);
        var wire=Protocol48.outbound("CityInfo",city.toProto().toByteArray());
        var c=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("FFBHNKAEHEO"),wire);
        assertEquals(5,field(c,6));assertEquals(4,field(c,5));assertEquals(37,field(c,13));
        var d=NATIVE.findMessageTypeByName("KHDEPFHKBOE");
        var req=DynamicMessage.newBuilder(d).setField(d.findFieldByNumber(2),8).setField(d.findFieldByNumber(4),47)
                .setField(d.findFieldByNumber(12),3).build();
        var old=LevelupCityReq.parseFrom(Protocol48.inbound("LevelupCityReq",req.toByteArray()));
        assertEquals(8,old.getItemNum());assertEquals(47,old.getAreaId());assertEquals(3,old.getSceneId());
    }
}
