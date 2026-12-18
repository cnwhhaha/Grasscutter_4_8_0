package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.friends.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.FriendBriefOuterClass.FriendBrief;
import emu.grasscutter.net.proto.ShowAvatarInfoOuterClass.ShowAvatarInfo;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SocialProtocolV83Test {
    private static final String SCHEMA = "ui-v86-4.8.pb";
    private static final Gson SETTINGS =
            new GsonBuilder()
                    .setExclusionStrategies(
                            new ExclusionStrategy() {
                                public boolean shouldSkipClass(Class<?> type) {
                                    return false;
                                }

                                public boolean shouldSkipField(FieldAttributes f) {
                                    return f.getDeclaringClass() == Player.class
                                            && !Set.of("showAvatars", "showAvatarList").contains(f.getName());
                                }
                            })
                    .create();

    public static class TestPlayer extends Player {
        int uid;
        boolean online;
        GameServer server;
        TestSession session;
        MemoryFriends friends;
        List<BasePacket> packets;
        List<String> saves;
        AvatarStorage avatars;

        @Override
        public int getUid() {
            return uid;
        }

        @Override
        public boolean isOnline() {
            return online;
        }

        @Override
        public GameServer getServer() {
            return server;
        }

        @Override
        public TestSession getSession() {
            return session;
        }

        @Override
        public MemoryFriends getFriendsList() {
            return friends;
        }

        @Override
        public int getLevel() {
            return 60;
        }

        @Override
        public int getWorldLevel() {
            return 8;
        }

        @Override
        public AvatarStorage getAvatars() {
            return avatars;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public void save() {
            saves.add(SETTINGS.toJson(this, Player.class));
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
        public GameServer getServer() {
            return player.server;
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

    static class MemoryFriends extends FriendsList {
        final List<Friendship> database = new ArrayList<>();

        MemoryFriends(Player p) {
            super(p);
        }

        @Override
        protected List<Friendship> getStoredFriendships() {
            return new ArrayList<>(database);
        }

        @Override
        protected Friendship createFriendship(Player owner, Player friend, Player asker) {
            return new StoredFriend((TestPlayer) owner, (TestPlayer) friend, asker);
        }

        @Override
        protected Friendship getReverseFriendship(Friendship friendship) {
            return ((TestPlayer)
                            ((TestPlayer) getPlayer()).server.getPlayers().get(friendship.getFriendId()))
                    .friends.database.stream()
                            .filter(f -> f.getFriendId() == getPlayer().getUid())
                            .findFirst()
                            .orElse(null);
        }
    }

    static class StoredFriend extends Friendship {
        final TestPlayer owner;
        final TestPlayer friend;
        int saves;
        boolean deleted;

        StoredFriend(TestPlayer owner, TestPlayer friend, Player asker) {
            super(owner, friend, asker);
            this.owner = owner;
            this.friend = friend;
        }

        @Override
        public void save() {
            saves++;
            if (!owner.friends.database.contains(this)) owner.friends.database.add(this);
        }

        @Override
        public void delete() {
            deleted = true;
            owner.friends.database.remove(this);
        }

        @Override
        public FriendBrief toProto() {
            return FriendBrief.newBuilder()
                    .setUid(friend.uid)
                    .setNickname(friend.getNickname())
                    .setLevel(60)
                    .setWorldLevel(8)
                    .setIsGameSource(true)
                    .build();
        }
    }

    static class ShowcaseAvatar extends Avatar {
        int avatarId;
        int encoded;

        ShowcaseAvatar(int id) {
            avatarId = id;
        }

        @Override
        public ShowAvatarInfo toShowAvatarInfoProto() {
            encoded++;
            return ShowAvatarInfo.newBuilder().setAvatarId(avatarId).setSkillDepotId(2101).build();
        }
    }

    private GameServer server;
    private TestPlayer alice;
    private TestPlayer bob;
    private GameServerPacketHandler handler;

    @BeforeAll
    static void initialize() {
        assertNotNull(Grasscutter.getConfig());
    }

    @BeforeEach
    void setup() throws Exception {
        server = allocate(GameServer.class);
        set(server, GameServer.class, "players", new ConcurrentHashMap<Integer, Player>());
        alice = player(3333);
        bob = player(4444);
        handler = allocate(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        for (var type :
                List.of(
                        HandlerAskAddFriendReq.class,
                        HandlerDealAddFriendReq.class,
                        HandlerGetPlayerFriendListReq.class,
                        HandlerGetPlayerAskFriendListReq.class,
                        HandlerUpdatePlayerShowAvatarListReq.class,
                        HandlerGetFriendShowAvatarInfoReq.class,
                        HandlerGetOnlinePlayerInfoReq.class,
                        HandlerGetOnlinePlayerListReq.class)) {
            handler.registerPacketHandler(type);
        }
    }

    private TestPlayer player(int uid) throws Exception {
        var p = allocate(TestPlayer.class);
        p.uid = uid;
        p.online = true;
        p.server = server;
        p.packets = new ArrayList<>();
        p.saves = new ArrayList<>();
        p.friends = new MemoryFriends(p);
        p.avatars = new AvatarStorage(p);
        p.session = allocate(TestSession.class);
        p.session.player = p;
        set(p, Player.class, "nickname", "Player " + uid);
        set(p, Player.class, "signature", "Ready for co-op");
        set(p, Player.class, "playerProfile", new PlayerProfile(p));
        set(p, Player.class, "properties", new HashMap<Integer, Integer>(Map.of(10017, 2)));
        var world = allocate(World.class);
        set(world, World.class, "host", p);
        set(world, World.class, "players", new ArrayList<>(List.of(p)));
        set(p, Player.class, "world", world);
        server.registerPlayer(p);
        return p;
    }

    private void request(TestPlayer p, int opcode, String raw, int... values) throws Exception {
        handler.handle(
                p.session, opcode, new byte[0], message(SCHEMA, raw, values).build().toByteArray());
    }

    private Message reply(TestPlayer p, Class<?> type, int opcode, String raw) throws Exception {
        var packet = p.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(opcode, wire.getOpcode());
        var result = parse(SCHEMA, raw, wire.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    @Test
    void addSendsIncomingNotificationAndPersistsBothDirectionsWithoutDuplicateRecords()
            throws Exception {
        request(alice, 24612, "GBPHMJKGJPM", 2, bob.uid);
        assertEquals(bob.uid, field(reply(alice, PacketAskAddFriendRsp.class, 8382, "OKILLOGAGIL"), 4));
        var notify = reply(bob, PacketAskAddFriendNotify.class, 7170, "LIACGHONIFP");
        assertEquals(alice.uid, field(notify, 10));
        assertEquals(alice.uid, field((Message) field(notify, 8), 1));
        assertEquals(1, alice.friends.database.size());
        assertEquals(1, bob.friends.database.size());
        request(alice, 24612, "GBPHMJKGJPM", 2, bob.uid);
        assertEquals(7003, field(reply(alice, PacketAskAddFriendRsp.class, 8382, "OKILLOGAGIL"), 9));
        assertEquals(1, alice.friends.database.size());
        assertEquals(1, bob.friends.database.size());
    }

    @ParameterizedTest
    @ValueSource(ints = {3333, 99})
    void invalidAddAlwaysReplies(int target) throws Exception {
        request(alice, 24612, "GBPHMJKGJPM", 2, target);
        assertEquals(
                target == 3333 ? 7010 : 7002,
                field(reply(alice, PacketAskAddFriendRsp.class, 8382, "OKILLOGAGIL"), 9));
        assertTrue(alice.friends.database.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 0})
    void acceptingOrRejectingRemovesTheActualPendingUidOnBothSides(int result) throws Exception {
        request(alice, 24612, "GBPHMJKGJPM", 2, bob.uid);
        request(bob, 24752, "BEACACCBFEA", 14, alice.uid, 7, result);
        assertTrue(alice.friends.getPendingFriends().isEmpty());
        assertTrue(bob.friends.getPendingFriends().isEmpty());
        assertEquals(result == 1, alice.friends.isFriendsWith(bob.uid));
        assertEquals(result == 1, bob.friends.isFriendsWith(alice.uid));
        assertEquals(result == 1 ? 1 : 0, bob.friends.database.size());
        assertEquals(0, field(reply(bob, PacketDealAddFriendRsp.class, 23327, "NIDNDCJBNAO"), 15));
        reply(alice, PacketGetPlayerFriendListRsp.class, 3022, "FBGIFADHFLK");
        request(bob, 24752, "BEACACCBFEA", 14, alice.uid, 7, result);
        assertEquals(7006, field(reply(bob, PacketDealAddFriendRsp.class, 23327, "NIDNDCJBNAO"), 15));
    }

    @Test
    void firstFriendPageRequestReturnsStoredFriendsAndIncomingApplications() throws Exception {
        var friend = new StoredFriend(alice, bob, bob);
        friend.setIsFriend(true);
        friend.save();
        var charlie = player(5555);
        charlie.online = false;
        server.getPlayers().remove(charlie.uid);
        var incoming = new StoredFriend(alice, charlie, charlie);
        incoming.save();
        request(alice, 3699, "JGIHHGMOHLM");
        var list = reply(alice, PacketGetPlayerFriendListRsp.class, 3022, "FBGIFADHFLK");
        assertEquals(
                List.of(99, bob.uid),
                ((List<?>) field(list, 11)).stream().map(m -> field((Message) m, 1)).toList());
        var pending = reply(alice, PacketGetPlayerAskFriendListRsp.class, 26411, "DHCCNLODOII");
        assertEquals(charlie.uid, field((Message) ((List<?>) field(pending, 7)).get(0), 1));
        request(alice, 28104, "HICGMOADBMF");
        assertEquals(
                1,
                ((List<?>)
                                field(reply(alice, PacketGetPlayerAskFriendListRsp.class, 26411, "DHCCNLODOII"), 7))
                        .size());
    }

    @Test
    void offlineRequestIsDeliveredAfterLoginAndOutgoingRequestDoesNotCreateIncomingNotification()
            throws Exception {
        bob.online = false;
        request(alice, 24612, "GBPHMJKGJPM", 2, bob.uid);
        assertTrue(bob.packets.isEmpty());
        assertEquals(1, bob.friends.database.size());
        bob.online = true;
        server.registerPlayer(bob);
        request(bob, 3699, "JGIHHGMOHLM");
        reply(bob, PacketAskAddFriendNotify.class, 7170, "LIACGHONIFP");
        // Reload the sender's persisted outgoing row using the production database loader.
        var rows = new ArrayList<>(alice.friends.database);
        alice.friends = new MemoryFriends(alice);
        alice.friends.database.addAll(rows);
        alice.packets.clear();
        request(alice, 3699, "JGIHHGMOHLM");
        assertFalse(alice.packets.stream().anyMatch(PacketAskAddFriendNotify.class::isInstance));
    }

    @Test
    void requesterCannotAcceptTheirOwnOutgoingApplication() throws Exception {
        request(alice, 24612, "GBPHMJKGJPM", 2, bob.uid);
        request(alice, 24752, "BEACACCBFEA", 14, bob.uid, 7, 1);
        assertEquals(7006, field(reply(alice, PacketDealAddFriendRsp.class, 23327, "NIDNDCJBNAO"), 15));
        assertEquals(1, alice.friends.getPendingFriends().size());
        assertFalse(alice.friends.isFriendsWith(bob.uid));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void showcaseToggleAcknowledgesTheRightNativeFieldAndRespectsPrivacy(boolean shown)
            throws Exception {
        var avatar = new ShowcaseAvatar(10000021);
        bob.avatars.getAvatars().put(10000021, avatar);
        var update = message(SCHEMA, "JMDNJHHKLGE", 8, shown ? 1 : 0);
        update.addRepeatedField(update.getDescriptorForType().findFieldByNumber(15), 10000021);
        handler.handle(bob.session, 8813, new byte[0], update.build().toByteArray());
        var response = reply(bob, PacketUpdatePlayerShowAvatarListRsp.class, 29873, "JFBKHJEALNP");
        assertEquals(shown, field(response, 15));
        assertEquals(0, field(response, 13));
        var saved = JsonParser.parseString(bob.saves.get(0)).getAsJsonObject();
        assertEquals(shown, saved.get("showAvatars").getAsBoolean());
        assertEquals(10000021, saved.getAsJsonArray("showAvatarList").get(0).getAsInt());
        bob.setShowAvatarList(List.of(10000021, 999999));
        request(alice, 24898, "BLIGNMNCPFP", 4, bob.uid);
        var details = reply(alice, PacketGetFriendShowAvatarInfoRsp.class, 25646, "LAMMBIHPAMB");
        assertEquals(0, field(details, 7));
        assertEquals(bob.uid, field(details, 2));
        assertEquals(shown ? 1 : 0, ((List<?>) field(details, 1)).size());
        assertEquals(shown ? 1 : 0, avatar.encoded);
        if (shown) assertEquals(10000021, field((Message) ((List<?>) field(details, 1)).get(0), 1));
    }

    @Test
    void missingShowcasePlayerGetsAnErrorResponse() throws Exception {
        request(alice, 24898, "BLIGNMNCPFP", 4, 99);
        assertEquals(
                7002, field(reply(alice, PacketGetFriendShowAvatarInfoRsp.class, 25646, "LAMMBIHPAMB"), 7));
    }

    @Test
    void onlineWorldListAndUidSearchUseTheSameCompletePlayerInfo() throws Exception {
        request(alice, 25759, "ICENMPFKOCF");
        var list = reply(alice, PacketGetOnlinePlayerListRsp.class, 29473, "HNLBGBAAKAC");
        assertEquals(1, ((List<?>) field(list, 10)).size());
        var info = (Message) ((List<?>) field(list, 10)).get(0);
        assertEquals(bob.uid, field(info, 1));
        assertEquals(8, field(info, 7));
        assertEquals(60, field(info, 3));
        assertEquals(1, field(info, 6));
        request(alice, 4856, "FCGKHNHMFHL", 15, bob.uid);
        var search = reply(alice, PacketGetOnlinePlayerInfoRsp.class, 6615, "AMCEKKNPLHM");
        assertEquals(0, field(search, 1));
        assertEquals(info, field(search, 14));
        assertEquals(bob.uid, field(search, 15));
        bob.online = false;
        server.getPlayers().remove(bob.uid);
        request(alice, 4856, "FCGKHNHMFHL", 15, bob.uid);
        assertEquals(
                140, field(reply(alice, PacketGetOnlinePlayerInfoRsp.class, 6615, "AMCEKKNPLHM"), 1));
        request(alice, 25759, "ICENMPFKOCF");
        assertEquals(
                List.of(),
                field(reply(alice, PacketGetOnlinePlayerListRsp.class, 29473, "HNLBGBAAKAC"), 10));
    }

    @Test
    void guestsAndDisconnectedSessionsDoNotAppearAsIndependentWorlds() throws Exception {
        var guest = player(5555);
        set(guest, Player.class, "world", bob.getWorld());
        var disconnected = player(6666);
        disconnected.online = false;
        request(alice, 25759, "ICENMPFKOCF");
        assertEquals(
                1,
                ((List<?>)
                                field(reply(alice, PacketGetOnlinePlayerListRsp.class, 29473, "HNLBGBAAKAC"), 10))
                        .size());
    }

    @Test
    void unsupportedOnlineIdentityAlwaysReplies() throws Exception {
        request(alice, 4856, "FCGKHNHMFHL", 3, 1);
        assertEquals(
                28, field(reply(alice, PacketGetOnlinePlayerInfoRsp.class, 6615, "AMCEKKNPLHM"), 1));
    }
}
