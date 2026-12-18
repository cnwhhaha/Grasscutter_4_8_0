package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.battlepass.*;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.*;
import emu.grasscutter.scripts.data.ScriptArgs;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;

class UiButtonsV65Test {
    static final String SCHEMA = "ui-v65-4.8.pb";
    static final Gson JSON = new Gson();
    static final Gson SAVED =
            new GsonBuilder()
                    .setExclusionStrategies(
                            new ExclusionStrategy() {
                                public boolean shouldSkipField(FieldAttributes field) {
                                    return field.getAnnotation(dev.morphia.annotations.Transient.class) != null;
                                }

                                public boolean shouldSkipClass(Class<?> type) {
                                    return false;
                                }
                            })
                    .create();
    final RewardButtonsV64Test env = new RewardButtonsV64Test();
    Map<Integer, BattlePassMissionData> saved;

    @BeforeEach
    void setup() throws Exception {
        env.setup();
        set(env.player, Player.class, "codex", new PlayerCodex(env.player));
        saved = new HashMap<>(GameData.getBattlePassMissionDataMap());
        GameData.getBattlePassMissionDataMap().clear();
        for (var row :
                JsonParser.parseString(
                                Files.readString(
                                        Path.of("resources/ExcelBinOutput/BattlePassMissionExcelConfigData.json")))
                        .getAsJsonArray()) {
            var data = JSON.fromJson(row, BattlePassMissionData.class);
            data.onLoad();
            GameData.getBattlePassMissionDataMap().put(data.getId(), data);
        }
    }

    @AfterEach
    void cleanup() {
        GameData.getBattlePassMissionDataMap().clear();
        GameData.getBattlePassMissionDataMap().putAll(saved);
        env.restore();
    }

    @Test
    void nativeMissionHasMaximumPointsAndCorrectCategory() throws Exception {
        var counts = new int[3];
        for (var data : GameData.getBattlePassMissionDataMap().values()) {
            if (!data.isValidRefreshType()) continue;
            var actual =
                    parse(
                            SCHEMA,
                            "LAMMFENODFG",
                            Protocol48.outbound("BattlePassMission", data.toProto().toByteArray()));
            int type = (int) field(actual, 1);
            counts[type]++;
            assertEquals(data.getProgress(), field(actual, 4));
            assertTrue((int) field(actual, 4) > 0);
            assertEquals(data.getAddPoint(), field(actual, 13));
            assertEquals(data.getId(), field(actual, 12));
            if (type == 2) assertEquals(4700, data.getScheduleId());
        }
        assertArrayEquals(new int[] {4, 14, 9}, counts);
    }

    @Test
    void scheduleKeepsPcPlatformExperienceAndCycle() throws Exception {
        var model =
                BattlePassScheduleOuterClass.BattlePassSchedule.newBuilder()
                        .setPaidPlatformFlags(2)
                        .setPoint(350)
                        .setCurCyclePoints(8700)
                        .setLevel(9)
                        .setScheduleId(4700)
                        .setCurCycle(BattlePassCycleOuterClass.BattlePassCycle.newBuilder().setCycleIdx(3))
                        .build();
        var actual =
                parse(
                        SCHEMA, "BKENNADPJJH", Protocol48.outbound("BattlePassSchedule", model.toByteArray()));
        assertEquals(2, field(actual, 9));
        assertEquals(350, field(actual, 3));
        assertEquals(8700, field(actual, 8));
        assertEquals(3, field((Message) field(actual, 14), 2));
    }

    @Test
    void missionPointsRouteAndCannotBeClaimedTwice() throws Exception {
        env.router.registerPacketHandler(HandlerTakeBattlePassMissionPointReq.class);
        var data = GameData.getBattlePassMissionDataMap().get(72001);
        var mission = env.player.battlepass.loadMissionById(data.getId());
        mission.setStatus(BattlePassMissionStatus.MISSION_STATUS_FINISHED);
        var req = message(SCHEMA, "IPNABNPNKHP");
        req.addRepeatedField(req.getDescriptorForType().findFieldByNumber(13), data.getId());
        env.router.handle(env.session, 27041, new byte[0], req.build().toByteArray());
        assertEquals(data.getAddPoint(), env.player.battlepass.getPoint());
        assertEquals(data.getAddPoint(), env.player.battlepass.getCyclePoints());
        var rsp =
                env.player.packets.stream()
                        .filter(PacketTakeBattlePassMissionPointRsp.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        var wire = Protocol48.outbound(rsp);
        assertEquals(22753, wire.getOpcode());
        assertEquals(List.of(data.getId()), field(parse(SCHEMA, "CLPFEAEDIBB", wire.getData()), 3));
        env.router.handle(env.session, 27041, new byte[0], req.build().toByteArray());
        assertEquals(data.getAddPoint(), env.player.battlepass.getPoint());
    }

    @Test
    void weeklyResetHandlesEmptyAndDeletedMissionsAndClearsLimit() throws Exception {
        var pass = env.player.battlepass;
        pass.addPointsDirectly(300, true);
        pass.loadMissionById(-1);
        pass.resetDailyMissions();
        pass.resetWeeklyMissions();
        assertEquals(0, pass.getCyclePoints());
    }

    @Test
    void seasonPointsBypassWeeklyCapAndNeverRaiseLevelPastFifty() throws Exception {
        var pass = env.player.battlepass;
        set(pass, BattlePassManager.class, "level", 49);
        set(pass, BattlePassManager.class, "point", 900);
        pass.addPointsDirectly(2000, false);
        assertEquals(50, pass.getLevel());
        assertEquals(0, pass.getCyclePoints());
    }

    @Test
    void anchorBagRequestWithoutCoordinatesPlacesAtCurrentPosition() throws Exception {
        var item = env.anchorItem(2);
        env.route(24229, env.msg("HHBJCMMJBHK", 5, 220005));
        assertEquals(0, field(env.reply(PacketWidgetDoBagRsp.class, 22606, "ICFKDDODPGD"), 2));
        assertNotNull(env.player.getPortableAnchor());
        assertEquals(1, item.getCount());
        assertTrue(env.player.getPosition().equal3d(env.player.getPortableAnchor().getPosition()));
    }

    @Test
    void coordinateFreeAnchorStillRejectsDungeonAndDoesNotConsume() throws Exception {
        var item = env.anchorItem(1);
        env.player.scene.type = SceneType.SCENE_DUNGEON;
        env.route(24229, env.msg("HHBJCMMJBHK", 5, 220005));
        assertNotEquals(0, field(env.reply(PacketWidgetDoBagRsp.class, 22606, "ICFKDDODPGD"), 2));
        assertNull(env.player.getPortableAnchor());
        assertEquals(1, item.getCount());
    }

    @Test
    void immediateBookPickupUnlocksOnceAndDoesNotCreateInventoryStack() throws Exception {
        ItemData book = null;
        for (var row :
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/MaterialExcelConfigData.json")))
                        .getAsJsonArray()) {
            if (row.getAsJsonObject().get("id").getAsInt() == 100178) {
                book = JSON.fromJson(row, ItemData.class);
                break;
            }
        }
        assertNotNull(book);
        book.onLoad();
        GameData.getItemDataMap().put(book.getId(), book);
        assertTrue(env.player.inventory.addItem(new GameItem(book, 1), ActionReason.Gather));
        assertTrue(env.player.getCodex().getUnlockedBook().contains(50001001));
        assertNull(env.player.inventory.getItemById(book.getId()));
        var update =
                env.player.packets.stream()
                        .filter(PacketCodexDataUpdateNotify.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        var actual = parse(SCHEMA, "EHGEPDPEOCD", Protocol48.outbound(update).getData());
        assertEquals(50001001, field(actual, 4));
        assertTrue(env.player.inventory.addItem(new GameItem(book, 1), ActionReason.Gather));
        assertEquals(1, env.player.getCodex().getUnlockedBook().size());
        assertEquals(
                1,
                env.player.packets.stream().filter(PacketCodexDataUpdateNotify.class::isInstance).count());
    }

    public static class TestScripts extends SceneScriptManager {
        TestScripts() {
            super(null);
        }

        @Override
        public Future<?> callEvent(ScriptArgs args) {
            return CompletableFuture.completedFuture(null);
        }
    }

    public static class TestScene extends RewardButtonsV64Test.TestScene {
        TestScripts scripts;

        @Override
        public int getId() {
            return 3;
        }

        @Override
        public Map<Integer, GameEntity> getEntities() {
            return entities;
        }

        @Override
        public SceneScriptManager getScriptManager() {
            return scripts;
        }

        @Override
        public void broadcastPacket(BasePacket packet) {}
    }

    public static class TestGadget extends EntityGadget {
        TestScene scene;
        GadgetData data;
        int state;

        TestGadget() {
            super(null, 0, null);
        }

        @Override
        public Scene getScene() {
            return scene;
        }

        @Override
        public GadgetData getGadgetData() {
            return data;
        }

        @Override
        public int getId() {
            return 77;
        }

        @Override
        public int getGroupId() {
            return 201004004;
        }

        @Override
        public int getConfigId() {
            return 4001;
        }

        @Override
        public int getGadgetId() {
            return 70800028;
        }

        @Override
        public void setState(int value) {
            state = value;
        }

        @Override
        public void updateState(int value) {
            state = value;
        }

        @Override
        public int getState() {
            return state;
        }
    }

    @Test
    void viewpointClickChangesStateAndSurvivesReload() throws Exception {
        var scene = allocate(TestScene.class);
        scene.world = env.player.world;
        scene.entities = new HashMap<>();
        scene.scripts = allocate(TestScripts.class);
        env.player.scene = scene;
        var gadget = allocate(TestGadget.class);
        gadget.scene = scene;
        gadget.data = JSON.fromJson("{\"id\":70800028,\"type\":\"ViewPoint\"}", GadgetData.class);
        gadget.buildContent();
        assertInstanceOf(GadgetViewPoint.class, gadget.getContent());
        scene.entities.put(77, gadget);
        env.router.registerPacketHandler(HandlerExecuteGadgetLuaReq.class);
        var req = message(SCHEMA, "PAJHDMNDBND", 12, 77);
        env.router.handle(env.session, 4586, new byte[0], req.build().toByteArray());
        assertEquals(203, gadget.state);
        assertTrue(env.player.getCodex().hasVisitedViewpoint(scene.getId(), 201004004, 4001));
        var reload = SAVED.fromJson(SAVED.toJson(env.player.getCodex()), PlayerCodex.class);
        assertTrue(reload.hasVisitedViewpoint(scene.getId(), 201004004, 4001));
    }

    @Test
    void bookCollectionIsSentAgainAfterLogin() throws Exception {
        env.player.getCodex().unlockBook(50001001);
        var savedCodex = SAVED.fromJson(SAVED.toJson(env.player.getCodex()), PlayerCodex.class);
        var player = new RewardButtonsV64Test.TestPlayer();
        player.packets = new ArrayList<>();
        set(player, Player.class, "codex", savedCodex);
        var packet = new PacketCodexDataFullNotify(player);
        var model = CodexDataFullNotifyOuterClass.CodexDataFullNotify.parseFrom(packet.getData());
        assertEquals(
                List.of(50001001),
                model.getTypeDataListList().stream()
                        .filter(x -> x.getTypeValue() == 5)
                        .findFirst()
                        .orElseThrow()
                        .getCodexIdListList());
    }

    @Test
    void resinMissionOnlyCountsResinSpending() {
        var system = new BattlePassSystem(env.session.server);
        var resin =
                GameData.getBattlePassMissionDataMap().values().stream()
                        .filter(
                                x ->
                                        x.isValidRefreshType()
                                                && x.getTriggerType() == WatcherTriggerType.TRIGGER_COST_MATERIAL
                                                && x.getMainParams().equals(Set.of(106)))
                        .findFirst()
                        .orElseThrow();
        system.triggerMission(env.player, WatcherTriggerType.TRIGGER_COST_MATERIAL, 202, 20);
        assertFalse(env.player.battlepass.hasMission(resin.getId()));
        system.triggerMission(env.player, WatcherTriggerType.TRIGGER_COST_MATERIAL, 106, 20);
        assertEquals(20, env.player.battlepass.loadMissionById(resin.getId()).getProgress());
    }
}
