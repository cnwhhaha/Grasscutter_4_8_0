package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.config.ConfigGlobalCombat;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.SetPlayerPropRspOuterClass.SetPlayerPropRsp;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameServer;
import emu.grasscutter.server.packet.send.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CoopRecoveryV87Test {
    static final String SCHEMA = "coop-v87-4.8.pb";
    SocialProtocolV85Test env;
    SocialProtocolV85Test.MemoryPlayer host, guest;
    ConfigGlobalCombat previousCombat;

    // World.addPlayer/removePlayer and packet serialization stay real. Only scene
    // resources/scripts are replaced; these tests need no extracted game resources.
    public static class ResourceFreeScene extends Scene {
        ResourceFreeScene(World w, SceneData d) {
            super(w, d);
        }

        @Override
        public synchronized void addPlayer(Player p) {
            if (p.getScene() != null) p.getScene().removePlayer(p);
            getPlayers().add(p);
            p.setSceneId(getId());
            p.setScene(this);
        }

        @Override
        public synchronized void removePlayer(Player p) {
            getPlayers().remove(p);
            p.setScene(null);
        }
    }

    public static class ResourceFreeWorld extends World {
        ResourceFreeWorld(Player p, boolean multiplayer) {
            super(p, multiplayer);
        }

        @Override
        public World createSinglePlayerWorld(Player p) {
            var world = new ResourceFreeWorld(p, false);
            try {
                prepareScene(world);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return world;
        }
    }

    @BeforeEach
    void setup() throws Exception {
        env = new SocialProtocolV85Test();
        env.setup();
        host = env.alice;
        guest = env.bob;
        previousCombat = GameData.getConfigGlobalCombat();
        GameData.setConfigGlobalCombat(
                new Gson()
                        .fromJson(
                                "{\"defaultAbilities\":{\"defaultMPLevelAbilities\":[],\"defaultTeamAbilities\":[]}}",
                                ConfigGlobalCombat.class));
        set(env.server, GameServer.class, "worlds", new HashSet<World>());
        initialize(host);
        initialize(guest);
    }

    void initialize(SocialProtocolV85Test.MemoryPlayer p) throws Exception {
        var properties = new HashMap<Integer, Integer>();
        for (var property : PlayerProperty.values()) properties.put(property.getId(), 0);
        set(p, Player.class, "properties", properties);
        set(p, Player.class, "session", p.session);
        set(p, Player.class, "hasSentLoginPackets", true);
        set(p, Player.class, "teamManager", new TeamManager(p));
        set(p, Player.class, "world", null);
        set(p, Player.class, "scene", null);
        p.setSceneId(3);
        p.setSceneLoadState(Player.SceneLoadState.LOADED);
    }

    @AfterEach
    void restore() throws Exception {
        GameData.setConfigGlobalCombat(previousCombat);
        env.restore();
    }

    static void prepareScene(World w) throws Exception {
        var scene = allocate(ResourceFreeScene.class);
        set(scene, Scene.class, "world", w);
        set(scene, Scene.class, "sceneData", new Gson().fromJson("{\"id\":3}", SceneData.class));
        set(scene, Scene.class, "players", new ArrayList<Player>());
        w.registerScene(scene);
    }

    World coop(SocialProtocolV85Test.MemoryPlayer... players) throws Exception {
        var world = new ResourceFreeWorld(host, true);
        prepareScene(world);
        for (var p : players) {
            // Each solo world created by production code already has its destination
            // scene pre-registered, without substituting the membership transition.
            world.addPlayer(p);
            p.setSceneLoadState(Player.SceneLoadState.LOADED);
        }
        for (var p : players) p.packets.clear();
        return world;
    }

    void request(SocialProtocolV85Test.MemoryPlayer p, int cmd, String raw, int... values)
            throws Exception {
        env.router.handle(
                p.session, cmd, new byte[0], message(SCHEMA, raw, values).build().toByteArray());
    }

    Message reply(SocialProtocolV85Test.MemoryPlayer p, Class<?> type, int cmd, String raw)
            throws Exception {
        var packet = p.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(cmd, wire.getOpcode());
        var msg = parse(SCHEMA, raw, wire.getData());
        assertTrue(msg.getUnknownFields().asMap().isEmpty());
        return msg;
    }

    @Test
    void banQueryDoesNotChangeTheWorld() throws Exception {
        var world = coop(host, guest);
        request(guest, 21933, "EIEPPNNMEEG");
        assertSame(world, guest.getWorld());
        assertEquals(2, world.getPlayerCount());
        assertEquals(
                0, field(reply(guest, PacketPlayerGetForceQuitBanInfoRsp.class, 20044, "JIOCNLKDLCL"), 5));
        assertFalse(guest.packets.stream().anyMatch(PacketPlayerEnterSceneNotify.class::isInstance));
    }

    @Test
    void guestLeavesAndHostKeepsTheMultiplayerWorld() throws Exception {
        var world = coop(host, guest);
        request(guest, 29675, "GNGCBMBIPIM");
        assertSame(world, host.getWorld());
        assertEquals(List.of(host), world.getPlayers());
        var members =
                emu.grasscutter.net.proto.WorldPlayerInfoNotifyOuterClass.WorldPlayerInfoNotify.parseFrom(
                        host.packets.stream()
                                .filter(PacketWorldPlayerInfoNotify.class::isInstance)
                                .reduce((a, b) -> b)
                                .orElseThrow()
                                .getData());
        assertEquals(List.of(host.uid), members.getPlayerUidListList());
        assertSolo(guest);
        assertEquals(0, field(reply(guest, PacketBackMyWorldRsp.class, 6268, "GIFOCMAODMP"), 10));
        assertEquals(
                3,
                ((Descriptors.EnumValueDescriptor)
                                field(reply(guest, PacketPlayerQuitFromMpNotify.class, 8055, "PIDICEHBHBN"), 4))
                        .getNumber());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void joinPolicyControlsWhetherTheRequestIsRejectedJoinedOrPending(int setting) throws Exception {
        var world = coop(host);
        var solo = new ResourceFreeWorld(guest, false);
        prepareScene(solo);
        solo.addPlayer(guest);
        host.setProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE, setting, false);
        host.packets.clear();
        guest.packets.clear();
        request(guest, 24401, "CIOECIHBJBO", 8, host.uid);
        if (setting == 1) {
            assertSame(world, guest.getWorld());
            assertEquals(2, world.getPlayerCount());
            assertTrue(host.requests.isEmpty());
            var scene = reply(guest, PacketPlayerEnterSceneNotify.class, 4684, "FMPEKNIDLOP");
            assertEquals(host.uid, field(scene, 1));
        } else {
            assertSame(solo, guest.getWorld());
            assertEquals(setting == 2, host.requests.containsKey(guest.uid));
            assertEquals(
                    setting == 2,
                    host.packets.stream().anyMatch(PacketPlayerApplyEnterMpNotify.class::isInstance));
            if (setting == 0) {
                var result = reply(guest, PacketPlayerApplyEnterMpResultNotify.class, 26832, "BFDFJDFJFCJ");
                assertEquals(false, field(result, 4));
            }
        }
    }

    @Test
    void acceptingARequestAfterTheRequesterDisconnectsDoesNotJoinOrThrow() throws Exception {
        var world = coop(host);
        host.setProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE, 2, false);
        var solo = new ResourceFreeWorld(guest, false);
        prepareScene(solo);
        solo.addPlayer(guest);

        request(guest, 24401, "CIOECIHBJBO", 8, host.uid);
        assertTrue(host.requests.containsKey(guest.uid));

        // Logout removes the requester from their world while the host's pending
        // approval remains queued until its expiry or a host response.
        solo.removePlayer(guest);
        guest.online = false;
        assertNull(guest.getWorld());

        assertDoesNotThrow(() -> request(host, 20726, "CFBAFOPHEKK", 4, guest.uid, 5, 1));
        assertFalse(host.requests.containsKey(guest.uid));
        assertEquals(List.of(host), world.getPlayers());
        assertNull(guest.getWorld());
        assertFalse(guest.packets.stream().anyMatch(PacketPlayerApplyEnterMpResultNotify.class::isInstance));
        assertTrue(host.packets.stream().anyMatch(PacketPlayerApplyEnterMpResultRsp.class::isInstance));
    }

    @Test
    void hostDisbandsAllGuestsIntoSeparateSoloWorlds() throws Exception {
        var second = env.player(10003);
        initialize(second);
        var world = coop(host, guest, second);
        request(host, 22775, "HLDFEFJOECE");
        assertTrue(world.getPlayers().isEmpty());
        assertSolo(host);
        assertSolo(guest);
        assertSolo(second);
        assertNotSame(guest.getWorld(), second.getWorld());
        assertEquals(
                0, field(reply(host, PacketChangeWorldToSingleModeRsp.class, 4504, "IBBGMABELIF"), 12));
        reply(host, PacketChangeWorldToSingleModeNotify.class, 4854, "LGAHKBEBHMB");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void directEntryCannotOverfillTheWorldOrJoinDuringLoading(boolean full) throws Exception {
        var world = coop(host);
        if (full) {
            for (int uid = 10003; uid <= 10005; uid++) {
                var peer = env.player(uid);
                initialize(peer);
                world.addPlayer(peer);
                peer.setSceneLoadState(Player.SceneLoadState.LOADED);
            }
        } else {
            host.setSceneLoadState(Player.SceneLoadState.LOADING);
        }
        var solo = new ResourceFreeWorld(guest, false);
        prepareScene(solo);
        solo.addPlayer(guest);
        host.setProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE, 1, false);
        request(guest, 24401, "CIOECIHBJBO", 8, host.uid);
        assertSame(solo, guest.getWorld());
        assertEquals(full ? 4 : 1, world.getPlayerCount());
        assertTrue(host.requests.isEmpty());
        var result = reply(guest, PacketPlayerApplyEnterMpResultNotify.class, 26832, "BFDFJDFJFCJ");
        assertEquals(false, field(result, 4));
    }

    @Test
    void kickMovesOnlyTheSelectedGuest() throws Exception {
        var world = coop(host, guest);
        request(host, 22684, "BLJPMDADEJG", 12, guest.uid);
        assertSolo(guest);
        assertEquals(List.of(host), world.getPlayers());
        assertSame(world, host.getWorld());
        var rsp = reply(host, PacketSceneKickPlayerRsp.class, 9896, "EJAIHIBALPG");
        assertEquals(0, field(rsp, 10));
        assertEquals(guest.uid, field(rsp, 11));
        assertEquals(
                2,
                ((Descriptors.EnumValueDescriptor)
                                field(reply(guest, PacketPlayerQuitFromMpNotify.class, 8055, "PIDICEHBHBN"), 4))
                        .getNumber());
    }

    @Test
    void hostCanLeaveMultiplayerAfterLastGuestHasGone() throws Exception {
        var world = coop(host);
        request(host, 22775, "HLDFEFJOECE");
        assertSolo(host);
        assertTrue(world.getPlayers().isEmpty());
    }

    void assertSolo(SocialProtocolV85Test.MemoryPlayer p) throws Exception {
        assertFalse(p.getWorld().isMultiplayer());
        assertSame(p, p.getWorld().getHost());
        assertEquals(List.of(p), p.getWorld().getPlayers());
        assertSame(p.getWorld(), p.getScene().getWorld());
        assertEquals(Player.SceneLoadState.LOADING, p.getSceneLoadState());
        reply(p, PacketPlayerEnterSceneNotify.class, 4684, "FMPEKNIDLOP");
    }

    static final class NoopFriendship extends emu.grasscutter.game.friends.Friendship {
        NoopFriendship(Player owner, Player friend, Player asker) {
            super(owner, friend, asker);
        }

        @Override
        public void save() {}

        @Override
        public void delete() {}
    }

    static final class ConcurrencyFriends extends SocialProtocolV85Test.MemoryFriends {
        ConcurrencyFriends(Player player) {
            super(player);
        }

        @Override
        protected emu.grasscutter.game.friends.Friendship createFriendship(
                Player owner, Player friend, Player asker) {
            return new NoopFriendship(owner, friend, asker);
        }
    }

    @Test
    void simultaneousReciprocalFriendRequestsDoNotDeadlock() throws Exception {
        host.realFriends = new ConcurrencyFriends(host);
        guest.realFriends = new ConcurrencyFriends(guest);
        host.packets = Collections.synchronizedList(new ArrayList<>());
        guest.packets = Collections.synchronizedList(new ArrayList<>());

        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            Future<?> hostRequest =
                    workers.submit(
                            () -> {
                                ready.countDown();
                                start.await();
                                host.getFriendsList().sendFriendRequest(guest.uid);
                                return null;
                            });
            Future<?> guestRequest =
                    workers.submit(
                            () -> {
                                ready.countDown();
                                start.await();
                                guest.getFriendsList().sendFriendRequest(host.uid);
                                return null;
                            });

            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            hostRequest.get(2, TimeUnit.SECONDS);
            guestRequest.get(2, TimeUnit.SECONDS);

            assertTrue(host.getFriendsList().getPendingFriends().containsKey(guest.uid));
            assertTrue(guest.getFriendsList().getPendingFriends().containsKey(host.uid));
        } finally {
            start.countDown();
            workers.shutdownNow();
        }
    }

    @Test
    void kickCannotMoveSomeoneFromAnotherWorldOrRunAsGuest() throws Exception {
        var world = coop(host, guest);
        var other = env.player(10003);
        initialize(other);
        var solo = new World(other);
        prepareScene(solo);
        solo.addPlayer(other);
        request(host, 22684, "BLJPMDADEJG", 12, other.uid);
        assertSame(solo, other.getWorld());
        assertSame(world, guest.getWorld());
        var rsp = reply(host, PacketSceneKickPlayerRsp.class, 9896, "EJAIHIBALPG");
        assertNotEquals(0, field(rsp, 10));
        assertEquals(other.uid, field(rsp, 11));
        request(guest, 22684, "BLJPMDADEJG", 12, host.uid);
        assertSame(world, host.getWorld());
        assertEquals(2, world.getPlayerCount());
    }

    @Test
    void loadingExitAndKickFailWithoutChangingMembership() throws Exception {
        var world = coop(host, guest);
        guest.setSceneLoadState(Player.SceneLoadState.LOADING);
        request(host, 22775, "HLDFEFJOECE");
        assertNotEquals(
                0, field(reply(host, PacketChangeWorldToSingleModeRsp.class, 4504, "IBBGMABELIF"), 12));
        request(host, 22684, "BLJPMDADEJG", 12, guest.uid);
        assertNotEquals(0, field(reply(host, PacketSceneKickPlayerRsp.class, 9896, "EJAIHIBALPG"), 10));
        assertSame(world, guest.getWorld());
        assertEquals(2, world.getPlayerCount());
    }

    Message nativeProperty(long value) throws Exception {
        return nativeProperty(10017, value);
    }

    Message nativeProperty(int type, long value) throws Exception {
        var prop = message(SCHEMA, "HFMDGGBPKIM", 1, type);
        prop.setField(prop.getDescriptorForType().findFieldByNumber(2), value);
        return prop.build();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void nativeIvalOnlyPermissionIsSavedAndAdvertised(int value) throws Exception {
        var prop = nativeProperty(value);
        var req = message(SCHEMA, "FGDKCPFAKIL");
        req.addRepeatedField(req.getDescriptorForType().findFieldByNumber(1), prop);
        env.router.handle(host.session, 29601, new byte[0], req.build().toByteArray());
        assertEquals(value, host.getProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE));
        assertEquals(value, host.getMpSetting().getNumber());
        assertEquals(value, host.getOnlinePlayerInfo().getMpSettingTypeValue());
        assertEquals(1, host.saves.size());
        var saved = new Gson().toJson(host.getProperties());
        set(
                host,
                Player.class,
                "properties",
                new Gson()
                        .fromJson(
                                saved,
                                new com.google.gson.reflect.TypeToken<Map<Integer, Integer>>() {}.getType()));
        assertEquals(value, host.getMpSetting().getNumber());
        // The same initialization used at login must retain an explicit value of zero.
        host.setProperty(
                PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE, host.getMpSetting().getNumber(), false);
        assertEquals(value, host.getMpSetting().getNumber());
        var notify = reply(host, PacketPlayerPropNotify.class, 4092, "DABHCHLMDGM");
        var entry = (Message) ((List<?>) field(notify, 13)).get(0);
        var nativeProp = (Message) field(entry, 2);
        assertEquals((long) value, field(nativeProp, 2));
        assertEquals((long) value, field(nativeProp, 4));
        var ack =
                host.packets.stream()
                        .filter(PacketSetPlayerPropRsp.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        assertEquals(0, SetPlayerPropRsp.parseFrom(ack.getData()).getRetcode());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 3, 100})
    void invalidPermissionDoesNotOverwriteSavedSetting(int value) throws Exception {
        host.setProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE, 1, false);
        var req = message(SCHEMA, "FGDKCPFAKIL");
        req.addRepeatedField(req.getDescriptorForType().findFieldByNumber(1), nativeProperty(value));
        env.router.handle(host.session, 29601, new byte[0], req.build().toByteArray());
        assertEquals(1, host.getMpSetting().getNumber());
        assertTrue(host.saves.isEmpty());
        var ack =
                host.packets.stream()
                        .filter(PacketSetPlayerPropRsp.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        assertNotEquals(0, SetPlayerPropRsp.parseFrom(ack.getData()).getRetcode());
    }

    @Test
    void propertyRequestCannotWriteServerOwnedCurrency() throws Exception {
        host.setProperty(PlayerProperty.PROP_PLAYER_HCOIN, 1000, false);
        var req = message(SCHEMA, "FGDKCPFAKIL");
        req.addRepeatedField(
                req.getDescriptorForType().findFieldByNumber(1), nativeProperty(10015, 5000));
        env.router.handle(host.session, 29601, new byte[0], req.build().toByteArray());

        assertEquals(1000, host.getProperty(PlayerProperty.PROP_PLAYER_HCOIN));
        assertTrue(host.saves.isEmpty());
        var ack =
                host.packets.stream()
                        .filter(PacketSetPlayerPropRsp.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        assertNotEquals(0, SetPlayerPropRsp.parseFrom(ack.getData()).getRetcode());
    }

    @Test
    void propertyRequestRejectsMultiFieldUpdatesWithoutPartialChanges() throws Exception {
        host.setProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE, 2, false);
        var req = message(SCHEMA, "FGDKCPFAKIL");
        var props = req.getDescriptorForType().findFieldByNumber(1);
        req.addRepeatedField(props, nativeProperty(10017, 1));
        req.addRepeatedField(props, nativeProperty(10015, 5000));
        env.router.handle(host.session, 29601, new byte[0], req.build().toByteArray());

        assertEquals(2, host.getProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE));
        assertEquals(0, host.getProperty(PlayerProperty.PROP_PLAYER_HCOIN));
        assertTrue(host.saves.isEmpty());
        var ack =
                host.packets.stream()
                        .filter(PacketSetPlayerPropRsp.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        assertNotEquals(0, SetPlayerPropRsp.parseFrom(ack.getData()).getRetcode());
    }

    @Test
    @SuppressWarnings("deprecation")
    void newPlayerDefaultsToApprovalAndMissingLegacySettingHasTheSameFallback() throws Exception {
        var player = new Player();
        assertEquals(2, player.getProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE));
        assertEquals(2, player.getMpSetting().getNumber());
        player.getProperties().remove(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE.getId());
        assertEquals(2, player.getMpSetting().getNumber());
    }
}
