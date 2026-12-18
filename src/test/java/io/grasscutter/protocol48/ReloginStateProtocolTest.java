package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import com.mongodb.client.*;
import dev.morphia.Morphia;
import dev.morphia.annotations.Entity;
import dev.morphia.mapping.Mapper;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.battlepass.BattlePassManager;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.player.TeamManager;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import sun.misc.Unsafe;

/** Native request -> saved BSON -> native login/query, without a live game or database. */
class ReloginStateProtocolTest {
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static MongoClient client;
    private static Mapper mapper;

    static {
        try (var input =
                ReloginStateProtocolTest.class.getResourceAsStream("/protocol48/relogin-state-4.8.pb")) {
            NATIVE =
                    Descriptors.FileDescriptor.buildFrom(
                            DescriptorProtos.FileDescriptorProto.parseFrom(input),
                            new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    @Entity(value = "players", useDiscriminator = false)
    public static class TestPlayer extends Player {
        transient Inventory items;
        transient List<BasePacket> packets;
        transient Document saved;
        transient int saves;
        transient BattlePassManager pass;

        @Override
        public Inventory getInventory() {
            return items;
        }

        @Override
        public BattlePassManager getBattlePassManager() {
            return pass;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public void save() {
            saved = mapper.toDocument(this);
            saves++;
        }
    }

    @Entity(value = "battlepass", useDiscriminator = false)
    public static class TestPass extends BattlePassManager {
        transient Document saved;
        transient int saves;

        @Override
        public void save() {
            saved = mapper.toDocument(this);
            saves++;
        }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;

        TestSession() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public SessionState getState() {
            return SessionState.ACTIVE;
        }

        @Override
        public void send(BasePacket packet) {
            player.sendPacket(packet);
        }
    }

    private TestPlayer player;
    private TestSession session;
    private GameServerPacketHandler router;

    @BeforeAll
    static void setupMapper() {
        client =
                MongoClients.create(
                        "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100");
        mapper = Morphia.createDatastore(client, "relogin_state_test").getMapper();
        mapper.map(TestPlayer.class, Player.class, TestPass.class, BattlePassManager.class);
    }

    @AfterAll
    static void closeMapper() {
        client.close();
    }

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.setUid(3333);
        // A valid player record includes its team manager; Player's PostLoad
        // reconnects it even though these tests do not load avatars or a scene.
        var team = Player.class.getDeclaredField("teamManager");
        team.setAccessible(true);
        team.set(player, new TeamManager(player));
        player.items = new Inventory(player);
        player.packets = new ArrayList<>();
        player.pass = new TestPass();
        player.pass.setPlayer(player);
        for (int id : new int[] {220008, 220026, 220093, 220018}) {
            var item = new GameItem();
            item.setItemId(id);
            item.setCount(1);
            player.items.getItems().put(id, item);
        }
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var field = GameServerPacketHandler.class.getDeclaredField("handlers");
        field.setAccessible(true);
        field.set(router, new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerSetWidgetSlotReq.class);
        router.registerPacketHandler(HandlerGetWidgetSlotReq.class);
        router.registerPacketHandler(HandlerSetBattlePassViewedReq.class);
    }

    private static Object field(Message message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private static Message parse(String type, byte[] payload) throws Exception {
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(type), payload);
    }

    private void equip(int id, int op, int... tags) throws Exception {
        var type = NATIVE.findMessageTypeByName("AACHGMPHMJA");
        var request = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(7), id);
        var operation = type.findFieldByNumber(4);
        request.setField(operation, operation.getEnumType().findValueByNumberCreatingIfUnknown(op));
        var slot = type.findFieldByNumber(14);
        for (int tag : tags)
            request.addRepeatedField(slot, slot.getEnumType().findValueByNumberCreatingIfUnknown(tag));
        router.handle(session, 25570, new byte[0], request.build().toByteArray());
    }

    private Message reply() throws Exception {
        var packet = Protocol48.outbound(player.packets.get(player.packets.size() - 1));
        assertNotNull(packet);
        assertEquals(6363, packet.getOpcode());
        return parse("PKCDDFODNHA", packet.getData());
    }

    private void view(int schedule) throws Exception {
        var type = NATIVE.findMessageTypeByName("IBIIIHDMDLH");
        router.handle(
                session,
                25825,
                new byte[0],
                DynamicMessage.newBuilder(type)
                        .setField(type.findFieldByNumber(14), schedule)
                        .build()
                        .toByteArray());
    }

    @Test
    void capturedEquipRequestWithOnlyMaterialIdEquipsSuccessfully() throws Exception {
        router.handle(session, 25570, new byte[0], HexFormat.of().parseHex("38f2b60d"));
        assertEquals(220018, player.getWidgetId());
        assertEquals(0, field(reply(), 9));
    }

    @Test
    void omittedDefaultSlotEquipsQuickUseAndReturnsSuccess() throws Exception {
        equip(220008, 0);
        assertEquals(220008, player.getWidgetId());
        assertEquals(0, field(reply(), 9));
        assertEquals(1, player.saves);
        assertEquals(220008, mapper.fromDocument(Player.class, player.saved).getWidgetId());
    }

    @Test
    void omittedDefaultSlotCanDetachWithoutAffectingAttachment() throws Exception {
        equip(220026, 0, 1);
        equip(220008, 0);
        equip(220008, 1);
        assertEquals(0, player.getWidgetId());
        assertEquals(220026, player.getAttachedWidgetId());
        assertEquals(0, field(reply(), 9));
    }

    @Test
    void bothWidgetSlotsSurviveBsonReloadAndLogin() throws Exception {
        equip(220008, 0, 0);
        equip(220026, 0, 1);
        assertEquals(2, player.saves);
        assertEquals(0, field(reply(), 9));
        var restored = mapper.fromDocument(Player.class, player.saved);
        assertEquals(220008, restored.getWidgetId());
        assertEquals(220026, restored.getAttachedWidgetId());
        var packet = Protocol48.outbound(new PacketAllWidgetDataNotify(restored));
        var login = parse("JNMPOGLGNAD", packet.getData());
        var slots = (List<?>) field(login, 10);
        assertEquals(2, slots.size());
        for (int i = 0; i < 2; i++) {
            var slot = (Message) slots.get(i);
            assertEquals(i, ((Descriptors.EnumValueDescriptor) field(slot, 10)).getNumber());
            assertEquals(i == 0 ? 220008 : 220026, field(slot, 8));
            assertEquals(true, field(slot, 3));
        }
    }

    @Test
    void queryingSlotsUsesTheSameEquipmentAsLogin() throws Exception {
        equip(220093, 0, 0);
        router.handle(session, 9592, new byte[0], new byte[0]);
        var packet = Protocol48.outbound(player.packets.get(player.packets.size() - 1));
        assertEquals(5530, packet.getOpcode());
        var slots = (List<?>) field(parse("GLOLMELLFDL", packet.getData()), 3);
        assertEquals(1, slots.size());
        assertEquals(220093, field((Message) slots.get(0), 8));
    }

    @Test
    void detachPersistsEmptyEquipmentAndEchoesOperation() throws Exception {
        equip(220008, 0, 0);
        equip(220008, 1, 0);
        assertEquals(2, player.saves);
        assertEquals(0, mapper.fromDocument(Player.class, player.saved).getWidgetId());
        assertEquals(1, ((Descriptors.EnumValueDescriptor) field(reply(), 2)).getNumber());
        assertTrue(player.getWidgetSlots().isEmpty());
    }

    @Test
    void staleDetachCannotUnequipTheReplacement() throws Exception {
        equip(220008, 0, 0);
        equip(220093, 0, 0);
        equip(220008, 1, 0);
        assertEquals(220093, player.getWidgetId());
        assertEquals(2, player.saves);
    }

    @Test
    void duplicateAttachmentDoesNotWriteAgainOrClearTheOtherSlot() throws Exception {
        equip(220026, 0, 1);
        equip(220008, 0, 0);
        equip(220008, 0, 0);
        assertEquals(2, player.saves);
        assertEquals(220026, player.getAttachedWidgetId());
    }

    @Test
    void unownedMaterialIsRejectedWithoutSaving() throws Exception {
        equip(999999, 0, 0);
        assertNotEquals(0, field(reply(), 9));
        assertEquals(0, player.getWidgetId());
        assertEquals(0, player.saves);
    }

    @Test
    void unknownSlotReceivesAnErrorWithoutChangingEquipment() throws Exception {
        equip(220008, 0, 99);
        assertNotEquals(0, field(reply(), 9));
        assertEquals(0, player.saves);
    }

    @Test
    void existingPlayerDocumentsKeepTheQuickSlotAndDefaultTheAttachment() {
        var restored =
                mapper.fromDocument(
                        Player.class,
                        new Document("_id", 3333)
                                .append("widgetId", 220093)
                                .append("teamManager", new Document()));
        assertEquals(220093, restored.getWidgetId());
        assertEquals(0, restored.getAttachedWidgetId());
    }

    @Test
    void introCompletionSurvivesBsonReloadAndNativeSchedule() throws Exception {
        view(BattlePassManager.CURRENT_SCHEDULE_ID);
        var pass = (TestPass) player.pass;
        assertEquals(1, pass.saves);
        var restored = mapper.fromDocument(BattlePassManager.class, pass.saved);
        var schedule =
                parse(
                        "BKENNADPJJH",
                        Protocol48.outbound("BattlePassSchedule", restored.getScheduleProto().toByteArray()));
        assertEquals(true, field(schedule, 5));
        assertEquals(BattlePassManager.CURRENT_SCHEDULE_ID, field(schedule, 15));
        var ack = Protocol48.outbound(player.packets.get(0));
        assertEquals(7684, ack.getOpcode());
        assertEquals(
                BattlePassManager.CURRENT_SCHEDULE_ID, field(parse("MDLNDDHIDBF", ack.getData()), 3));
        var fresh =
                parse(
                        "BKENNADPJJH",
                        Protocol48.outbound(
                                "BattlePassSchedule", new BattlePassManager().getScheduleProto().toByteArray()));
        assertEquals(false, field(fresh, 5));
    }

    @Test
    void duplicateIntroCompletionDoesNotWriteAgain() throws Exception {
        view(BattlePassManager.CURRENT_SCHEDULE_ID);
        view(BattlePassManager.CURRENT_SCHEDULE_ID);
        assertEquals(1, ((TestPass) player.pass).saves);
    }

    @Test
    void foreignScheduleDoesNotMarkTheCurrentPassViewed() throws Exception {
        view(2701);
        assertFalse(player.pass.isViewed());
        assertEquals(0, ((TestPass) player.pass).saves);
    }
}
