package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerChangeWidgetBackgroundActiveStateReq;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import sun.misc.Unsafe;

class WidgetBackgroundProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Unsafe MEMORY;
    static {
        try (var input = WidgetBackgroundProtocolTest.class.getResourceAsStream("/protocol48/widget-background-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    private static class SavedState { Set<Integer> backgroundActiveWidgetList; }

    public static class TestPlayer extends Player {
        Set<Integer> active;
        Inventory inventory;
        List<BasePacket> packets;
        String saved;
        int saves;
        @Override public Set<Integer> getBackgroundActiveWidgetList() { return active; }
        @Override public Inventory getInventory() { return inventory; }
        @Override public void sendPacket(BasePacket packet) {
            if (packet instanceof PacketAllWidgetBackgroundActiveStateNotify) {
                assertEquals(active, saved == null ? Set.of()
                        : JSON.fromJson(saved, SavedState.class).backgroundActiveWidgetList,
                        "Save a changed activation before notifying the client");
            }
            packets.add(packet);
        }
        @Override public void save() {
            var state = new SavedState();
            state.backgroundActiveWidgetList = new HashSet<>(active);
            saved = JSON.toJson(state);
            saves++;
        }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    private TestPlayer player;
    private TestSession session;
    private GameServerPacketHandler router;

    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.active = new HashSet<>();
        player.packets = new ArrayList<>();
        player.inventory = new Inventory(player);
        var lens = new GameItem();
        lens.setItemId(220093);
        lens.setCount(1);
        player.inventory.getItems().put(1, lens);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var field = GameServerPacketHandler.class.getDeclaredField("handlers");
        field.setAccessible(true);
        field.set(router, new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerChangeWidgetBackgroundActiveStateReq.class);
    }

    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }

    private static DynamicMessage wire(BasePacket packet, int cmd, String name) throws Exception {
        var converted = Protocol48.outbound(packet);
        assertNotNull(converted);
        assertEquals(cmd, converted.getOpcode());
        var parsed = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(name), converted.getData());
        assertTrue(parsed.getUnknownFields().asMap().isEmpty());
        return parsed;
    }

    private void request(int materialId, boolean active) {
        assertEquals(4806, Protocol48.opcode("ChangeWidgetBackgroundActiveStateReq"));
        var type = NATIVE.findMessageTypeByName("NHCPKKOJBDE");
        var message = DynamicMessage.newBuilder(type)
                .setField(type.findFieldByNumber(7), materialId)
                .setField(type.findFieldByNumber(8), active).build();
        router.handle(session, 4806, new byte[0], message.toByteArray());
    }

    private void expectReply(int id, Retcode code) throws Exception {
        var packet = player.packets.get(player.packets.size() - 1);
        var reply = wire(packet, 4328, "LIKOCJKLALA");
        assertEquals(id, field(reply, 14));
        assertEquals(code.getNumber(), field(reply, 7));
    }

    @Test void theFishingLineStabilizerCanBeEnabledAndDisabledIndependentlyOfTheLens() throws Exception {
        var item = new GameItem(); item.setItemId(220065); item.setCount(1);
        player.inventory.getItems().put(2, item);
        request(220065, true);
        assertEquals(Set.of(220065), player.active);
        expectReply(220065, Retcode.RET_SUCC);
        request(220093, true);
        assertEquals(Set.of(220065,220093), player.active);
        player.packets.clear(); request(220065, false);
        assertEquals(Set.of(220093), player.active);
        expectReply(220065, Retcode.RET_SUCC);
        assertEquals(1, item.getCount());
        assertEquals(3, player.saves);
    }

    @Test void aMissingStabilizerReturnsMissingItemInsteadOfInvalidGadget() throws Exception {
        request(220065, true);
        assertTrue(player.active.isEmpty());
        expectReply(220065, Retcode.RET_ITEM_NOT_EXIST);
        assertEquals(0, player.saves);
    }

    @Test void theStabilizerCanBeTurnedOffAfterTheInventoryItemWasRemoved() throws Exception {
        player.active.add(220065); request(220065, false);
        assertTrue(player.active.isEmpty());
        expectReply(220065, Retcode.RET_SUCC);
    }

    @Test void loginRestoresTheSavedStabilizerWithoutMovingTheQuickUseSlot() throws Exception {
        player.active.add(220065); player.setWidgetId(220008);
        var login=wire(new PacketAllWidgetDataNotify(player),24640,"JNMPOGLGNAD");
        assertEquals(List.of(220065),field(login,9));
        assertEquals(220008,player.getWidgetId());
    }

    @Test void enablingTheLensSavesAndSynchronizesBeforeSuccess() throws Exception {
        player.setWidgetId(220008);
        request(220093, true);
        assertEquals(Set.of(220093), player.active);
        assertEquals(Set.of(220093), JSON.fromJson(player.saved, SavedState.class).backgroundActiveWidgetList);
        assertEquals(1, player.saves);
        assertEquals(2, player.packets.size());
        var state = wire(player.packets.get(0), 21926, "AMBMNNBEDJM");
        assertEquals(List.of(220093), field(state, 15));
        expectReply(220093, Retcode.RET_SUCC);
        assertEquals(1, player.inventory.getFirstItem(220093).getCount());
        assertEquals(220008, player.getWidgetId());
    }

    @Test void disablingTheLensPersistsAndClearsTheClientState() throws Exception {
        request(220093, true);
        player.packets.clear();
        request(220093, false);
        assertTrue(player.active.isEmpty());
        assertTrue(JSON.fromJson(player.saved, SavedState.class).backgroundActiveWidgetList.isEmpty());
        assertEquals(2, player.saves);
        assertEquals(List.of(), field(wire(player.packets.get(0), 21926, "AMBMNNBEDJM"), 15));
        expectReply(220093, Retcode.RET_SUCC);
        assertEquals(1, player.inventory.getFirstItem(220093).getCount());
    }

    @Test void repeatedEnablingDoesNotDuplicateOrConsumeTheLens() throws Exception {
        request(220093, true);
        request(220093, true);
        assertEquals(1, player.saves);
        assertEquals(Set.of(220093), player.active);
        assertEquals(1, player.inventory.getFirstItem(220093).getCount());
        expectReply(220093, Retcode.RET_SUCC);
    }

    @Test void disablingAnAlreadyInactiveLensStillRepliesWithoutSaving() throws Exception {
        request(220093, false);
        assertTrue(player.active.isEmpty());
        assertEquals(0, player.saves);
        assertEquals(2, player.packets.size());
        expectReply(220093, Retcode.RET_SUCC);
    }

    @Test void missingLensReceivesAnErrorAndCannotBecomeActive() throws Exception {
        player.inventory.getItems().clear();
        request(220093, true);
        assertTrue(player.active.isEmpty());
        assertEquals(0, player.saves);
        assertEquals(1, player.packets.size());
        expectReply(220093, Retcode.RET_ITEM_NOT_EXIST);
    }

    @Test void anActiveLensCanBeDisabledAfterTheItemWasRemoved() throws Exception {
        player.active.add(220093);
        player.inventory.getItems().clear();
        request(220093, false);
        assertTrue(player.active.isEmpty());
        expectReply(220093, Retcode.RET_SUCC);
    }

    @ParameterizedTest @ValueSource(ints = {0, 202, 220008, 220026, 2147483647})
    void otherMaterialsCannotBeMarkedAsTheLens(int id) throws Exception {
        request(id, true);
        assertTrue(player.active.isEmpty());
        assertEquals(0, player.saves);
        assertEquals(1, player.packets.size());
        expectReply(id, Retcode.RET_INVALID_WIDGET_MATERIAL_ID);
    }

    @Test void replyCarriesTheNativeCommandAndMaterialId() throws Exception {
        var reply = wire(new PacketChangeWidgetBackgroundActiveStateRsp(220093, Retcode.RET_SUCC),
                4328, "LIKOCJKLALA");
        assertEquals(220093, field(reply, 14));
        assertEquals(0, field(reply, 7));
    }

    @Test void loginRestoresTheBackgroundLensAlongsideTheQuickUseSlot() throws Exception {
        player.active.add(220093);
        player.setWidgetId(220008);
        var login = wire(new PacketAllWidgetDataNotify(player), 24640, "JNMPOGLGNAD");
        assertEquals(List.of(220093), field(login, 9));
        var slots = (List<?>) field(login, 10);
        assertEquals(1, slots.size()); // No empty attachment slot is sent on login.
        assertEquals(220008, field((Message) slots.get(0), 8));
    }

    @Test void reconnectUsesTheSavedActivationAndDeactivationState() throws Exception {
        request(220093, true);
        player.active = JSON.fromJson(player.saved, SavedState.class).backgroundActiveWidgetList;
        var login = wire(new PacketAllWidgetDataNotify(player), 24640, "JNMPOGLGNAD");
        assertEquals(List.of(220093), field(login, 9));
        request(220093, false);
        player.active = JSON.fromJson(player.saved, SavedState.class).backgroundActiveWidgetList;
        assertEquals(List.of(), field(wire(new PacketAllWidgetDataNotify(player), 24640, "JNMPOGLGNAD"), 9));
    }

    @Test void oldAccountsWithoutTheNewFieldStartWithNoActiveBackgroundWidgets() throws Exception {
        var oldAccount = (Player) MEMORY.allocateInstance(Player.class);
        assertNotNull(oldAccount.getBackgroundActiveWidgetList());
        assertTrue(oldAccount.getBackgroundActiveWidgetList().isEmpty());
        var field = Player.class.getDeclaredField("backgroundActiveWidgetList");
        assertFalse(field.isAnnotationPresent(dev.morphia.annotations.Transient.class));
        assertFalse(java.lang.reflect.Modifier.isTransient(field.getModifiers()));
    }
}
