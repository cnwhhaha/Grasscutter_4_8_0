package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.data.common.PointData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.game.world.data.TeleportProperties;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PersonalSceneJumpReqOuterClass.PersonalSceneJumpReq;
import emu.grasscutter.net.proto48.*;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.SceneConfig;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerPersonalSceneJumpReq;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import sun.misc.Unsafe;

/** Real indoor entrance resources -> native request/router -> World transfer -> native response. */
class PersonalSceneProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static Map<Integer, SceneData> originalScenes;
    private static Map<Integer, ScenePointEntry> originalPoints;
    private static final Set<Integer> SCENES = Set.of(3, 1004, 1008, 1009, 1033, 1034);
    static {
        try (var input = PersonalSceneProtocolTest.class.getResourceAsStream("/protocol48/personal-scene-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }
    public static class TestPlayer extends Player {
        final List<BasePacket> packets = new ArrayList<>();
        TestWorld world;
        final TeamManager teams = new TeamManager(this);
        @Override public World getWorld() { return world; }
        @Override public TeamManager getTeamManager() { return teams; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() { fail("Scene tests must not write player data"); }
    }
    public static class TestWorld extends World {
        TestPlayer host; Map<Integer, Scene> scenes; boolean reject; int transfers;
        TestWorld() { super(null); }
        @Override public Player getHost() { return host; }
        @Override public Scene getSceneById(int id) { return scenes.get(id); }
        @Override public boolean transferPlayerToScene(Player player, TeleportProperties teleport) {
            transfers++;
            return !reject && super.transferPlayerToScene(player, teleport);
        }
    }
    public static class TestScene extends Scene {
        SceneData data; SceneScriptManager scripts;
        TestScene() { super(null, null); }
        @Override public int getId() { return data.getId(); }
        @Override public SceneData getSceneData() { return data; }
        @Override public SceneScriptManager getScriptManager() { return scripts; }
        // Keep scene membership real while omitting unrelated avatar/Lua loading.
        @Override public void addPlayer(Player player) { player.setSceneId(getId()); player.setScene(this); }
        @Override public void removePlayer(Player player) { player.setScene(null); }
    }
    public static class TestScripts extends SceneScriptManager {
        TestScripts() { super(null); }
        @Override public SceneConfig getConfig() { return null; }
    }
    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }
    private TestPlayer player;
    private TestWorld world;
    private TestSession session;
    private GameServerPacketHandler router;
    @BeforeAll static void loadResources() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        originalScenes = new HashMap<>(GameData.getSceneDataMap());
        originalPoints = new HashMap<>(GameData.getScenePointEntryMap());
        GameData.getSceneDataMap().clear(); GameData.getScenePointEntryMap().clear();
        var rows = JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/SceneExcelConfigData.json"))).getAsJsonArray();
        for (var row : rows) {
            var scene = JSON.fromJson(row, SceneData.class);
            if (SCENES.contains(scene.getId())) GameData.getSceneDataMap().put(scene.getId(), scene);
        }
        assertEquals(SCENES, GameData.getSceneDataMap().keySet());
        for (int id : SCENES) {
            var points = JsonParser.parseString(Files.readString(Path.of("resources/BinOutput/Scene/Point/scene" + id + "_point.json")))
                    .getAsJsonObject().getAsJsonObject("points");
            for (var row : points.entrySet()) {
                var point = JSON.fromJson(row.getValue(), PointData.class); point.setId(Integer.parseInt(row.getKey()));
                GameData.getScenePointEntryMap().put((id << 16) + point.getId(), new ScenePointEntry(id, point));
            }
        }
    }
    @AfterAll static void restoreResources() {
        GameData.getSceneDataMap().clear(); GameData.getSceneDataMap().putAll(originalScenes);
        GameData.getScenePointEntryMap().clear(); GameData.getScenePointEntryMap().putAll(originalPoints);
    }
    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    @BeforeEach void setup() throws Exception {
        player = new TestPlayer(); player.setUid(3333); player.setSceneId(3);
        world = (TestWorld) MEMORY.allocateInstance(TestWorld.class); world.host = player; world.scenes = new HashMap<>();
        player.world = world;
        for (int id : SCENES) {
            var scene = (TestScene) MEMORY.allocateInstance(TestScene.class);
            scene.data = GameData.getSceneDataMap().get(id); scene.scripts = (TestScripts) MEMORY.allocateInstance(TestScripts.class);
            world.scenes.put(id, scene);
        }
        player.setScene(world.scenes.get(3));
        session = (TestSession) MEMORY.allocateInstance(TestSession.class); session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerPersonalSceneJumpReq.class);
    }
    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }
    private Message packet(Class<? extends BasePacket> type, String raw, int opcode) throws Exception {
        var source = player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElse(null);
        assertNotNull(source, "The native entrance request must receive a response and start scene transfer");
        var wire = Protocol48.outbound(source); assertNotNull(wire); assertEquals(opcode, wire.getOpcode());
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), wire.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty()); return message;
    }
    private static byte[] request(int point) {
        var type = NATIVE.findMessageTypeByName("JAMKAEMCJMC");
        return DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(6), point).build().toByteArray();
    }
    private void jump(int point) { router.handle(session, 22384, new byte[0], request(point)); }
    private Message reply() throws Exception { return packet(PacketPersonalSceneJumpRsp.class, "DAKEIBLHKGH", 8942); }
    private PointData point(int scene, int id) { return GameData.getScenePointEntryById(scene, id).getPointData(); }
    private static void position(Message vector, Position expected) {
        assertEquals(expected.getX(), field(vector, 1)); assertEquals(expected.getY(), field(vector, 2));
        assertEquals(expected.getZ(), field(vector, 3));
    }
    @ParameterizedTest @CsvSource({"3,27,1004", "3,28,1008", "3,30,1009", "3,177,1034", "3,178,1033", "1004,1,3"})
    void doorsUseTheirRealDestinationPositionAndRotation(int source, int id, int destination) throws Exception {
        player.setSceneId(source); player.setScene(world.scenes.get(source));
        var data = point(source, id); var originalPos = data.getTranPos().clone();
        var originalRot = data.getTranRot() == null ? null : data.getTranRot().clone();
        var expectedRot = originalRot == null ? player.getRotation().clone() : originalRot;
        jump(id);
        var reply = reply(); assertEquals(0, field(reply, 14)); assertEquals(destination, field(reply, 10));
        position((Message) field(reply, 6), originalPos);
        assertEquals(destination, player.getSceneId()); assertSame(world.scenes.get(destination), player.getScene());
        assertTrue(player.getPosition().equal3d(originalPos)); assertTrue(player.getRotation().equal3d(expectedRot));
        assertEquals(source, player.getScene().getPrevScene()); assertEquals(1, world.transfers);
        assertTrue(data.getTranPos().equal3d(originalPos));
        if (originalRot == null) assertNull(data.getTranRot()); else assertTrue(data.getTranRot().equal3d(originalRot));
        var enter = packet(PacketPlayerEnterSceneNotify.class, "FMPEKNIDLOP", 4684);
        assertEquals(destination, field(enter, 4)); position((Message) field(enter, 15), originalPos);
        assertEquals(player.getEnterSceneToken(), field(enter, 11)); assertTrue(player.getEnterSceneToken() > 0);
        assertEquals(Player.SceneLoadState.LOADING, player.getSceneLoadState());
    }
    @Test void nativePointFieldRoundTripsWithoutTreatingItAsAWaypointScene() throws Exception {
        assertEquals(22384, Protocol48.opcode("PersonalSceneJumpReq"));
        var decoded = PersonalSceneJumpReq.parseFrom(Protocol48.inbound("PersonalSceneJumpReq", request(27)));
        assertEquals(27, decoded.getPointId());
        assertArrayEquals(request(27), Protocol48.outbound("PersonalSceneJumpReq", decoded.toByteArray()));
        assertEquals(1004, point(3, decoded.getPointId()).getTranSceneId());
    }
    @Test void knightsEntranceAndExitEachStartTheirOwnSceneHandshake() throws Exception {
        var flow = new SceneHandshake48();
        for (int point : new int[]{27, 1}) {
            jump(point); assertEquals(0, field(reply(), 14));
            int token = player.getEnterSceneToken();
            for (int i = 0; i < 3; i++) {
                int opcode = new int[]{2166, 22854, 3164}[i], tag = new int[]{11, 8, 13}[i];
                var bytes = UnknownFieldSet.newBuilder().addField(tag,
                        UnknownFieldSet.Field.newBuilder().addVarint(token).build()).build().toByteArray();
                var stage = flow.stage(opcode, bytes, token); assertEquals(SceneHandshake48.Stage.values()[i], stage);
                flow.complete(stage);
            }
            player.packets.clear();
        }
        assertEquals(3, player.getSceneId()); assertEquals(2, world.transfers);
    }
    private void error(int point) throws Exception {
        jump(point); assertEquals(505, field(reply(), 14)); assertEquals(3, player.getSceneId());
        assertSame(world.scenes.get(3), player.getScene());
        assertTrue(player.packets.stream().noneMatch(PacketPlayerEnterSceneNotify.class::isInstance));
    }
    @Test void unknownPointReceivesAnErrorInsteadOfSilence() throws Exception { error(65535); assertEquals(0, world.transfers); }
    @Test void ordinaryWaypointsCannotBeUsedAsIndoorDoors() throws Exception { error(6); assertEquals(0, world.transfers); }
    @Test void failedTransferDoesNotReportSuccessOrOverwritePreviousScene() throws Exception {
        world.reject = true; player.getScene().setPrevScene(777);
        error(27); assertEquals(777, player.getScene().getPrevScene()); assertEquals(1, world.transfers);
    }
    @Test void absentDestinationSceneReceivesAnError() throws Exception {
        var data = GameData.getSceneDataMap().remove(1004);
        try { error(27); assertEquals(0, world.transfers); } finally { GameData.getSceneDataMap().put(1004, data); }
    }
    @Test void missingPositionReceivesAnErrorWithoutThrowing() throws Exception {
        var key = (3 << 16) + 27; var original = GameData.getScenePointEntryMap().get(key);
        var invalid = JSON.fromJson("{\"id\":27,\"tranSceneId\":1004}", PointData.class);
        GameData.getScenePointEntryMap().put(key, new ScenePointEntry(3, invalid));
        try { error(27); assertEquals(0, world.transfers); } finally { GameData.getScenePointEntryMap().put(key, original); }
    }
}
