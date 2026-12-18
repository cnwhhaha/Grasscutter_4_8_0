package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.combine.CombineManger;
import emu.grasscutter.game.home.FurnitureMakeSlotItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.systems.InventorySystem;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ItemParamOuterClass.ItemParam;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.*;
import sun.misc.Unsafe;

/**
 * Runs real native CMDID dispatch and handlers while replacing only persistence/business services.
 */
class CmdidRoutingV78Test {
    private static Unsafe memory;
    private static final long TARGET = 0x1234567800000059L;
    private static final long FOOD = 0x2345678900000010L;
    private GameSession session;
    private GameServerPacketHandler router;
    private TestInventory inventory;
    private TestCombine combine;
    private List<BasePacket> sent;

    public static class TestInventory extends InventorySystem {
        String action;
        long target;
        List<Long> food;
        List<ItemParam> ores;

        TestInventory() {
            super(null);
        }

        @Override
        public void upgradeWeapon(Player player, long target, List<Long> food, List<ItemParam> ores) {
            action = "upgrade";
            this.target = target;
            this.food = food;
            this.ores = ores;
        }

        @Override
        public List<ItemParam> calcWeaponUpgradeReturnItems(
                Player player, long target, List<Long> food, List<ItemParam> ores) {
            action = "preview";
            this.target = target;
            this.food = food;
            this.ores = ores;
            return List.of(ItemParam.newBuilder().setItemId(104013).setCount(2).build());
        }

        @Override
        public void promoteWeapon(Player player, long target) {
            action = "promote";
            this.target = target;
        }
    }

    public static class TestCombine extends CombineManger {
        int config, count;
        List<Long> guids;

        TestCombine() {
            super(null);
        }

        @Override
        public synchronized void decomposeReliquaries(
                Player player, int config, int count, List<Long> guids) {
            this.config = config;
            this.count = count;
            this.guids = guids;
        }
    }

    public static class TestPlayer extends Player {
        List<BasePacket> sent;

        @Override
        public void sendPacket(BasePacket packet) {
            sent.add(packet);
        }
    }

    /** Same protocol identity, with an observable body instead of creating a persistent avatar. */
    @Opcodes(PacketOpcodes.SetPlayerBornDataReq)
    public static class HandlerSetPlayerBornDataReq extends PacketHandler {
        static int calls;

        @Override
        public void handle(GameSession session, byte[] header, byte[] payload) {
            calls++;
        }
    }

    private static void set(Object target, Class<?> owner, String name, Object value)
            throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @BeforeAll
    static void initialize() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        memory = (Unsafe) field.get(null);
    }

    @BeforeEach
    void setup() throws Exception {
        var server = (GameServer) memory.allocateInstance(GameServer.class);
        inventory = new TestInventory();
        combine = new TestCombine();
        set(server, GameServer.class, "inventorySystem", inventory);
        set(server, GameServer.class, "combineSystem", combine);
        router = (GameServerPacketHandler) memory.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        for (var cls :
                List.of(
                        HandlerWeaponUpgradeReq.class,
                        HandlerWeaponPromoteReq.class,
                        HandlerCalcWeaponUpgradeReturnItemsReq.class,
                        HandlerReliquaryDecomposeReq.class,
                        HandlerGetActivityShopSheetInfoReq.class,
                        HandlerSetPlayerBornDataReq.class)) router.registerPacketHandler(cls);
        sent = new ArrayList<>();
        var player = (TestPlayer) memory.allocateInstance(TestPlayer.class);
        player.sent = sent;
        session =
                new GameSession(server) {
                    @Override
                    public void send(BasePacket packet) {
                        sent.add(packet);
                    }
                };
        session.setPlayer(player);
        session.setState(GameSession.SessionState.ACTIVE);
        HandlerSetPlayerBornDataReq.calls = 0;
    }

    private interface Writer {
        void write(CodedOutputStream out) throws Exception;
    }

    private static byte[] bytes(Writer writer) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = CodedOutputStream.newInstance(bytes);
        writer.write(out);
        out.flush();
        return bytes.toByteArray();
    }

    private void request(int opcode, byte[] payload) {
        router.handle(session, opcode, new byte[0], payload);
    }

    @Test
    void nativeWeaponUpgradeReachesRealHandlerWithFullGuidsAndMaterials() throws Exception {
        byte[] item =
                bytes(
                        out -> {
                            out.writeUInt32(1, 104013);
                            out.writeUInt32(2, 17);
                        });
        request(
                25241,
                bytes(
                        out -> {
                            out.writeUInt64(1, FOOD);
                            out.writeUInt64(2, TARGET);
                            out.writeByteArray(7, item);
                        }));
        assertEquals("upgrade", inventory.action);
        assertEquals(TARGET, inventory.target);
        assertEquals(List.of(FOOD), inventory.food);
        assertEquals(104013, inventory.ores.get(0).getItemId());
        assertEquals(17, inventory.ores.get(0).getCount());
    }

    @Test
    void previewUsesDistinctOpcodeAndReturnsNativeReply() throws Exception {
        request(
                963,
                bytes(
                        out -> {
                            out.writeUInt64(1, TARGET);
                            out.writeUInt64(4, FOOD);
                        }));
        assertEquals("preview", inventory.action);
        assertEquals(TARGET, inventory.target);
        assertEquals(List.of(FOOD), inventory.food);
        assertEquals(1, sent.size());
        var reply = Protocol48.outbound(sent.get(0));
        assertNotNull(reply);
        assertEquals(2742, reply.getOpcode());
        assertEquals(
                TARGET, UnknownFieldSet.parseFrom(reply.getData()).getField(7).getVarintList().get(0));
    }

    @Test
    void weaponPromotionUsesNativeTargetGuid() throws Exception {
        request(26311, bytes(out -> out.writeUInt64(8, TARGET)));
        assertEquals("promote", inventory.action);
        assertEquals(TARGET, inventory.target);
    }

    @Test
    void reliquaryConversionKeepsRequestedCount() throws Exception {
        request(
                8306,
                bytes(
                        out -> {
                            out.writeUInt32(5, 7);
                            out.writeUInt64(7, TARGET);
                            out.writeUInt32(12, 3);
                        }));
        assertEquals(7, combine.count);
        assertEquals(3, combine.config);
        assertEquals(List.of(TARGET), combine.guids);
    }

    @Test
    void closedActivityShopSendsAnErrorReplyWithTheRequestedShopType() throws Exception {
        request(7143, bytes(out -> out.writeUInt32(5, 987654)));
        assertEquals(1, sent.size());
        var reply = Protocol48.outbound(sent.get(0));
        assertNotNull(reply);
        assertEquals(5229, reply.getOpcode());
        assertTrue(UnknownFieldSet.parseFrom(reply.getData()).asMap().size() >= 2);
    }

    @Test
    void characterSelectionChecksTheResolvedRequestIdentity() {
        session.setState(GameSession.SessionState.PICKING_CHARACTER);
        request(21448, new byte[0]);
        assertEquals(1, HandlerSetPlayerBornDataReq.calls);
    }

    @Test
    void characterCreationCannotBeRepeatedFromAnActiveSession() {
        request(21448, new byte[0]);
        assertEquals(0, HandlerSetPlayerBornDataReq.calls);
    }

    @Test
    void realFurnitureSlotUsesActualCompiledJavaTags() throws Exception {
        var slot =
                FurnitureMakeSlotItem.of()
                        .index(2)
                        .avatarId(10000089)
                        .makeId(363315)
                        .beginTime(123456)
                        .durTime(7200)
                        .build();
        var nativeSlot =
                UnknownFieldSet.parseFrom(
                        Protocol48.outbound("FurnitureMakeData", slot.toProto().toByteArray()));
        assertEquals(10000089L, nativeSlot.getField(2).getVarintList().get(0));
        assertEquals(2L, nativeSlot.getField(8).getVarintList().get(0));
        assertEquals(123456, nativeSlot.getField(9).getFixed32List().get(0));
        assertEquals(363315L, nativeSlot.getField(13).getVarintList().get(0));
        assertEquals(7200L, nativeSlot.getField(10).getVarintList().get(0));
    }
}
