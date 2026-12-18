package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.Message;
import emu.grasscutter.config.Configuration;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.*;
import emu.grasscutter.data.binout.routes.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.GroupSuiteNotifyOuterClass.GroupSuiteNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.*;
import emu.grasscutter.server.packet.send.PacketGroupSuiteNotify;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Scene100RecoveryV75Test {
    public static class TestPlayer extends Player {
        Position position;

        @Override
        public Position getPosition() {
            return position;
        }
    }

    public static class TestManager extends SceneScriptManager {
        SceneGroupInstance instance;

        TestManager() {
            super(null);
        }

        @Override
        public SceneGroupInstance getGroupInstanceById(int id) {
            return instance;
        }
    }

    public static class TestScene extends Scene {
        int sceneId;
        TestManager manager;
        List<BasePacket> packets;

        TestScene() {
            super(null, null);
        }

        @Override
        public int getId() {
            return sceneId;
        }

        @Override
        public SceneScriptManager getScriptManager() {
            return manager;
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            packets.add(packet);
        }
    }

    SceneNpcBornData previous;
    boolean questing;
    TestScene scene;
    TestPlayer player;
    List<SceneNpcBornEntry> entries;

    @BeforeEach
    void setup() throws Exception {
        if (ScriptLoader.getEngine() == null) ScriptLoader.init();
        previous = GameData.getSceneNpcBornData().get(100);
        questing = Configuration.GAME_OPTIONS.questing.enabled;
        Configuration.GAME_OPTIONS.questing.enabled = false;
        entries =
                JsonUtils.loadToClass(
                                Path.of("resources/BinOutput/Scene/SceneNpcBorn/scene100_npcborn.json"),
                                SceneNpcBornData.class)
                        .getBornPosList();
        scene = allocate(TestScene.class);
        scene.sceneId = 100;
        scene.manager = allocate(TestManager.class);
        scene.packets = new ArrayList<>();
        set(scene, Scene.class, "scriptManager", scene.manager);
        set(scene, Scene.class, "npcBornEntrySet", new HashSet<SceneNpcBornEntry>());
        player = allocate(TestPlayer.class);
    }

    @AfterEach
    void cleanup() {
        if (previous == null) GameData.getSceneNpcBornData().remove(100);
        else GameData.getSceneNpcBornData().put(100, previous);
        Configuration.GAME_OPTIONS.questing.enabled = questing;
    }

    void use(SceneNpcBornEntry entry) {
        var data = new SceneNpcBornData();
        data.setSceneId(100);
        data.setBornPosList(List.of(entry));
        data.setIndex(
                SceneIndexManager.buildIndex(3, data.getBornPosList(), e -> e.getPos().toPoint()));
        GameData.getSceneNpcBornData().put(100, data);
        player.position = entry.getPos().clone();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10})
    void realNpcEntriesProduceTheirAuthoredSuiteWithoutServerGroupScripts(int bornId)
            throws Exception {
        var entry = entries.stream().filter(e -> e.getId() == bornId).findFirst().orElseThrow();
        use(entry);
        scene.loadNpcForPlayerEnter(player);
        assertEquals(1, scene.packets.size());
        var packet = GroupSuiteNotify.parseFrom(scene.packets.get(0).getData());
        assertEquals(
                Map.of(entry.getGroupId(), entry.getSuiteIdList().get(0)), packet.getGroupMapMap());
        assertEquals(packet.getGroupMapMap(), nativeGroups(scene.packets.get(0)));
        // The normal scene tracking suppresses duplicate announcements; no entities or groups are
        // forged.
        scene.loadNpcForPlayerEnter(player);
        assertEquals(1, scene.packets.size());
        assertNull(scene.manager.instance);
    }

    private Map<Integer, Integer> nativeGroups(BasePacket packet) throws Exception {
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire, "The scene NPC notification must survive the real protocol bridge");
        assertEquals(25964, wire.getOpcode());
        var descriptor = schema("scene100-npc-suite-v75.pb").findMessageTypeByName("ECKDKCLFACN");
        var message = DynamicMessage.parseFrom(descriptor, wire.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        var result = new HashMap<Integer, Integer>();
        for (var item : (List<?>) message.getField(descriptor.findFieldByNumber(10))) {
            var entry = (Message) item;
            result.put(
                    (Integer) entry.getField(entry.getDescriptorForType().findFieldByNumber(1)),
                    (Integer) entry.getField(entry.getDescriptorForType().findFieldByNumber(2)));
        }
        return result;
    }

    @Test
    void groupSuiteNotificationReachesTheVerified4_8NpcReceiver() throws Exception {
        assertEquals(Map.of(610001020, 1), nativeGroups(new PacketGroupSuiteNotify(610001020, 1)));
    }

    @Test
    void questModePreservesTheOriginalStoryGates() {
        use(entries.get(0));
        Configuration.GAME_OPTIONS.questing.enabled = true;
        scene.loadNpcForPlayerEnter(player);
        assertTrue(scene.packets.isEmpty());
    }

    @Test
    void anExistingGroupWithADifferentActiveSuiteIsNotOverridden() throws Exception {
        use(entries.get(0));
        scene.manager.instance = allocate(SceneGroupInstance.class);
        scene.manager.instance.setActiveSuiteId(2);
        scene.loadNpcForPlayerEnter(player);
        assertTrue(scene.packets.isEmpty());
    }

    @Test
    void anExistingMatchingGroupStillUsesTheNormalPath() throws Exception {
        use(entries.get(0));
        scene.manager.instance = allocate(SceneGroupInstance.class);
        scene.manager.instance.setActiveSuiteId(1);
        scene.loadNpcForPlayerEnter(player);
        assertEquals(1, scene.packets.size());
    }

    @Test
    void unknownNpcIsNotActivatedByMatchingOnlyTheGroupId() {
        var entry = entries.get(0);
        entry.setConfigId(999999);
        use(entry);
        scene.loadNpcForPlayerEnter(player);
        assertTrue(scene.packets.isEmpty());
    }

    @Test
    void unknownBornIdIsNotActivated() {
        var entry = entries.get(0);
        entry.setId(999999);
        use(entry);
        scene.loadNpcForPlayerEnter(player);
        assertTrue(scene.packets.isEmpty());
    }

    @Test
    void mismatchedOrAmbiguousSuitesAreNotGuessed() {
        var entry = entries.get(0);
        entry.setSuiteIdList(List.of(2));
        use(entry);
        scene.loadNpcForPlayerEnter(player);
        assertTrue(scene.packets.isEmpty());
        entry.setSuiteIdList(List.of(1, 2));
        scene.loadNpcForPlayerEnter(player);
        assertTrue(scene.packets.isEmpty());
    }

    @Test
    void otherScenesDoNotUseTheScene100Fallback() {
        assertFalse(Scene100NpcRecovery48.allows(3, entries.get(0)));
        assertFalse(Scene100NpcRecovery48.allows(1004, entries.get(0)));
    }

    @Test
    void farAwayNpcsAreNotAnnounced() {
        use(entries.get(0));
        player.position = new Position(100000, 100000, 100000);
        scene.loadNpcForPlayerEnter(player);
        assertTrue(scene.packets.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1_-1", "-1_0", "0_-1", "0_0", "1_0"})
    void restoredClientRoutesKeepAllPointsPositionsAndDefaultTypes(String block) throws Exception {
        var path = Path.of("resources/BinOutput/LevelDesign/Routes/scene100_" + block + "_routes.json");
        var raw =
                JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonArray("routes");
        var routes = JsonUtils.loadToClass(path, SceneRoutes.class);
        assertEquals(100, routes.getSceneId());
        assertEquals(raw.size(), routes.getRoutes().length);
        for (int i = 0; i < raw.size(); i++) {
            var row = raw.get(i).getAsJsonObject();
            var route = routes.getRoutes()[i];
            assertEquals(row.get("_name").getAsString(), route.getName());
            var points = row.getAsJsonArray("_points");
            assertNotNull(route.getPoints());
            assertEquals(points.size(), route.getPoints().length);
            var expectedType =
                    row.has("type") ? RouteType.valueOf(row.get("type").getAsString()) : RouteType.OneWay;
            assertEquals(expectedType, route.getType());
            var proto = route.toProto();
            assertEquals(points.size(), proto.getRoutePointsCount());
            assertEquals(expectedType.getValue(), proto.getRouteType());
            for (int j = 0; j < points.size(); j++) {
                var pos = points.get(j).getAsJsonObject().getAsJsonObject("_pos");
                var decoded = route.getPoints()[j].getPos();
                assertNotNull(decoded);
                assertEquals(pos.has("x") ? pos.get("x").getAsFloat() : 0, decoded.getX());
                assertEquals(pos.has("y") ? pos.get("y").getAsFloat() : 0, decoded.getY());
                assertEquals(pos.has("z") ? pos.get("z").getAsFloat() : 0, decoded.getZ());
                assertEquals(decoded.toProto(), proto.getRoutePoints(j).getPosition());
            }
        }
    }

    @Test
    void legacyRouteFieldNamesRemainSupported() {
        var route =
                new Gson()
                        .fromJson(
                                "{\"localId\":1,\"name\":\"old\",\"points\":[{\"pos\":{\"x\":2,\"y\":3,\"z\":4}}]}",
                                Route.class);
        assertEquals("old", route.getName());
        assertEquals(new Position(2, 3, 4).toProto(), route.toProto().getRoutePoints(0).getPosition());
    }

    @Test
    void anOmittedZeroValuedRouteTypeMeansOneWay() {
        var route = new Gson().fromJson("{\"localId\":1,\"points\":[]}", Route.class);
        assertEquals(0, route.toProto().getRouteType());
    }
}
