package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.CommandMap;
import emu.grasscutter.command.commands.TimeCommand;
import emu.grasscutter.game.Account;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.QuestManager;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SkipPlayerGameTimeReqOuterClass.SkipPlayerGameTimeReq;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerSkipPlayerGameTimeReq;
import emu.grasscutter.server.packet.send.PacketSkipPlayerGameTimeRsp;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import sun.misc.Unsafe;

class TimeProtocolTest {
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final long INITIAL = 5 * 1440L + 23 * 60;
    static {
        try (var input = TimeProtocolTest.class.getResourceAsStream("/protocol48/time-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            var f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            MEMORY = (Unsafe) f.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static class TestPlayer extends Player {
        int uid;
        World owner;
        Scene scene;
        QuestManager quests;
        Account account;
        List<BasePacket> packets;
        List<String> messages;
        long saved;
        int saves;
        @Override public int getUid() { return uid; }
        @Override public World getWorld() { return owner; }
        @Override public Scene getScene() { return scene; }
        @Override public QuestManager getQuestManager() { return quests; }
        @Override public Account getAccount() { return account; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void dropMessage(Object message) { messages.add(message.toString()); }
        @Override public void save() { saved = getPlayerGameTime(); saves++; }
    }

    public static class TestScene extends Scene {
        TestScene() { super(null, null); }
        @Override public int getId() { return 3; }
        @Override public int getSceneTime() { return 1234; }
        @Override public boolean isPaused() { return true; }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
    }

    private World world;
    private TestPlayer host;
    private TestPlayer guest;
    private TestSession session;
    private GameServerPacketHandler router;

    private static void set(Object instance, Class<?> owner, String name, Object value) throws Exception {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(instance, value);
    }

    private TestPlayer player(int uid) throws Exception {
        var player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.uid = uid;
        player.owner = world;
        player.scene = (TestScene) MEMORY.allocateInstance(TestScene.class);
        player.quests = new QuestManager(player);
        player.account = new Account();
        player.account.setLocale(Locale.SIMPLIFIED_CHINESE);
        player.packets = new ArrayList<>();
        player.messages = new ArrayList<>();
        player.saved = INITIAL * 1000;
        set(player, Player.class, "playerGameTime", INITIAL * 1000);
        return player;
    }

    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        world = (World) MEMORY.allocateInstance(World.class);
        host = player(10001);
        guest = player(10002);
        set(world, World.class, "host", host);
        set(world, World.class, "players", List.of(host, guest));
        set(world, World.class, "isPaused", true);
        set(world, World.class, "currentWorldTime", INITIAL * 1000);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = host;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerSkipPlayerGameTimeReq.class);
    }

    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }

    private static DynamicMessage wire(BasePacket packet, int cmd, String raw) throws Exception {
        var converted = Protocol48.outbound(packet);
        assertNotNull(converted);
        assertEquals(cmd, converted.getOpcode());
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), converted.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return message;
    }

    private void request(long minute, int clientMinute) {
        assertEquals(28321, Protocol48.opcode("SkipPlayerGameTimeReq"));
        var type = NATIVE.findMessageTypeByName("BOACEAHNNHE");
        var message = DynamicMessage.newBuilder(type)
                .setField(type.findFieldByNumber(6), (int) minute)
                .setField(type.findFieldByNumber(7), clientMinute)
                .setField(type.findFieldByNumber(13), 12345)
                .setField(type.findFieldByNumber(15), true).build();
        router.handle(session, 28321, new byte[0], message.toByteArray());
    }

    @ParameterizedTest @ValueSource(longs = {0, 375, 754, 1439, 2895, 2147483680L})
    void nativeClockRequestPersistsAndSynchronizesTheRequestedMinute(long minute) throws Exception {
        request(minute, 8580);
        assertEquals(minute * 1000, host.saved);
        assertEquals(minute, world.getTotalGameTimeMinutes());
        assertEquals(1, host.saves);
        assertEquals(0, guest.saves);
        for (var player : List.of(host, guest)) {
            var notify = player.packets.stream().filter(p -> p.getOpcode() == PacketOpcodes.PlayerGameTimeNotify)
                    .findFirst().orElseThrow();
            var clock = wire(notify, 7326, "LHJFIJDOCEB");
            assertEquals((int) minute, field(clock, 7));
            assertEquals(player.uid, field(clock, 8));
            assertTrue(player.packets.stream().anyMatch(p -> p.getOpcode() == PacketOpcodes.SceneTimeNotify));
        }
        var packet = host.packets.stream().filter(p -> p.getOpcode() == PacketOpcodes.SkipPlayerGameTimeRsp)
                .findFirst().orElseThrow();
        var reply = wire(packet, 21111, "EGHCALAEINJ");
        assertEquals((int) minute, field(reply, 11));
        assertEquals(8580, field(reply, 14));
        assertEquals(0, field(reply, 1));
    }

    @Test void nativeReplyContainsTheNewTimeRatherThanDefaultMidnight() throws Exception {
        var request = SkipPlayerGameTimeReq.newBuilder().setGameTime(754).setClientGameTime(900).build();
        var reply = wire(new PacketSkipPlayerGameTimeRsp(request), 21111, "EGHCALAEINJ");
        assertEquals(754, field(reply, 11));
        assertEquals(900, field(reply, 14));
    }

    @Test void assigningANewClockDoesNotReapplyThePreviousElapsedInterval() throws Exception {
        set(world, World.class, "isPaused", false);
        set(world, World.class, "lastUpdateTime", System.currentTimeMillis() - 120000);
        request(754, 8580);
        long elapsed = world.getWorldTime() - 754000;
        assertTrue(elapsed >= 0 && elapsed < 10000, "A 120-second old update interval must not advance the new clock");
    }

    @ParameterizedTest @CsvSource({
        "set 12:34,9394", "06:15,9015", "set 0,8640", "set 1439,8639",
        "add 90,8670", "add 1500,10080", "add 0,8580"
    })
    void timeCommandChangesAndImmediatelySynchronizesTheWorld(String text, long expected) {
        new TimeCommand().execute(host, host, List.of(text.split(" ")));
        assertEquals(expected, world.getTotalGameTimeMinutes());
        assertEquals(expected * 1000, host.saved);
        assertTrue(host.packets.stream().anyMatch(p -> p.getOpcode() == PacketOpcodes.PlayerGameTimeNotify));
        assertTrue(guest.packets.stream().anyMatch(p -> p.getOpcode() == PacketOpcodes.PlayerGameTimeNotify));
        assertFalse(host.messages.get(0).contains("commands.time."));
    }

    @ParameterizedTest @ValueSource(strings = {"24:00", "12:60", "-1", "1440", "abc", "set", "add -1", "add 2147483648", "set 12:00 extra"})
    void malformedTimeDoesNotChangeOrSaveTheClock(String text) {
        new TimeCommand().execute(host, host, List.of(text.split(" ")));
        assertEquals(INITIAL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        assertTrue(host.packets.isEmpty());
        assertTrue(host.messages.get(0).contains("时间格式无效"));
    }

    @ParameterizedTest @ValueSource(strings = {"", "get"})
    void queryingTimeDoesNotMutateTheWorld(String text) {
        new TimeCommand().execute(host, host, text.isEmpty() ? List.of() : List.of(text));
        assertEquals(0, host.saves);
        assertTrue(host.messages.get(0).contains("23:00"));
    }

    @Test void lockedTimeReportsFailureWithoutClaimingSuccess() throws Exception {
        set(world, World.class, "timeLocked", true);
        new TimeCommand().execute(host, host, List.of("set", "12:00"));
        assertEquals(INITIAL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        assertTrue(host.messages.get(0).contains("锁定"));
    }

    @Test void timeCommandWorksForAConsoleTarget() {
        new TimeCommand().execute(null, host, List.of("set", "18:45"));
        assertEquals(1125, world.getGameTime());
        assertEquals(1, host.saves);
    }

    @Test void timeCommandIsDiscoveredByTheCommandScanner() {
        assertInstanceOf(TimeCommand.class, new CommandMap(true).getHandler("time"));
    }
}
