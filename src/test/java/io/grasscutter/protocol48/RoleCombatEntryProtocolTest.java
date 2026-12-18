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
import emu.grasscutter.net.proto48.*;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.SceneConfig;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerRoleCombatEnterRestRoomReq;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import sun.misc.Unsafe;

/** Real indoor entrance resources -> native request/router -> World transfer -> native response. */
class RoleCombatEntryProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static emu.grasscutter.data.excels.dungeon.DungeonData originalDungeon;
    private static emu.grasscutter.data.excels.dungeon.DungeonPassConfigData originalPass;
    private static Map<Integer, SceneData> originalScenes;
    private static Map<Integer, ScenePointEntry> originalPoints;
    private static final Set<Integer> SCENES = Set.of(3, 1004, 48000);

    static {
        try (var input =
                RoleCombatEntryProtocolTest.class.getResourceAsStream(
                        "/protocol48/personal-scene-4.8.pb")) {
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

    public static class TestPlayer extends Player {
        final List<BasePacket> packets = new ArrayList<>();
        TestWorld world;
        final TeamManager teams = new TeamManager(this);

        @Override
        public World getWorld() {
            return world;
        }

        @Override
        public TeamManager getTeamManager() {
            return teams;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public void save() {
            fail("Scene tests must not write player data");
        }
    }

    public static class TestWorld extends World {
        TestPlayer host;
        Map<Integer, Scene> scenes;
        boolean reject;
        int transfers;

        TestWorld() {
            super(null);
        }

        @Override
        public Player getHost() {
            return host;
        }

        @Override
        public Scene getSceneById(int id) {
            return scenes.get(id);
        }

        @Override
        public boolean transferPlayerToScene(Player player, TeleportProperties teleport) {
            transfers++;
            return !reject && super.transferPlayerToScene(player, teleport);
        }
    }

    public static class TestScene extends Scene {
        SceneData data;
        SceneScriptManager scripts;

        TestScene() {
            super(null, null);
        }

        @Override
        public int getId() {
            return data.getId();
        }

        @Override
        public SceneData getSceneData() {
            return data;
        }

        @Override
        public SceneScriptManager getScriptManager() {
            return scripts;
        }
        // Keep scene membership real while omitting unrelated avatar/Lua loading.
        @Override
        public void addPlayer(Player player) {
            player.setSceneId(getId());
            player.setScene(this);
        }

        @Override
        public void removePlayer(Player player) {
            player.setScene(null);
        }
    }

    public static class TestScripts extends SceneScriptManager {
        TestScripts() {
            super(null);
        }

        @Override
        public SceneConfig getConfig() {
            return null;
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
    private TestWorld world;
    private TestSession session;
    private GameServerPacketHandler router;

    public static class TestDungeon extends emu.grasscutter.data.excels.dungeon.DungeonData {
        Position pos, rot;
        boolean missing;

        @Override
        public Position getStartPosition() {
            return missing ? null : pos;
        }

        @Override
        public Position getStartRotation() {
            return rot;
        }
    }

    static Position vector(String source, String property) {
        var pattern =
                java.util.regex.Pattern.compile(
                        "L1_1.x = ([\\d.\\-]+)\\r?\\nL1_1.y = ([\\d.\\-]+)\\r?\\nL1_1.z = ([\\d.\\-]+)\\r?\\nL0_1."
                                + property
                                + " = L1_1");
        var match = pattern.matcher(source);
        assertTrue(match.find());
        return new Position(
                Float.parseFloat(match.group(1)),
                Float.parseFloat(match.group(2)),
                Float.parseFloat(match.group(3)));
    }

    @BeforeAll
    static void loadResources() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        originalDungeon = GameData.getDungeonDataMap().get(156);
        originalPass = GameData.getDungeonPassConfigDataMap().get(173);
        for (var row :
                JsonParser.parseString(
                                Files.readString(
                                        Path.of("resources/ExcelBinOutput/DungeonPassExcelConfigData.json")))
                        .getAsJsonArray()) {
            var pass =
                    JSON.fromJson(row, emu.grasscutter.data.excels.dungeon.DungeonPassConfigData.class);
            if (pass.getId() == 173) GameData.getDungeonPassConfigDataMap().put(173, pass);
        }
        for (var row :
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/DungeonExcelConfigData.json")))
                        .getAsJsonArray()) {
            if (row.getAsJsonObject().get("id").getAsInt() != 156) continue;
            var dungeon = JSON.fromJson(row, TestDungeon.class);
            var lua = Files.readString(Path.of("resources/Scripts/Scene/48000/scene48000.lua"));
            dungeon.pos = vector(lua, "born_pos");
            dungeon.rot = vector(lua, "born_rot");
            GameData.getDungeonDataMap().put(156, dungeon);
        }
        assertEquals(48000, GameData.getDungeonDataMap().get(156).getSceneId());
        originalScenes = new HashMap<>(GameData.getSceneDataMap());
        originalPoints = new HashMap<>(GameData.getScenePointEntryMap());
        GameData.getSceneDataMap().clear();
        GameData.getScenePointEntryMap().clear();
        var rows =
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/SceneExcelConfigData.json")))
                        .getAsJsonArray();
        for (var row : rows) {
            var scene = JSON.fromJson(row, SceneData.class);
            if (SCENES.contains(scene.getId())) GameData.getSceneDataMap().put(scene.getId(), scene);
        }
        assertEquals(SCENES, GameData.getSceneDataMap().keySet());
        for (int id : SCENES) {
            var points =
                    JsonParser.parseString(
                                    Files.readString(
                                            Path.of("resources/BinOutput/Scene/Point/scene" + id + "_point.json")))
                            .getAsJsonObject()
                            .getAsJsonObject("points");
            for (var row : points.entrySet()) {
                var point = JSON.fromJson(row.getValue(), PointData.class);
                point.setId(Integer.parseInt(row.getKey()));
                GameData.getScenePointEntryMap()
                        .put((id << 16) + point.getId(), new ScenePointEntry(id, point));
            }
        }
    }

    @AfterAll
    static void restoreResources() {
        if (originalPass == null) GameData.getDungeonPassConfigDataMap().remove(173);
        else GameData.getDungeonPassConfigDataMap().put(173, originalPass);
        if (originalDungeon == null) GameData.getDungeonDataMap().remove(156);
        else GameData.getDungeonDataMap().put(156, originalDungeon);
        GameData.getSceneDataMap().clear();
        GameData.getSceneDataMap().putAll(originalScenes);
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointEntryMap().putAll(originalPoints);
    }

    private static void set(Object object, Class<?> owner, String name, Object value)
            throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    @BeforeEach
    void setup() throws Exception {
        player = new TestPlayer();
        player.setUid(3333);
        player.setSceneId(3);
        world = (TestWorld) MEMORY.allocateInstance(TestWorld.class);
        world.host = player;
        world.scenes = new HashMap<>();
        player.world = world;
        for (int id : SCENES) {
            var scene = (TestScene) MEMORY.allocateInstance(TestScene.class);
            scene.data = GameData.getSceneDataMap().get(id);
            scene.scripts = (TestScripts) MEMORY.allocateInstance(TestScripts.class);
            world.scenes.put(id, scene);
        }
        player.setScene(world.scenes.get(3));
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(
                router,
                GameServerPacketHandler.class,
                "handlers",
                new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerRoleCombatEnterRestRoomReq.class);
    }

    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }

    void enter() {
        router.handle(session, 6994, new byte[0], new byte[0]);
    }

    Message sceneNotice() throws Exception {
        var source =
                player.packets.stream()
                        .filter(PacketPlayerEnterSceneNotify.class::isInstance)
                        .findFirst()
                        .orElse(null);
        assertNotNull(source, "Native preparation-room request must initiate scene transfer");
        var wire = Protocol48.outbound(source);
        assertEquals(4684, wire.getOpcode());
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("FMPEKNIDLOP"), wire.getData());
    }

    @Test
    void mapRequestEntersActualPreparationRoomAndStartsSceneHandshake() throws Exception {
        assertEquals(6994, Protocol48.opcode("RoleCombatEnterRestRoomReq"));
        var data = GameData.getDungeonDataMap().get(156);
        var pos = data.getStartPosition().clone();
        var rot = data.getStartRotation().clone();
        enter();
        assertEquals(48000, player.getSceneId());
        assertEquals(1, world.transfers);
        assertTrue(player.getPosition().equal3d(pos));
        assertTrue(player.getRotation().equal3d(rot));
        assertEquals(156, player.getScene().getDungeonManager().getDungeonData().getId());
        assertEquals(1004, player.getScene().getPrevScene());
        assertEquals(2, player.getScene().getPrevScenePoint());
        var notice = sceneNotice();
        assertEquals(48000, field(notice, 4));
        assertEquals(156, field(notice, 5));
        assertEquals(player.getEnterSceneToken(), field(notice, 11));
        assertTrue(player.getEnterSceneToken() > 0);
        assertEquals(Player.SceneLoadState.LOADING, player.getSceneLoadState());
        assertTrue(data.getStartPosition().equal3d(pos));
        assertTrue(data.getStartRotation().equal3d(rot));
    }

    @Test
    void knightsInteriorRetainsItsOwnReturnPoint() throws Exception {
        player.setSceneId(1004);
        player.setScene(world.scenes.get(1004));
        enter();
        sceneNotice();
        assertEquals(1004, player.getScene().getPrevScene());
        assertEquals(2, player.getScene().getPrevScenePoint());
    }

    @Test
    void repeatedRequestDoesNotReloadRoomOrOverwriteReturnLocation() throws Exception {
        enter();
        var token = player.getEnterSceneToken();
        enter();
        assertEquals(1, world.transfers);
        assertEquals(token, player.getEnterSceneToken());
        assertEquals(1004, player.getScene().getPrevScene());
    }

    @Test
    void rejectedTransferDoesNotCreateDungeonOrOverwriteScene() {
        world.reject = true;
        enter();
        assertEquals(3, player.getSceneId());
        assertNull(player.getScene().getDungeonManager());
        assertTrue(player.packets.isEmpty());
    }

    @Test
    void missingSceneDoesNotBeginBrokenTransfer() {
        var data = GameData.getSceneDataMap().remove(48000);
        try {
            enter();
            assertEquals(0, world.transfers);
            assertEquals(3, player.getSceneId());
        } finally {
            GameData.getSceneDataMap().put(48000, data);
        }
    }

    @Test
    void preparationRoomDefaultPointsRemainVisible() throws Exception {
        var before = new ArrayList<Integer>(GameData.getScenePointIdList());
        GameData.getScenePointIdList().add(1);
        try {
            var packet = new PacketGetScenePointRsp(player, 48000);
            var model =
                    emu.grasscutter.net.proto.GetScenePointRspOuterClass.GetScenePointRsp.parseFrom(
                            packet.getData());
            assertTrue(model.getUnlockedPointListList().containsAll(List.of(2, 3, 4)));
            assertTrue(model.getUnhidePointListList().containsAll(List.of(2, 3, 4)));
        } finally {
            GameData.getScenePointIdList().clear();
            GameData.getScenePointIdList().addAll(before);
        }
    }

    @Test
    void missingSpawnDoesNotBeginBrokenTransfer() {
        var data = (TestDungeon) GameData.getDungeonDataMap().get(156);
        data.missing = true;
        try {
            enter();
            assertEquals(0, world.transfers);
            assertEquals(3, player.getSceneId());
        } finally {
            data.missing = false;
        }
    }
}
