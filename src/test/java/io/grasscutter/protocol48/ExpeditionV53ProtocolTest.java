package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.RewardsHandbookV50ProtocolTest.set;
import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.avatar.AvatarStorage;
import emu.grasscutter.game.expedition.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;
import it.unimi.dsi.fastutil.ints.*;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;

class ExpeditionV53ProtocolTest {
    static final Gson JSON=new Gson();
    static final long A=0x123400000001L,B=0x123400000002L;
    static final Descriptors.FileDescriptor NATIVE;
    static Map<Integer,ItemData> oldItems;
    static {
        try(var input=ExpeditionV53ProtocolTest.class.getResourceAsStream("/protocol48/expedition-v53-4.8.pb")) {
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),new Descriptors.FileDescriptor[0]);
        } catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
    static <T>T allocate(Class<T> type)throws Exception {return type.cast(RewardsHandbookV50ProtocolTest.MEMORY.allocateInstance(type));}
    @BeforeAll static void data()throws Exception {
        assertNotNull(Grasscutter.getConfig());oldItems=new HashMap<>(GameData.getItemDataMap());
        GameData.getItemDataMap().clear();
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/MaterialExcelConfigData.json"))).getAsJsonArray()) {
            var d=JSON.fromJson(row,ItemData.class);GameData.getItemDataMap().put(d.getId(),d);
        }
    }
    @AfterAll static void restore(){GameData.getItemDataMap().clear();GameData.getItemDataMap().putAll(oldItems);}
    static class Session extends GameSession {
        RewardsHandbookV50ProtocolTest.TestPlayer player;GameServer server;Session(){super(null);}
        @Override public Player getPlayer(){return player;}
        @Override public GameServer getServer(){return server;}
        @Override public SessionState getState(){return SessionState.ACTIVE;}
        @Override public void send(BasePacket p){player.sendPacket(p);}
    }
    RewardsHandbookV50ProtocolTest.TestPlayer player;Session session;GameServerPacketHandler router;ExpeditionSystem system;
    @BeforeEach void setup()throws Exception {
        player=new RewardsHandbookV50ProtocolTest.TestPlayer();player.setUid(3333);
        system=allocate(ExpeditionSystem.class);var table=new Int2ObjectOpenHashMap<List<ExpeditionRewardDataList>>();
        for(var row:JsonParser.parseString(Files.readString(Path.of("src/main/resources/defaults/data/ExpeditionReward.json"))).getAsJsonArray()) {
            var d=JSON.fromJson(row,ExpeditionRewardInfo.class);table.put(d.getExpId(),d.getExpeditionRewardDataList());
        }
        set(system,ExpeditionSystem.class,"expeditionRewardData",table);
        session=allocate(Session.class);session.player=player;session.server=allocate(GameServer.class);
        set(session.server,GameServer.class,"expeditionSystem",system);
        var field=AvatarStorage.class.getDeclaredField("avatarsGuid");field.setAccessible(true);
        @SuppressWarnings("unchecked") var avatars=(Long2ObjectMap<Avatar>)field.get(player.getAvatars());
        avatars.put(A,allocate(Avatar.class));avatars.put(B,allocate(Avatar.class));
        router=allocate(GameServerPacketHandler.class);set(router,GameServerPacketHandler.class,"handlers",new Int2ObjectOpenHashMap<PacketHandler>());
        for(var type:List.of(HandlerAvatarExpeditionAllDataReq.class,HandlerAvatarExpeditionStartReq.class,
                HandlerAvatarExpeditionCallBackReq.class,HandlerAvatarExpeditionGetRewardReq.class))router.registerPacketHandler(type);
    }
    static DynamicMessage.Builder message(String raw){return DynamicMessage.newBuilder(NATIVE.findMessageTypeByName(raw));}
    static Object field(Message m,int tag){return m.getField(m.getDescriptorForType().findFieldByNumber(tag));}
    static void field(DynamicMessage.Builder b,int tag,Object value){b.setField(b.getDescriptorForType().findFieldByNumber(tag),value);}
    void send(int opcode,Message m){router.handle(session,opcode,new byte[0],m.toByteArray());}
    Message last(int opcode,String raw)throws Exception {
        var wire=Protocol48.outbound(player.packets.get(player.packets.size()-1));assertNotNull(wire);assertEquals(opcode,wire.getOpcode());
        var value=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw),wire.getData());
        assertTrue(value.getUnknownFields().asMap().isEmpty());return value;
    }
    Message param(long guid,int point,int hours){var p=message("IPBBJAMNDLE");field(p,15,guid);field(p,4,point);field(p,13,hours);return p.build();}
    Message start(Message...params)throws Exception {
        var req=message("GECHNEBHEPN");for(var p:params)req.addRepeatedField(req.getDescriptorForType().findFieldByNumber(13),p);
        send(22177,req.build());return last(21791,"NGHPCOAOEPG");
    }
    Message claim(long guid,boolean all)throws Exception {
        var req=message("FBCABNOINFO");field(req,10,guid);field(req,4,all);send(28264,req.build());return last(27470,"OMMDKNNEGFH");
    }
    void finished(long guid,int point) {player.addExpeditionInfo(guid,point,4,Utils.getCurrentSeconds()-4*3600-1);}
    @Test void nativeQueryReturnsAllAndOnlyConfiguredRewardLocations()throws Exception {
        send(29153,message("ALDAAGFMPDB").build());var rsp=last(26335,"NGALGDLGFHA");
        assertEquals(0,field(rsp,2));var points=(List<?>)field(rsp,6);assertEquals(18,points.size());
        assertTrue(points.containsAll(List.of(101,106,201,206,301,306)));assertFalse(points.contains(401));
        assertEquals(player.getExpeditionLimit(),field(rsp,14));
    }
    @Test void batchDispatchPreservesFullGuidsAndReturnsNativeParametersAndState()throws Exception {
        var rsp=start(param(A,101,4),param(B,102,8));assertEquals(0,field(rsp,10));
        assertEquals(2,player.getExpeditionInfo().size());assertEquals(101,player.getExpeditionInfo(A).getExpId());
        assertEquals(8,player.getExpeditionInfo(B).getHourTime());assertEquals(2,((List<?>)field(rsp,6)).size());
        var params=(List<?>)field(rsp,1);assertEquals(A,field((Message)params.get(0),15));assertEquals(B,field((Message)params.get(1),15));
        assertTrue(player.saves>0);assertTrue(player.inventory.grants.isEmpty());
    }
    @Test void invalidBatchesDoNotPartiallyDispatchOrOverwriteAnExistingQueue()throws Exception {
        assertNotEquals(0,field(start(param(A,101,4),param(999L,102,4)),10));assertTrue(player.getExpeditionInfo().isEmpty());
        assertNotEquals(0,field(start(param(A,101,0)),10));assertTrue(player.getExpeditionInfo().isEmpty());
        assertNotEquals(0,field(start(param(A,101,4),param(B,101,4)),10));assertTrue(player.getExpeditionInfo().isEmpty());
        start(param(A,101,4));int saved=player.getExpeditionInfo(A).getStartTime();
        assertNotEquals(0,field(start(param(A,102,4)),10));assertEquals(saved,player.getExpeditionInfo(A).getStartTime());
    }
    @Test void capacityAndEmptyBatchAreRejectedWithoutChangingActiveDispatches()throws Exception {
        assertNotEquals(0,field(start(),10));
        player.addExpeditionInfo(A,101,4,Utils.getCurrentSeconds());player.addExpeditionInfo(B,102,4,Utils.getCurrentSeconds());
        assertNotEquals(0,field(start(param(999L,103,4)),10));assertEquals(2,player.getExpeditionInfo().size());
    }
    @Test void unfinishedAndUnknownDispatchesCannotPayRewards()throws Exception {
        start(param(A,101,4));assertNotEquals(0,field(claim(A,false),4));assertNotEquals(0,field(claim(999L,false),4));
        assertTrue(player.inventory.grants.isEmpty());assertTrue(player.getExpeditionInfo().containsKey(A));
    }
    @Test void completedClaimIncludesCorrectRewardGroupAndCannotBeClaimedTwice()throws Exception {
        finished(A,101);var before=new HashMap<>(player.inventory.grants);var rsp=claim(A,false);assertEquals(0,field(rsp,4));
        assertFalse(player.getExpeditionInfo().containsKey(A));var groups=(List<?>)field(rsp,1);assertEquals(1,groups.size());
        var group=(Message)groups.get(0);var p=(Message)field(group,12);assertEquals(A,field(p,15));assertEquals(101,field(p,4));
        for(var row:(List<?>)field(group,6)) {var item=(Message)row;int id=(Integer)field(item,1),count=(Integer)field(item,2);
            assertEquals(count,player.inventory.grants.get(id)-before.getOrDefault(id,0));}
        var granted=new HashMap<>(player.inventory.grants);assertNotEquals(0,field(claim(A,false),4));assertEquals(granted,player.inventory.grants);
    }
    @Test void theOtherNativeClaimModeStillTargetsOnlyTheSelectedDispatch()throws Exception {
        finished(A,101);finished(B,102);
        var rsp=claim(A,true);assertEquals(0,field(rsp,4));assertFalse(player.getExpeditionInfo().containsKey(A));
        assertTrue(player.getExpeditionInfo().containsKey(B));assertEquals(1,((List<?>)field(rsp,15)).size());
    }
    @Test void fullBagDoesNotConsumeAFinishedDispatch()throws Exception {
        player.inventory.createInventoryTab(ItemType.ITEM_MATERIAL,new MaterialInventoryTab(0));finished(A,101);
        assertNotEquals(0,field(claim(A,false),4));assertTrue(player.getExpeditionInfo().containsKey(A));assertTrue(player.inventory.grants.isEmpty());
    }
    @Test void callbackRemovesTheSelectedDispatchWithoutGivingRewards()throws Exception {
        start(param(A,101,4));var req=message("IABMLJJOOJF");req.addRepeatedField(req.getDescriptorForType().findFieldByNumber(7),A);
        send(24566,req.build());var rsp=last(26142,"PAAMDFBBDIF");assertEquals(0,field(rsp,12));
        assertTrue(player.getExpeditionInfo().isEmpty());assertTrue(player.inventory.grants.isEmpty());assertTrue(((List<?>)field(rsp,15)).isEmpty());
    }
}
