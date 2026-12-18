package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.CoopRequest;
import emu.grasscutter.game.friends.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.systems.MultiplayerSystem;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SocialProtocolV85Test {
    static final String SCHEMA = "ui-v86-4.8.pb";

    public static class MemoryPlayer extends SocialProtocolV83Test.TestPlayer {
        Int2ObjectMap<CoopRequest> requests;
        MemoryFriends realFriends;
        GameSession transport;

        @Override
        public void sendPacket(BasePacket packet) {
            if (transport == null) super.sendPacket(packet);
            else transport.send(packet);
        }

        @Override
        public Int2ObjectMap<CoopRequest> getCoopRequests() {
            return requests;
        }

        @Override
        public MemoryFriends getFriendsList() {
            return realFriends;
        }
    }

    // Only database I/O is substituted: Friendship.toProto and PlayerProfile.getPlayer stay real.
    static class StoredFriend extends Friendship {
        final MemoryPlayer owner;

        StoredFriend(MemoryPlayer owner, Player friend, Player asker) {
            super(owner, friend, asker);
            this.owner = owner;
        }

        @Override
        public void save() {
            if (!owner.realFriends.rows.contains(this)) owner.realFriends.rows.add(this);
        }

        @Override
        public void delete() {
            owner.realFriends.rows.remove(this);
        }
    }

    static class MemoryFriends extends SocialProtocolV83Test.MemoryFriends {
        final List<Friendship> rows = new ArrayList<>();

        MemoryFriends(Player player) {
            super(player);
        }

        @Override
        protected List<Friendship> getStoredFriendships() {
            return new ArrayList<>(rows);
        }

        @Override
        protected Friendship createFriendship(Player owner, Player friend, Player asker) {
            return new StoredFriend((MemoryPlayer) owner, friend, asker);
        }
    }

    public static class MemoryWorld extends World {
        MemoryWorld() {
            super((Player) null);
        }

        @Override
        public void addPlayer(Player player) {
            try {
                set(player, Player.class, "world", this);
                getPlayers().add(player);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    }

    GameServer server, previousServer;
    MemoryPlayer alice, bob;
    GameServerPacketHandler router;

    @BeforeAll
    static void initialize() {
        assertNotNull(Grasscutter.getConfig());
    }

    @BeforeEach
    void setup() throws Exception {
        previousServer = Grasscutter.getGameServer();
        server = allocate(GameServer.class);
        set(server, GameServer.class, "players", new ConcurrentHashMap<Integer, Player>());
        set(null, Grasscutter.class, "gameServer", server);
        set(server, GameServer.class, "multiplayerSystem", new MultiplayerSystem(server));
        // Exercise production handler discovery, including duplicate opcode detection.
        router = new GameServerPacketHandler(PacketHandler.class);
        alice = player(3333);
        bob = player(10002);
    }

    @AfterEach
    void restore() throws Exception {
        set(null, Grasscutter.class, "gameServer", previousServer);
    }

    MemoryPlayer player(int uid) throws Exception {
        var p = allocate(MemoryPlayer.class);
        p.uid = uid;
        p.online = true;
        p.server = server;
        p.setUid(uid);
        p.packets = new ArrayList<>();
        p.saves = new ArrayList<>();
        p.requests = new Int2ObjectOpenHashMap<>();
        p.realFriends = new MemoryFriends(p);
        p.session = allocate(SocialProtocolV83Test.TestSession.class);
        p.session.player = p;
        set(p, Player.class, "nickname", "Player " + uid);
        set(p, Player.class, "signature", "coop");
        set(p, Player.class, "headImage", 10000005);
        set(p, Player.class, "properties", new HashMap<Integer, Integer>(Map.of(10017, 2)));
        set(p, Player.class, "position", new Position(1, 2, 3));
        set(p, Player.class, "rotation", new Position());
        set(p, Player.class, "sceneTags", new HashMap<>());
        set(p, Player.class, "playerProfile", new PlayerProfile(p));
        var w = world(p, false);
        set(p, Player.class, "world", w);
        var scene = allocate(Scene.class);
        set(
                scene,
                Scene.class,
                "sceneData",
                new com.google.gson.Gson()
                        .fromJson("{\"id\":3}", emu.grasscutter.data.excels.scene.SceneData.class));
        set(p, Player.class, "scene", scene);
        server.registerPlayer(p);
        return p;
    }

    MemoryWorld world(Player host, boolean multiplayer) throws Exception {
        var w = allocate(MemoryWorld.class);
        set(w, World.class, "host", host);
        set(w, World.class, "players", new ArrayList<>(List.of(host)));
        set(w, World.class, "isMultiplayer", multiplayer);
        return w;
    }

    void request(MemoryPlayer p, int cmd, String raw, int... values) throws Exception {
        router.handle(p.session, cmd, new byte[0], message(SCHEMA, raw, values).build().toByteArray());
    }

    Message reply(MemoryPlayer p, Class<?> type, int cmd, String raw) throws Exception {
        var packet = p.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(cmd, wire.getOpcode());
        var msg = parse(SCHEMA, raw, wire.getData());
        assertTrue(msg.getUnknownFields().asMap().isEmpty());
        return msg;
    }

    @Test
    void realFriendProfileSerializationReachesTheReceiver() throws Exception {
        request(alice, 24612, "GBPHMJKGJPM", 2, bob.uid);
        var notify = reply(bob, PacketAskAddFriendNotify.class, 7170, "LIACGHONIFP");
        var brief = (Message) field(notify, 8);
        assertEquals(alice.uid, field(notify, 10));
        assertEquals(alice.uid, field(brief, 1));
        assertEquals(60, field(brief, 3));
        assertEquals(8, field(brief, 5));
        assertFalse(((Message) field(brief, 24)).getAllFields().isEmpty());
        assertEquals(1, alice.realFriends.rows.size());
        assertEquals(1, bob.realFriends.rows.size());
        request(bob, 28104, "HICGMOADBMF");
        var list = reply(bob, PacketGetPlayerAskFriendListRsp.class, 26411, "DHCCNLODOII");
        assertEquals(alice.uid, field((Message) ((List<?>) field(list, 7)).get(0), 1));
    }

    @Test
    void friendRequestAndNotificationCrossRealSessionFramingAndTransport() throws Exception {
        boolean encrypted = emu.grasscutter.config.Configuration.GAME_INFO.useXorEncryption;
        try {
            emu.grasscutter.config.Configuration.GAME_INFO.useXorEncryption = false;
            set(server, GameServer.class, "packetHandler", router);
            var aliceFrames = new ArrayList<byte[]>();
            var bobFrames = new ArrayList<byte[]>();
            alice.transport = connect(alice, aliceFrames);
            bob.transport = connect(bob, bobFrames);
            var request = new BasePacket(24612);
            request.setData(message(SCHEMA, "GBPHMJKGJPM", 2, bob.uid).build().toByteArray());
            alice.transport.handleReceive(request.build());
            assertEquals(1, aliceFrames.size());
            assertEquals(1, bobFrames.size());
            var rsp = decodeFrame(aliceFrames.get(0), 8382, "OKILLOGAGIL");
            assertEquals(bob.uid, field(rsp, 4));
            assertEquals(0, field(rsp, 9));
            var notify = decodeFrame(bobFrames.get(0), 7170, "LIACGHONIFP");
            assertEquals(alice.uid, field(notify, 10));
            assertEquals(alice.uid, field((Message) field(notify, 8), 1));
            assertEquals(1, bob.realFriends.getPendingFriends().size());
        } finally {
            emu.grasscutter.config.Configuration.GAME_INFO.useXorEncryption = encrypted;
        }
    }

    GameSession connect(MemoryPlayer player, List<byte[]> frames) {
        var session =
                new GameSession(server) {
                    @Override
                    public Player getPlayer() {
                        return player;
                    }
                };
        session.setState(GameSession.SessionState.ACTIVE);
        session.onConnected(
                new GameSessionManager.KcpTunnel() {
                    public InetSocketAddress getAddress() {
                        return new InetSocketAddress("127.0.0.1", 22101);
                    }

                    public void writeData(byte[] bytes) {
                        frames.add(bytes.clone());
                    }

                    public void close() {}

                    public int getSrtt() {
                        return 1;
                    }
                });
        return session;
    }

    Message decodeFrame(byte[] frame, int opcode, String raw) throws Exception {
        var buffer = ByteBuffer.wrap(frame);
        assertEquals(0x4567, Short.toUnsignedInt(buffer.getShort()));
        assertEquals(opcode, Short.toUnsignedInt(buffer.getShort()));
        int header = Short.toUnsignedInt(buffer.getShort()), length = buffer.getInt();
        buffer.position(buffer.position() + header);
        var payload = new byte[length];
        buffer.get(payload);
        assertEquals(0x89ab, Short.toUnsignedInt(buffer.getShort()));
        assertFalse(buffer.hasRemaining());
        return parse(SCHEMA, raw, payload);
    }

    @Test
    void nativeApplyReachesHostWithCorrectLevelAndPopulationAndDeduplicates() throws Exception {
        request(alice, 24401, "CIOECIHBJBO", 8, bob.uid);
        var notify = reply(bob, PacketPlayerApplyEnterMpNotify.class, 27067, "FKNLGCNPHGL");
        var info = (Message) field(notify, 15);
        assertEquals(alice.uid, field(info, 1));
        assertEquals(60, field(info, 3));
        assertEquals(1, field(info, 6));
        assertEquals(
                bob.uid, field(reply(alice, PacketPlayerApplyEnterMpRsp.class, 20878, "CIKMAELEGIJ"), 1));
        assertSame(alice, bob.requests.get(alice.uid).getRequester());
        request(alice, 24401, "CIOECIHBJBO", 8, bob.uid);
        assertEquals(
                1, bob.packets.stream().filter(PacketPlayerApplyEnterMpNotify.class::isInstance).count());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void hostReplyReturnsNativeResultAndAcknowledgement(boolean agreed) throws Exception {
        request(alice, 24401, "CIOECIHBJBO", 8, bob.uid);
        // Use an existing MP world so the acceptance test avoids loading resources or networking.
        var w = world(bob, true);
        set(bob, Player.class, "world", w);
        request(bob, 20726, "CFBAFOPHEKK", 4, alice.uid, 5, agreed ? 1 : 0);
        assertTrue(bob.requests.isEmpty());
        var result = reply(alice, PacketPlayerApplyEnterMpResultNotify.class, 26832, "BFDFJDFJFCJ");
        assertEquals(bob.uid, field(result, 13));
        assertEquals(bob.getNickname(), field(result, 15));
        assertEquals(agreed, field(result, 4));
        var ack = reply(bob, PacketPlayerApplyEnterMpResultRsp.class, 2692, "CNODNKHAGKP");
        assertEquals(alice.uid, field(ack, 3));
        assertEquals(agreed, field(ack, 5));
        assertEquals(0, field(ack, 10));
        assertEquals(agreed, w.getPlayers().stream().anyMatch(p -> p == alice));
    }

    @Test
    void nonexistentHostReturnsExplicitNativeReason() throws Exception {
        request(alice, 24401, "CIOECIHBJBO", 8, 123456);
        var result = reply(alice, PacketPlayerApplyEnterMpResultNotify.class, 26832, "BFDFJDFJFCJ");
        assertEquals(123456, field(result, 13));
        assertEquals(false, field(result, 4));
        assertEquals(2, ((Descriptors.EnumValueDescriptor) field(result, 5)).getNumber());
    }
}
