package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.game.managers.SotSManager;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.GetSceneAreaReqOuterClass.GetSceneAreaReq;
import emu.grasscutter.net.proto.GetSceneAreaRspOuterClass.GetSceneAreaRsp;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameServerPacketHandler;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.HandlerGetSceneAreaReq;
import emu.grasscutter.server.packet.send.PacketGetSceneAreaRsp;
import emu.grasscutter.server.packet.send.PacketSceneAreaUnlockNotify;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import sun.misc.Unsafe;

class MapAreaProtocolTest {
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Unsafe MEMORY;
    static {
        try (var input = MapAreaProtocolTest.class.getResourceAsStream("/protocol48/map-area-4.8.pb")) {
            // Original client descriptors, independent of the server's conversion table.
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    public static class AreaPlayer extends Player {
        Map<Integer, Set<Integer>> areas;
        SotSManager statues;
        @Override public Set<Integer> getUnlockedSceneAreas(int scene) {
            return areas.computeIfAbsent(scene, ignored -> new LinkedHashSet<>());
        }
        @Override public SotSManager getSotsManager() { return statues; }
    }

    public static class AreaSession extends GameSession {
        AreaPlayer owner;
        List<BasePacket> replies;
        AreaSession() { super(null); }
        @Override public Player getPlayer() { return owner; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { replies.add(packet); }
    }

    private static AreaPlayer player() throws Exception {
        // No game server, sockets or player database are needed for map queries.
        var player = (AreaPlayer) MEMORY.allocateInstance(AreaPlayer.class);
        player.areas = new HashMap<>();
        player.setCityInfoData(new HashMap<>());
        player.statues = new SotSManager(player);
        return player;
    }

    private static Object field(Message message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private static DynamicMessage nativeMessage(String raw, byte[] bytes) throws Exception {
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), bytes);
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return message;
    }

    private static DynamicMessage outbound(BasePacket packet, int opcode, String raw) throws Exception {
        var result = Protocol48.outbound(packet);
        assertNotNull(result, "The game session must deliver the area notification");
        assertEquals(opcode, result.getOpcode());
        return nativeMessage(raw, result.getData());
    }

    @Test void capturedAreaQueryIsRegisteredAndAnsweredWithTheStoredSceneAreas() throws Exception {
        // Existing successful 4.8 session: CMD 26405, world owner 10002, scene 6.
        byte[] request = {0x40, (byte) 0x92, 0x4e, 0x68, 0x06};
        var nativeRequest = nativeMessage("MOJKNBDAIGL", request);
        assertEquals(10002, field(nativeRequest, 8));
        assertEquals(6, field(nativeRequest, 13));
        assertEquals(26405, Protocol48.opcode("GetSceneAreaReq"));

        // Exercise registration and the real inbound/handler/outbound path. An omitted
        // command rule used to prevent this handler from being registered at all.
        var handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var handlers = GameServerPacketHandler.class.getDeclaredField("handlers");
        handlers.setAccessible(true);
        handlers.set(handler, new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerGetSceneAreaReq.class);
        var session = (AreaSession) MEMORY.allocateInstance(AreaSession.class);
        session.owner = player();
        session.owner.getUnlockedSceneAreas(3).add(1);
        session.owner.getUnlockedSceneAreas(6).add(300);
        session.replies = new ArrayList<>();
        handler.handle(session, 26405, new byte[0], request);
        assertEquals(1, session.replies.size());
        var response = outbound(session.replies.get(0), 22550, "ANAGEOCEAFP");
        assertEquals(6, field(response, 7));
        assertEquals(List.of(300), field(response, 3));
        assertEquals(0, field(response, 10));
    }

    @ParameterizedTest
    @CsvSource({"3,47", "6,300", "100,702"})
    void differentMapsKeepTheirOwnSceneAndAreaIds(int scene, int area) throws Exception {
        var descriptor = NATIVE.findMessageTypeByName("MOJKNBDAIGL");
        var raw = DynamicMessage.newBuilder(descriptor)
                .setField(descriptor.findFieldByNumber(13), scene)
                .setField(descriptor.findFieldByNumber(8), 3333).build();
        var query = GetSceneAreaReq.parseFrom(Protocol48.inbound("GetSceneAreaReq", raw.toByteArray()));
        assertEquals(scene, query.getSceneId());
        assertEquals(3333, query.getBelongUid());
        var player = player();
        player.getUnlockedSceneAreas(scene).add(area);
        player.getUnlockedSceneAreas(scene + 1).add(999);
        var reply = outbound(new PacketGetSceneAreaRsp(player, query.getSceneId()), 22550, "ANAGEOCEAFP");
        assertEquals(scene, field(reply, 7));
        assertEquals(List.of(area), field(reply, 3));
    }

    @Test void fullMapReplyMatchesTheAreaLayoutOfTheSuccessfulReferenceSession() throws Exception {
        DynamicMessage reference;
        try (var input = getClass().getResourceAsStream("/protocol48/map-area-reference-3.bin")) {
            reference = nativeMessage("ANAGEOCEAFP", input.readAllBytes());
        }
        assertEquals(3, field(reference, 7));
        var areas = IntStream.rangeClosed(1, 1000).boxed().toList();
        assertEquals(areas, field(reference, 3));
        var player = player();
        player.getUnlockedSceneAreas(3).addAll(areas);
        var reply = outbound(new PacketGetSceneAreaRsp(player, 3), 22550, "ANAGEOCEAFP");
        assertEquals(field(reference, 3), field(reply, 3));
        var cities = (List<?>) field(reply, 12);
        assertEquals(5, cities.size());
        for (int i = 0; i < cities.size(); i++) {
            var city = (Message) cities.get(i);
            assertTrue(city.getUnknownFields().asMap().isEmpty());
            assertEquals(i + 1, field(city, 6));
            assertEquals(1, field(city, 5));
        }
    }

    @Test void aMapWithoutUnlockedAreasDoesNotGainOtherScenesOrFabricatedAreas() throws Exception {
        var player = player();
        player.getUnlockedSceneAreas(3).add(1);
        var reply = outbound(new PacketGetSceneAreaRsp(player, 100), 22550, "ANAGEOCEAFP");
        assertEquals(100, field(reply, 7));
        assertEquals(List.of(), field(reply, 3));
    }

    @Test void singleAreaUnlockReachesTheClientAreaUpdateHandler() throws Exception {
        var message = outbound(new PacketSceneAreaUnlockNotify(3, 47), 29794, "MKILCJAFFNE");
        assertEquals(3, field(message, 5));
        assertEquals(List.of(47), field(message, 4));
    }

    @Test void bulkAreaUnlockPreservesRegionsBeyondTheOriginalEightAreas() throws Exception {
        var areas = List.of(1, 12, 28, 47, 700, 701, 702);
        var message = outbound(new PacketSceneAreaUnlockNotify(100, areas), 29794, "MKILCJAFFNE");
        assertEquals(100, field(message, 5));
        assertEquals(areas, field(message, 4));
    }

    @Test void nativeUnpackedAreaListsAreAlsoAccepted() throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = CodedOutputStream.newInstance(bytes);
        out.writeUInt32(7, 3);
        out.writeUInt32(3, 1);
        out.writeUInt32(3, 47);
        out.flush();
        var reply = GetSceneAreaRsp.parseFrom(Protocol48.inbound("GetSceneAreaRsp", bytes.toByteArray()));
        assertEquals(3, reply.getSceneId());
        assertEquals(List.of(1, 47), reply.getAreaIdListList());
    }
}
