package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.game.home.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.HomeTransferReqOuterClass.HomeTransferReq;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.SceneConfig;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.HandlerHomeTransferReq;
import java.util.*;
import org.junit.jupiter.api.*;

class HomeTransferV59ProtocolTest {
    static final String SCHEMA = "home-transfer-4.8.pb";

    public static class TestScripts extends SceneScriptManager {
        SceneConfig config;

        TestScripts() {
            super(null);
        }

        @Override
        public SceneConfig getConfig() {
            return config;
        }
    }

    public static class TestScene extends HomeScene {
        TestScripts scripts;

        TestScene() {
            super(null, null);
        }

        @Override
        public SceneScriptManager getScriptManager() {
            return scripts;
        }
    }

    public static class TestWorld extends HomeWorld {
        GameHome home;
        TestScene outdoor;
        int targetScene, transfers;
        Position targetPos;

        TestWorld() {
            super(null, null);
        }

        @Override
        public GameHome getHome() {
            return home;
        }

        @Override
        public int getActiveOutdoorSceneId() {
            return 2001;
        }

        @Override
        public int getActiveIndoorSceneId() {
            return 2201;
        }

        @Override
        public HomeScene getSceneById(int id) {
            return id == 2001 ? outdoor : null;
        }

        @Override
        public boolean transferPlayerToScene(Player player, int id, Position pos) {
            transfers++;
            targetScene = id;
            targetPos = pos;
            return true;
        }
    }

    public static class Session extends GameSession {
        Player player;

        Session() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public void send(BasePacket packet) {}
    }

    TestWorld world;
    Player player;
    Session session;

    @BeforeEach
    void setup() throws Exception {
        world = allocate(TestWorld.class);
        world.home = allocate(GameHome.class);
        world.outdoor = allocate(TestScene.class);
        world.outdoor.scripts = allocate(TestScripts.class);
        player = allocate(Player.class);
        player.setWorld(world);
        player.setCurHomeWorld(world);
        player.setCurrentRealmId(1);
        world.home.setPlayer(player);
        world.home.setSceneMap(
                new java.util.concurrent.ConcurrentHashMap<>(
                        Map.of(2001, scene(2001, 41, new Position(1, 2, 3)))));
        world.home.setMainHouseMap(
                new java.util.concurrent.ConcurrentHashMap<>(
                        Map.of(2001, scene(2201, 42, new Position(4, 5, 6)))));
        set(player, Player.class, "sceneId", 2201);
        session = allocate(Session.class);
        session.player = player;
    }

    static HomeSceneItem scene(int id, int guid, Position pos) {
        var furniture = HomeFurnitureItem.of().furnitureId(373501).guid(guid).spawnPos(pos).build();
        var block = HomeBlockItem.of().deployFurnitureList(List.of(furniture)).build();
        return HomeSceneItem.of()
                .sceneId(id)
                .bornPos(new Position(10, 20, 30))
                .blockItems(Map.of(1, block))
                .build();
    }

    void send(int... fields) throws Exception {
        byte[] nativeBytes = message(SCHEMA, "NFGBFFAAFLP", fields).build().toByteArray();
        new HandlerHomeTransferReq()
                .handle(session, new byte[0], Protocol48.inbound("HomeTransferReq", nativeBytes));
    }

    @Test
    void nativeWaypointAndFlagsReachTheHandlerWithCorrectFields() throws Exception {
        assertEquals(1735, Protocol48.opcode("HomeTransferReq"));
        var req =
                HomeTransferReq.parseFrom(
                        Protocol48.inbound(
                                "HomeTransferReq",
                                message(SCHEMA, "NFGBFFAAFLP", 1, 71, 2, 1, 13, 1).build().toByteArray()));
        assertEquals(71, req.getGuid());
        assertTrue(req.getIsTransferToMainHousePoint());
        assertTrue(req.getIsTransferToSafePoint());
    }

    @Test
    void indoorPlayerCanTeleportToAnOutdoorWaypoint() throws Exception {
        send(1, 41);
        assertEquals(1, world.transfers);
        assertEquals(2001, world.targetScene);
        assertEquals(1, world.targetPos.getX());
    }

    @Test
    void outdoorPlayerCanTeleportToAnIndoorWaypoint() throws Exception {
        set(player, Player.class, "sceneId", 2001);
        send(1, 42);
        assertEquals(2201, world.targetScene);
        assertEquals(4, world.targetPos.getX());
    }

    @Test
    void mansionButtonReturnsToOutdoorEntranceFromInside() throws Exception {
        send(13, 1);
        assertEquals(2001, world.targetScene);
        assertEquals(10, world.targetPos.getX());
    }

    @Test
    void safePointHandlesMissingScriptConfig() throws Exception {
        send(2, 1);
        assertEquals(2001, world.targetScene);
        assertEquals(10, world.targetPos.getX());
    }

    @Test
    void staleWaypointAndRequestsOutsideTheHomeDoNotTeleport() throws Exception {
        send(1, 9999);
        assertEquals(0, world.transfers);
        player.setWorld(null);
        send(1, 41);
        assertEquals(0, world.transfers);
    }
}
