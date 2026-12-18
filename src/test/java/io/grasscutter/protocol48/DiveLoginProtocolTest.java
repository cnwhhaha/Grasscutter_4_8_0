package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.Account;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.avatar.AvatarStorage;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.QueryCurrRegionHttpRspOuterClass.QueryCurrRegionHttpRsp;
import emu.grasscutter.net.proto.RegionInfoOuterClass.RegionInfo;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.HandlerPlayerLoginReq;
import emu.grasscutter.server.packet.send.PacketPlayerDataNotify;
import emu.grasscutter.server.packet.send.PacketPlayerLoginRsp;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Follows authentication to the first client-visible player packet for an existing saved account. */
class DiveLoginProtocolTest {
    private static final Unsafe MEMORY;
    private static final Descriptors.Descriptor PLAYER_DATA;
    static {
        try (var in = DiveLoginProtocolTest.class.getResourceAsStream("/protocol48/photo-swim-combat-4.8.pb")) {
            PLAYER_DATA = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(in),
                    new Descriptors.FileDescriptor[0]).findMessageTypeByName("CGLHFBHGAGO");
            var field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }

    public static class SavedPlayer extends Player {
        AvatarStorage storage;
        LoginSession session;
        @Override public AvatarStorage getAvatars() { return storage; }
        @Override public String getNickname() { return "dive-login-test"; }
        @Override public void sendPacket(BasePacket packet) { session.send(packet); }
        @Override public void onLogin() {
            // Stop before world/database work, but produce the real first login packet.
            session.send(new PacketPlayerDataNotify(this));
        }
    }
    public static class LoginSession extends GameSession {
        List<BasePacket> packets = new ArrayList<>();
        boolean closed;
        LoginSession() { super(null); }
        @Override public void send(BasePacket packet) { packets.add(packet); }
        @Override public void close() { closed = true; }
    }
    private SavedPlayer player;
    private LoginSession session;
    private Object previousRunMode;
    private Object previousRegionCache;

    private static Field field(Class<?> cls, String name) throws Exception {
        var field = cls.getDeclaredField(name); field.setAccessible(true); return field;
    }
    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        previousRunMode = field(Grasscutter.class, "runModeOverride").get(null);
        previousRegionCache = field(PacketPlayerLoginRsp.class, "regionCache").get(null);
        Grasscutter.setRunModeOverride(Grasscutter.ServerRunMode.GAME_ONLY);
        field(PacketPlayerLoginRsp.class, "regionCache").set(null,
                QueryCurrRegionHttpRsp.newBuilder().setRegionInfo(RegionInfo.getDefaultInstance()).build());
        player = (SavedPlayer) MEMORY.allocateInstance(SavedPlayer.class);
        // These are persisted properties hydrated onto an existing account, not new-character defaults.
        field(Player.class, "properties").set(player, new HashMap<>(Map.of(
                10048, 1, 10049, 0, 10050, 0,
                PlayerProperty.PROP_MAX_STAMINA.getId(), 24000,
                PlayerProperty.PROP_CUR_PERSIST_STAMINA.getId(), 12300,
                PlayerProperty.PROP_PLAYER_SCOIN.getId(), 5678)));
        player.storage = new AvatarStorage(player);
        player.storage.getAvatars().put(10000007, (Avatar) MEMORY.allocateInstance(Avatar.class));
        session = new LoginSession(); player.session = session;
        var account = new Account(); account.setToken("synthetic-dive-login-token");
        session.setAccount(account); session.setPlayer(player);
    }
    @AfterEach void restore() throws Exception {
        field(Grasscutter.class, "runModeOverride").set(null, previousRunMode);
        field(PacketPlayerLoginRsp.class, "regionCache").set(null, previousRegionCache);
    }
    private void login(String token) throws Exception {
        var payload = UnknownFieldSet.newBuilder().addField(8,
                UnknownFieldSet.Field.newBuilder().addLengthDelimited(ByteString.copyFromUtf8(token)).build()).build();
        new HandlerPlayerLoginReq().handle(session, new byte[0], payload.toByteArray());
    }
    private Map<Integer, Long> firstClientProperties() throws Exception {
        var packet = session.packets.stream().filter(PacketPlayerDataNotify.class::isInstance).findFirst().orElseThrow();
        var wire = Protocol48.outbound(packet); assertEquals(26955, wire.getOpcode());
        var raw = DynamicMessage.parseFrom(PLAYER_DATA, wire.getData());
        var result = new HashMap<Integer, Long>();
        for (var entry : (List<?>) raw.getField(PLAYER_DATA.findFieldByNumber(2))) {
            var pair = (Message) entry; var d = pair.getDescriptorForType();
            int key = (int) pair.getField(d.findFieldByNumber(1));
            var value = (Message) pair.getField(d.findFieldByNumber(2));
            long amount = (long) value.getField(value.getDescriptorForType().findFieldByNumber(2));
            assertEquals(amount, value.getField(value.getDescriptorForType().findFieldByNumber(4)));
            result.put(key, amount);
        }
        return result;
    }

    @Test void existingZeroStaminaReachesTheClientAsFullStamina() throws Exception {
        login("synthetic-dive-login-token");
        var properties = firstClientProperties();
        assertEquals(10000L, properties.get(10049)); assertEquals(10000L, properties.get(10050));
        assertFalse(session.closed);
        assertInstanceOf(PacketPlayerDataNotify.class, session.packets.get(0));
        assertTrue(session.packets.stream().anyMatch(PacketPlayerLoginRsp.class::isInstance));
    }
    @Test void windowsReportingPlatform13ReceivesMatchingLoginDataVersions() throws Exception {
        session.setClientPlatformType(13);
        login("synthetic-dive-login-token");
        var packet = session.packets.stream().filter(PacketPlayerLoginRsp.class::isInstance)
                .findFirst().orElseThrow();
        var wire = UnknownFieldSet.parseFrom(Protocol48.outbound(packet).getData());
        assertEquals(25722854L, wire.getField(13).getVarintList().get(0));
        assertEquals(25353456L, wire.getField(8).getVarintList().get(0));
        assertFalse(wire.hasField(365));
        assertFalse(session.closed);
    }
    @Test void missingStaminaIsInitializedBeforeTheFirstPacket() throws Exception {
        player.getProperties().remove(10049); player.getProperties().remove(10050);
        login("synthetic-dive-login-token");
        var properties = firstClientProperties();
        assertEquals(10000L, properties.get(10049)); assertEquals(10000L, properties.get(10050));
    }
    @ParameterizedTest @ValueSource(ints = {8000, 10000})
    void validSavedCapacityIsPreservedAndReplenished(int capacity) throws Exception {
        player.getProperties().put(10049, capacity); player.getProperties().put(10050, 0);
        login("synthetic-dive-login-token");
        var properties = firstClientProperties();
        assertEquals((long) capacity, properties.get(10049)); assertEquals((long) capacity, properties.get(10050));
    }
    @ParameterizedTest @ValueSource(ints = {-1, 10001})
    void invalidSavedCapacityIsRepaired(int capacity) throws Exception {
        player.getProperties().put(10049, capacity);
        login("synthetic-dive-login-token");
        var properties = firstClientProperties();
        assertEquals(10000L, properties.get(10049)); assertEquals(10000L, properties.get(10050));
    }
    @Test void loginDoesNotChangeOtherSavedPropertiesOrDivingAccess() throws Exception {
        player.getProperties().put(10048, 0);
        var before = new HashMap<>(player.getProperties()); before.remove(10049); before.remove(10050);
        login("synthetic-dive-login-token");
        var after = new HashMap<>(player.getProperties()); after.remove(10049); after.remove(10050);
        assertEquals(before, after);
    }
    @Test void failedAuthenticationDoesNotChangeTheSavedProperties() throws Exception {
        var before = new HashMap<>(player.getProperties());
        login("wrong-synthetic-token");
        assertTrue(session.closed); assertEquals(before, player.getProperties()); assertTrue(session.packets.isEmpty());
    }
}
