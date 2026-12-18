package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.WearEquipRspOuterClass.WearEquipRsp;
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

class EquipmentProtocolTest {
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Unsafe MEMORY;
    private static final long AVATAR_GUID = 0x1234567800000021L;
    private static final long EQUIP_GUID = 0x7abc123400000099L;

    static {
        try (var input = EquipmentProtocolTest.class.getResourceAsStream("/protocol48/equipment-4.8.pb")) {
            // Original client descriptors, extracted independently of the runtime mapping.
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    public static class EquipmentPlayer extends Player {
        Inventory inventory;
        AvatarStorage avatars;
        List<BasePacket> packets;
        @Override public Inventory getInventory() { return inventory; }
        @Override public AvatarStorage getAvatars() { return avatars; }
        @Override public boolean hasSentLoginPackets() { return true; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
    }

    public static class EquipmentSession extends GameSession {
        EquipmentPlayer player;
        EquipmentSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    private static class EquipmentAvatars extends AvatarStorage {
        EquipmentAvatars(Player player) { super(player); }
        @Override public Avatar getAvatarByGuid(long guid) {
            return getAvatars().values().stream().filter(a -> a.getGuid() == guid).findFirst().orElse(null);
        }
    }

    private static class EquipmentAvatar extends Avatar {
        final EquipmentPlayer player;
        final int avatarId;
        final long guid;
        int recalculations;
        EquipmentAvatar(EquipmentPlayer player, int avatarId, long guid) {
            super();
            this.player = player;
            this.avatarId = avatarId;
            this.guid = guid;
        }
        @Override public Player getPlayer() { return player; }
        @Override public int getAvatarId() { return avatarId; }
        @Override public long getGuid() { return guid; }
        @Override public void recalcStats() { recalculations++; }
    }

    private static class EquipmentItem extends GameItem {
        final long guid;
        int saves;
        EquipmentItem(int itemId, int slot, long guid) {
            this.guid = guid;
            var type = EquipType.getTypeByValue(slot);
            setItemId(itemId);
            setItemData(new Gson().fromJson("{\"id\":" + itemId + ",\"equipType\":\"" + type.name()
                    + "\",\"gadgetId\":50011101}", ItemData.class));
            setLevel(slot == 6 ? 90 : 20);
        }
        @Override public long getGuid() { return guid; }
        @Override public List<Integer> getAffixes() { return List.of(); }
        @Override public void save() { saves++; }
    }

    private EquipmentPlayer player;
    private EquipmentAvatar avatar;
    private EquipmentSession session;
    private GameServerPacketHandler handler;

    @BeforeEach void setup() throws Exception {
        // Use real inventory/equip/unequip methods, with no database writes, sockets or stat resources.
        player = (EquipmentPlayer) MEMORY.allocateInstance(EquipmentPlayer.class);
        player.packets = new ArrayList<>();
        player.inventory = new Inventory(player);
        player.avatars = new EquipmentAvatars(player);
        avatar = avatar(10000002, AVATAR_GUID);
        session = (EquipmentSession) MEMORY.allocateInstance(EquipmentSession.class);
        session.player = player;
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var field = GameServerPacketHandler.class.getDeclaredField("handlers");
        field.setAccessible(true);
        field.set(handler, new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerWearEquipReq.class);
        handler.registerPacketHandler(HandlerTakeoffEquipReq.class);
    }

    private EquipmentAvatar avatar(int id, long guid) {
        var result = new EquipmentAvatar(player, id, guid);
        player.avatars.getAvatars().put(id, result);
        return result;
    }

    private EquipmentItem item(int slot, long guid) {
        var result = new EquipmentItem(slot == 6 ? 11101 : 75340 + slot, slot, guid);
        player.inventory.getItems().put(guid, result);
        return result;
    }

    private static DynamicMessage message(String raw, Object... fields) {
        var descriptor = NATIVE.findMessageTypeByName(raw);
        var builder = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2)
            builder.setField(descriptor.findFieldByNumber((Integer) fields[i]), fields[i + 1]);
        return builder.build();
    }

    private static Object field(Message message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private static DynamicMessage outbound(BasePacket packet, int opcode, String raw) throws Exception {
        var converted = Protocol48.outbound(packet);
        assertNotNull(converted);
        assertEquals(opcode, converted.getOpcode());
        var result = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), converted.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    private void wear(EquipmentAvatar target, EquipmentItem item) {
        assertEquals(9416, Protocol48.opcode("WearEquipReq"));
        handler.handle(session, 9416, new byte[0], message("JBNADPNKIKI",
                6, target.getGuid(), 9, item.getGuid()).toByteArray());
    }

    private void assertChange(EquipmentAvatar target, EquipmentItem item) throws Exception {
        var packet = player.packets.stream().filter(PacketAvatarEquipChangeNotify.class::isInstance)
                .map(PacketAvatarEquipChangeNotify.class::cast)
                .filter(p -> {
                    try {
                        var value = outbound(p, 9523, "JJIILAMBLEF");
                        return field(value, 6).equals(target.getGuid()) && field(value, 10).equals(item.getGuid());
                    } catch (Exception exception) {
                        throw new AssertionError(exception);
                    }
                }).findFirst().orElseThrow();
        var value = outbound(packet, 9523, "JJIILAMBLEF");
        assertEquals(item.getEquipSlot(), field(value, 12));
        assertEquals(item.getItemId(), field(value, 9));
        var detail = (Message) field(value, item.getEquipSlot() == 6 ? 14 : 4);
        assertEquals(item.getGuid(), field(detail, item.getEquipSlot() == 6 ? 4 : 2));
        assertEquals(item.getLevel(), field(detail, item.getEquipSlot() == 6 ? 5 : 3));
    }

    private void assertWearReply(EquipmentAvatar target, EquipmentItem item) throws Exception {
        var packet = player.packets.stream().filter(PacketWearEquipRsp.class::isInstance).findFirst().orElseThrow();
        var reply = outbound(packet, 8031, "PFFJPLPDKDK");
        assertEquals(target.getGuid(), field(reply, 13));
        assertEquals(item.getGuid(), field(reply, 5));
        assertEquals(0, field(reply, 8));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5, 6})
    void replacingWeaponAndEachArtifactSlotReachesInventory(int slot) throws Exception {
        var previous = item(slot, EQUIP_GUID - 1);
        assertTrue(avatar.equipItem(previous, false));
        player.packets.clear();
        var replacement = item(slot, EQUIP_GUID);
        wear(avatar, replacement);
        assertSame(replacement, avatar.getEquips().get(slot));
        assertEquals(0, previous.getEquipCharacter());
        assertEquals(avatar.getAvatarId(), replacement.getEquipCharacter());
        assertTrue(previous.saves >= 2);
        assertTrue(replacement.saves >= 1);
        assertEquals(1, avatar.recalculations);
        assertChange(avatar, replacement);
        assertWearReply(avatar, replacement);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5, 6})
    void equipmentAlreadyWornByAnotherCharacterIsSwapped(int slot) throws Exception {
        var other = avatar(10000003, AVATAR_GUID + 1);
        var previous = item(slot, EQUIP_GUID - 1);
        var replacement = item(slot, EQUIP_GUID);
        assertTrue(avatar.equipItem(previous, false));
        assertTrue(other.equipItem(replacement, false));
        player.packets.clear();
        wear(avatar, replacement);
        assertSame(replacement, avatar.getEquips().get(slot));
        assertSame(previous, other.getEquips().get(slot));
        assertEquals(avatar.getAvatarId(), replacement.getEquipCharacter());
        assertEquals(other.getAvatarId(), previous.getEquipCharacter());
        assertTrue(avatar.recalculations > 0);
        assertTrue(other.recalculations > 0);
        assertChange(avatar, replacement);
        assertChange(other, previous);
        assertWearReply(avatar, replacement);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void takingOffEachArtifactSlotUpdatesInventoryAndClient(int slot) throws Exception {
        var equipment = item(slot, EQUIP_GUID);
        assertTrue(avatar.equipItem(equipment, false));
        player.packets.clear();
        assertEquals(26696, Protocol48.opcode("TakeoffEquipReq"));
        handler.handle(session, 26696, new byte[0], message("HBIJDJOIBCA",
                12, avatar.getGuid(), 14, slot).toByteArray());
        assertNull(avatar.getEquips().get(slot));
        assertEquals(0, equipment.getEquipCharacter());
        assertTrue(equipment.saves >= 2);
        var change = outbound(player.packets.stream().filter(PacketAvatarEquipChangeNotify.class::isInstance)
                .findFirst().orElseThrow(), 9523, "JJIILAMBLEF");
        assertEquals(avatar.getGuid(), field(change, 6));
        assertEquals(slot, field(change, 12));
        assertEquals(0L, field(change, 10));
        var reply = outbound(player.packets.stream().filter(PacketTakeoffEquipRsp.class::isInstance)
                .findFirst().orElseThrow(), 28374, "EABCHGLEMCB");
        assertEquals(avatar.getGuid(), field(reply, 10));
        assertEquals(slot, field(reply, 7));
        assertEquals(0, field(reply, 14));
    }

    @Test void failedReplyPreservesBothGuidsAndErrorCode() throws Exception {
        var reply = WearEquipRsp.newBuilder().setAvatarGuid(AVATAR_GUID).setEquipGuid(EQUIP_GUID)
                .setRetcode(601).build();
        var raw = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("PFFJPLPDKDK"),
                Protocol48.outbound("WearEquipRsp", reply.toByteArray()));
        assertEquals(AVATAR_GUID, field(raw, 13));
        assertEquals(EQUIP_GUID, field(raw, 5));
        assertEquals(601, field(raw, 8));
        assertEquals(reply, WearEquipRsp.parseFrom(Protocol48.inbound("WearEquipRsp", raw.toByteArray())));
    }
}
