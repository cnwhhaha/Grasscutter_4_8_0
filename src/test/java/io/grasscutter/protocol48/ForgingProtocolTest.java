package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.data.excels.ForgeData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.managers.forging.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ForgeQueueDataOuterClass.ForgeQueueData;
import emu.grasscutter.net.proto.ForgeQueueManipulateTypeOuterClass.ForgeQueueManipulateType;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class ForgingProtocolTest {
    static final Unsafe MEMORY;
    static final Descriptors.FileDescriptor NATIVE;
    static {
        try (var in = ForgingProtocolTest.class.getResourceAsStream("/protocol48/forge-statue-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(in),
                    new Descriptors.FileDescriptor[0]);
            var f = Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); MEMORY = (Unsafe) f.get(null);
        } catch (Exception error) { throw new ExceptionInInitializerError(error); }
    }
    public static class TestInventory extends Inventory {
        boolean enough = true; int payments;
        TestInventory(Player p) { super(p); }
        @Override public synchronized boolean payItems(Iterable<ItemParamData> costs, int count, ActionReason reason) {
            payments++; return enough;
        }
    }
    public static class TestPlayer extends Player {
        ForgingManager forging; TestInventory inventory; List<BasePacket> packets;
        List<ActiveForgeData> active; Set<Integer> blueprints; int saves; int points;
        @Override public int getForgePoints() { return points; }
        @Override public boolean setForgePoints(int value) { points = value; return true; }
        @Override public int getLevel() { return 60; }
        @Override public ForgingManager getForgingManager() { return forging; }
        @Override public Inventory getInventory() { return inventory; }
        @Override public List<ActiveForgeData> getActiveForges() { return active; }
        @Override public Set<Integer> getUnlockedForgingBlueprints() { return blueprints; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() { saves++; }
    }
    public static class TestSession extends GameSession {
        TestPlayer player; TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }
    TestPlayer player; TestSession session; GameServerPacketHandler router; ForgeData previous;
    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.packets = new ArrayList<>(); player.active = new ArrayList<>(); player.blueprints = new HashSet<>();
        player.inventory = new TestInventory(player); player.forging = new ForgingManager(player);
        player.setForgePoints(300000);
        previous = GameData.getForgeDataMap().put(11001, new Gson().fromJson(
                "{\"id\":11001,\"forgeTime\":3,\"queueNum\":40,\"forgePoint\":400,\"scoinCost\":5,\"resultItemCount\":1,\"materialItems\":[{\"id\":101001,\"count\":2}]}", ForgeData.class));
        session = (TestSession) MEMORY.allocateInstance(TestSession.class); session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var f = GameServerPacketHandler.class.getDeclaredField("handlers"); f.setAccessible(true);
        f.set(router, new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerForgeStartReq.class);
        router.registerPacketHandler(HandlerForgeGetQueueDataReq.class);
        router.registerPacketHandler(HandlerForgeQueueManipulateReq.class);
    }
    @AfterEach void restore() {
        if (previous == null) GameData.getForgeDataMap().remove(11001); else GameData.getForgeDataMap().put(11001, previous);
    }
    static Object field(Message m, int tag) { return m.getField(m.getDescriptorForType().findFieldByNumber(tag)); }
    static DynamicMessage wire(BasePacket p, int cmd, String raw) throws Exception {
        var out = Protocol48.outbound(p); assertNotNull(out); assertEquals(cmd, out.getOpcode());
        var m = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), out.getData());
        assertTrue(m.getUnknownFields().asMap().isEmpty()); return m;
    }
    void start(int count) {
        var d = NATIVE.findMessageTypeByName("KLFLGKPGLDN");
        var m = DynamicMessage.newBuilder(d).setField(d.findFieldByNumber(5),11001)
                .setField(d.findFieldByNumber(12),count).setField(d.findFieldByNumber(14),10000016).build();
        router.handle(session,9733,new byte[0],m.toByteArray());
    }
    DynamicMessage startReply() throws Exception {
        return wire(player.packets.get(player.packets.size()-1),5347,"COPGDBNPDJP");
    }
    @Test void queueQueryActuallyRoutesAndReturnsFourAvailableQueues() throws Exception {
        router.handle(session,27463,new byte[0],new byte[0]);
        assertEquals(1,player.packets.size());
        var m=wire(player.packets.get(0),5819,"NCMMKMCFDHN"); assertEquals(4,field(m,13));
    }
    @Test void learnedRecipeIsSavedAndIncludedAtLogin() throws Exception {
        assertTrue(player.forging.unlockForgingBlueprint(11138)); assertEquals(1,player.saves);
        var learn=wire(player.packets.get(0),163,"NCCNGIOCKOB");
        assertEquals(11138,field(learn,13)); assertEquals(false,field(learn,3));
        assertFalse(player.forging.unlockForgingBlueprint(11138)); assertEquals(1,player.saves);
        player.forging.sendForgeDataNotify();
        var login=wire(player.packets.get(1),28167,"DHAIDMKNDGF");
        assertEquals(List.of(11138),field(login,2)); assertEquals(4,field(login,9));
    }
    @Test void allSevenQueueValuesAndRemovedIdsReachNativeClient() throws Exception {
        var q=ForgeQueueData.newBuilder().setQueueId(2).setForgeId(11001).setAvatarId(10000016)
                .setFinishCount(3).setUnfinishCount(7).setTotalFinishTimestamp(1800000100)
                .setNextFinishTimestamp(1800000080).build();
        var m=wire(new PacketForgeQueueDataNotify(Map.of(2,q),List.of(1)),28919,"CGOCGDKCBEJ");
        assertEquals(List.of(1),field(m,12));
        var entry=(Message)((List<?>)field(m,3)).get(0); var data=(Message)field(entry,2);
        assertEquals(2,field(entry,1));
        assertEquals(3,field(data,1)); assertEquals(1800000100,field(data,2));
        assertEquals(2,field(data,4)); assertEquals(10000016,field(data,5));
        assertEquals(7,field(data,6)); assertEquals(11001,field(data,9)); assertEquals(1800000080,field(data,11));
    }
    @Test void startingConsumesCostsOnceAndPublishesTheQueue() throws Exception {
        start(2); assertEquals(1,player.inventory.payments); assertEquals(299200,player.getForgePoints());
        assertEquals(1,player.active.size()); assertEquals(2,player.active.get(0).getCount());
        assertEquals(10000016,player.active.get(0).getAvatarId()); assertEquals(1,player.saves);
        assertEquals(0,field(startReply(),12));
        var notify=wire(player.packets.get(0),28919,"CGOCGDKCBEJ"); assertEquals(1,((List<?>)field(notify,3)).size());
    }
    @Test void insufficientMaterialsCannotCreateAFreeQueueOrConsumePoints() throws Exception {
        player.inventory.enough=false; start(2); assertTrue(player.active.isEmpty());
        assertEquals(300000,player.getForgePoints()); assertEquals(0,player.saves);
        assertEquals(Retcode.RET_ITEM_COUNT_NOT_ENOUGH.getNumber(),field(startReply(),12));
    }
    @ParameterizedTest @ValueSource(ints={0,-1,41,Integer.MAX_VALUE})
    void invalidQuantitiesCannotChargeTheInventory(int count) throws Exception {
        start(count); assertTrue(player.active.isEmpty()); assertEquals(0,player.inventory.payments);
        assertEquals(Retcode.RET_FAIL.getNumber(),field(startReply(),12));
    }
    @Test void queueLimitAndPointLimitReturnMappedErrors() throws Exception {
        player.setForgePoints(0); start(1);
        assertEquals(Retcode.RET_FORGE_POINT_NOT_ENOUGH.getNumber(),field(startReply(),12));
        for(int i=0;i<4;i++) player.active.add(new ActiveForgeData()); start(1);
        assertEquals(Retcode.RET_FORGE_QUEUE_FULL.getNumber(),field(startReply(),12));
        assertEquals(0,player.inventory.payments);
    }
    @Test void claimReplyUsesTheForgeSpecificItemIdAndCountLayout() throws Exception {
        var item=new GameItem(); item.setItemId(104011); item.setCount(7);
        var reply=wire(new PacketForgeQueueManipulateRsp(Retcode.RET_SUCC,
                ForgeQueueManipulateType.FORGE_QUEUE_MANIPULATE_TYPE_RECEIVE_OUTPUT,
                List.of(item),List.of(),List.of()),4254,"BJKKNKHEAPG");
        var received=(Message)((List<?>)field(reply,4)).get(0);
        assertEquals(104011,field(received,2)); assertEquals(7,field(received,1));
        assertEquals(List.of(),field(reply,5));
    }
    @Test void cancellingAnInvalidQueueReturnsAnErrorWithoutThrowing() throws Exception {
        var d=NATIVE.findMessageTypeByName("EKHEPNCGKKO");
        var m=DynamicMessage.newBuilder(d).setField(d.findFieldByNumber(1),5)
                .setField(d.findFieldByNumber(6),d.findFieldByNumber(6).getEnumType().findValueByNumber(1)).build();
        router.handle(session,819,new byte[0],m.toByteArray());
        var reply=wire(player.packets.get(0),4254,"BJKKNKHEAPG"); assertEquals(Retcode.RET_FAIL.getNumber(),field(reply,2));
    }
}
