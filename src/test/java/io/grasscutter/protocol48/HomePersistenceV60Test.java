package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.mongodb.client.MongoClients;
import dev.morphia.Morphia;
import dev.morphia.mapping.MapperOptions;
import emu.grasscutter.game.home.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.SceneType;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.PacketHomeGetArrangementInfoRsp;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.*;

class HomePersistenceV60Test {
    static final String SCHEMA = "home-persistence-v60-4.8.pb";

    public static class HomePlayer extends Player {
        List<BasePacket> packets;
        TeamManager teams;
        HomeScene scene;

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public TeamManager getTeamManager() {
            return teams;
        }

        @Override
        public Scene getScene() {
            return scene;
        }
    }

    public static class SceneStub extends HomeScene {
        int editorEntries, editorLeaves;

        SceneStub() {
            super(null, null);
        }

        @Override
        public void removePlayer(Player player) {}

        @Override
        public void onEnterEditModeFinish() {
            editorEntries++;
        }

        @Override
        public void onLeaveEditMode() {
            editorLeaves++;
        }

        @Override
        public SceneType getSceneType() {
            return SceneType.SCENE_HOME_WORLD;
        }
    }

    public static class WorldStub extends HomeWorld {
        SavedHomeV60 saved;
        HomePlayer owner;
        SceneStub scene;
        List<Player> members;

        WorldStub() {
            super(null, null);
        }

        @Override
        public GameHome getHome() {
            return saved;
        }

        @Override
        public Player getHost() {
            return owner;
        }

        @Override
        public List<Player> getPlayers() {
            return members;
        }

        @Override
        public HomeScene getSceneById(int id) {
            return id == 2001 ? scene : null;
        }

        @Override
        public void broadcastPacket(BasePacket packet) {}
    }

    public static class SessionStub extends GameSession {
        HomePlayer player;

        SessionStub() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public void send(BasePacket packet) {
            player.sendPacket(packet);
        }
    }

    SavedHomeV60 home;
    HomePlayer player;
    WorldStub world;
    SessionStub session;

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(emu.grasscutter.Grasscutter.getConfig());
        home = allocate(SavedHomeV60.class);
        player = allocate(HomePlayer.class);
        world = allocate(WorldStub.class);
        world.owner = player;
        world.saved = home;
        world.members = new ArrayList<>(List.of(player));
        world.scene = allocate(SceneStub.class);
        player.scene = world.scene;
        player.teams = new TeamManager(player);
        player.packets = new ArrayList<>();
        player.setWorld(world);
        player.setCurHomeWorld(world);
        player.setSceneId(2001);
        player.setCurrentRealmId(1);
        set(player, Player.class, "nickname", "home-test");
        home.setPlayer(player);
        home.setSceneMap(new ConcurrentHashMap<>());
        home.setMainHouseMap(new ConcurrentHashMap<>());
        var item =
                HomeFurnitureItem.of()
                        .guid(200101003)
                        .furnitureId(373501)
                        .spawnPos(new Position(1, 2, 3))
                        .spawnRot(new Position(0, 90, 0))
                        .build();
        var block =
                HomeBlockItem.of()
                        .blockId(1)
                        .unlocked(true)
                        .deployFurnitureList(List.of())
                        .persistentFurnitureList(List.of(item))
                        .build();
        home.getSceneMap()
                .put(
                        2001,
                        HomeSceneItem.of()
                                .sceneId(2001)
                                .blockItems(new HashMap<>(Map.of(1, block)))
                                .bornPos(new Position())
                                .build());
        session = allocate(SessionStub.class);
        session.player = player;
    }

    @Test
    void eachSceneInitializationSuppliesTheSavedLayoutAgain() throws Exception {
        for (int visit = 0; visit < 2; visit++) {
            player.packets.clear();
            world.sendHomeSceneData(player);
            var packet =
                    player.packets.stream()
                            .filter(p -> p instanceof PacketHomeGetArrangementInfoRsp)
                            .findFirst()
                            .orElseThrow();
            var wire = Protocol48.outbound(packet);
            var response = parse(SCHEMA, "AOAHFMFCJJA", wire.getData());
            var layout = (com.google.protobuf.Message) ((List<?>) field(response, 8)).get(0);
            var block = (com.google.protobuf.Message) ((List<?>) field(layout, 11)).get(0);
            var furniture = (com.google.protobuf.Message) ((List<?>) field(block, 3)).get(0);
            assertEquals(200101003, field(furniture, 7));
        }
    }

    @Test
    void emptyLayoutQueryStillIncludesThePlayersCurrentScene() throws Exception {
        var packet = new PacketHomeGetArrangementInfoRsp(player, List.of());
        var model =
                HomeGetArrangementInfoRspOuterClass.HomeGetArrangementInfoRsp.parseFrom(packet.getData());
        assertEquals(1, model.getSceneArrangementInfoListCount());
        assertEquals(2001, model.getSceneArrangementInfoList(0).getSceneId());
    }

    @Test
    void savedPersistentWaypointsRemainTeleportable() {
        assertNotNull(home.getHomeSceneItem(2001).getTeleportPointPos(200101003));
        assertEquals(1, home.getHomeSceneItem(2001).getTeleportPointPos(200101003).getX());
    }

    @Test
    void savedFurnitureAndRotationSurviveRealBsonReload() throws Exception {
        try (var client =
                MongoClients.create(
                        "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100")) {
            var mapper =
                    Morphia.createDatastore(
                                    client, "home_codec_test", MapperOptions.builder().storeEmpties(true).build())
                            .getMapper();
            mapper.map(
                    HomeSceneItem.class,
                    HomeBlockItem.class,
                    HomeFurnitureItem.class,
                    HomeAnimalItem.class,
                    HomeNPCItem.class,
                    Position.class);
            var restored =
                    mapper.fromDocument(HomeSceneItem.class, mapper.toDocument(home.getHomeSceneItem(2001)));
            assertNotNull(restored.getTeleportPointPos(200101003));
            var furniture =
                    restored.toProto().getBlockArrangementInfoList(0).getPersistentFurnitureList(0);
            assertEquals(373501, furniture.getFurnitureId());
            assertEquals(90, furniture.getSpawnRot().getY());
        }
    }

    @Test
    void editRequestDoesNotRebuildTheClientSceneBeforeOpeningTheEditor() throws Exception {
        var req =
                HomeChangeEditModeReqOuterClass.HomeChangeEditModeReq.newBuilder()
                        .setIsEnterEditMode(true)
                        .build();
        new HandlerHomeChangeEditModeReq().handle(session, new byte[0], req.toByteArray());
        assertTrue(player.isInEditMode());
        assertFalse(
                player.packets.stream().anyMatch(p -> p instanceof PacketHomeGetArrangementInfoRsp));
    }

    @Test
    void leavingTheHomeAlwaysClearsEditorAndInitializationState() {
        player.setInEditMode(true);
        player.setHasSentInitPacketInHome(true);
        world.removePlayer(player);
        assertFalse(player.isInEditMode());
        assertFalse(player.isHasSentInitPacketInHome());
        assertNull(player.getWorld());
    }

    @Test
    void editorFinishUsesItsOwnHandlerAndNativeAcknowledgement() throws Exception {
        assertEquals(682, Protocol48.opcode("HomeEnterEditModeFinishReq"));
        assertEquals(0, Protocol48.opcode("HomeSceneInitFinishReq"));
        player.setInEditMode(true);
        new HandlerHomeEnterEditModeFinishReq().handle(session, new byte[0], new byte[0]);
        assertEquals(1, world.scene.editorEntries);
        assertFalse(player.isHasSentInitPacketInHome());
        var wire = Protocol48.outbound(player.packets.get(0));
        assertEquals(27105, wire.getOpcode());
        assertArrayEquals(new byte[0], wire.getData());
    }

    @Test
    void editorFinishOutsideAnAcceptedEditRequestGetsAnError() throws Exception {
        new HandlerHomeEnterEditModeFinishReq().handle(session, new byte[0], new byte[0]);
        assertEquals(0, world.scene.editorEntries);
        var wire = Protocol48.outbound(player.packets.get(0));
        assertEquals(27105, wire.getOpcode());
        assertEquals(
                List.of(emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_FAIL_VALUE * 1L),
                com.google.protobuf.UnknownFieldSet.parseFrom(wire.getData()).getField(1).getVarintList());
    }

    @Test
    void acceptingLayoutUpdatesTheBlockUnlockFlag() {
        var block = home.getHomeSceneItem(2001).getBlockItems().get(1);
        block.setUnlocked(false);
        block.update(
                HomeBlockArrangementInfoOuterClass.HomeBlockArrangementInfo.newBuilder()
                        .setBlockId(1)
                        .setIsUnlocked(true)
                        .build(),
                null);
        assertTrue(block.isUnlocked());
        assertTrue(block.toProto().getIsUnlocked());
    }
}
