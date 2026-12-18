package emu.grasscutter.game.dungeons;

import emu.grasscutter.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.data.excels.dungeon.*;
import emu.grasscutter.game.dungeons.handlers.DungeonBaseHandler;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.SceneType;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.send.PacketDungeonEntryInfoRsp;
import it.unimi.dsi.fastutil.ints.*;
import java.util.List;
import lombok.val;

public final class DungeonSystem extends BaseGameSystem {
    private static final BasicDungeonSettleListener basicDungeonSettleObserver =
            new BasicDungeonSettleListener();
    private final Int2ObjectMap<DungeonBaseHandler> passCondHandlers;

    public DungeonSystem(GameServer server) {
        super(server);

        this.passCondHandlers = new Int2ObjectOpenHashMap<>();
        this.registerHandlers();
    }

    public void registerHandlers() {
        this.registerHandlers(this.passCondHandlers, DungeonBaseHandler.class);
    }

    public <T> void registerHandlers(Int2ObjectMap<T> map, Class<T> clazz) {
        var handlerClasses = Grasscutter.reflector.getSubTypesOf(clazz);
        for (var obj : handlerClasses) {
            this.registerHandler(map, obj);
        }
    }

    public <T> void registerHandler(Int2ObjectMap<T> map, Class<? extends T> handlerClass) {
        try {
            DungeonValue opcode = handlerClass.getAnnotation(DungeonValue.class);

            if (opcode == null || opcode.value() == null) {
                return;
            }

            map.put(opcode.value().ordinal(), handlerClass.getDeclaredConstructor().newInstance());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Sends the entry info for the given dungeon point to the player.
     *
     * @param player The player to send the entry info to.
     * @param pointId The dungeon point ID.
     */
    public void sendEntryInfoFor(Player player, int pointId, int sceneId) {
        sendEntryInfoFor(
                player,
                List.of(
                        emu.grasscutter.net.proto.Uint32PairOuterClass.Uint32Pair.newBuilder()
                                .setKey(sceneId)
                                .setValue(pointId)
                                .build()));
    }

    public void sendEntryInfoFor(
            Player player, List<emu.grasscutter.net.proto.Uint32PairOuterClass.Uint32Pair> requested) {
        var points =
                new java.util.ArrayList<
                        emu.grasscutter.net.proto.DungeonEntryPointInfoOuterClass.DungeonEntryPointInfo>();
        for (var point : requested.stream().distinct().toList()) {
            int sceneId = point.getKey(), pointId = point.getValue();
            var ids =
                    new java.util.LinkedHashSet<>(
                            emu.grasscutter.net.proto48.RechargeDiskDetails48.dungeonsForEntry(
                                    player, sceneId, pointId));
            var entry = GameData.getScenePointEntryById(sceneId, pointId);
            if (sceneId == 3 && pointId == 1344 && ids.isEmpty()) continue;
            if (ids.isEmpty() && entry == null) continue;
            if (ids.isEmpty()) {
                ids.addAll(DungeonEntryResolver.dungeonIds(sceneId, pointId));
                ids.addAll(player.getQuestManager().questsForDungeon(entry));
            }
            ids.removeIf(id -> !GameData.getDungeonDataMap().containsKey(id));
            if (ids.isEmpty()) continue;
            var info =
                    emu.grasscutter.net.proto.DungeonEntryPointInfoOuterClass.DungeonEntryPointInfo
                            .newBuilder()
                            .setSceneId(sceneId)
                            .setPointId(pointId);
            ids.forEach(
                    id ->
                            info.addDungeonEntryList(
                                    emu.grasscutter.net.proto.DungeonEntryInfoOuterClass.DungeonEntryInfo.newBuilder()
                                            .setDungeonId(id)));
            points.add(info.build());
        }
        player.sendPacket(new PacketDungeonEntryInfoRsp(points));
    }

    public boolean triggerCondition(
            DungeonPassConfigData.DungeonPassCondition condition, int... params) {
        var handler = passCondHandlers.get(condition.getCondType().ordinal());

        if (handler == null) {
            Grasscutter.getLogger()
                    .debug("Could not trigger condition {} at {}", condition.getCondType(), params);
            return false;
        }

        return handler.execute(condition, params);
    }

    public boolean enterDungeon(Player player, int pointId, int dungeonId, boolean savePrevious) {
        DungeonData data = GameData.getDungeonDataMap().get(dungeonId);

        if (data == null) {
            return false;
        }
        Grasscutter.getLogger()
                .debug(
                        "{} ({}) is trying to enter dungeon {}.",
                        player.getNickname(),
                        player.getUid(),
                        dungeonId);

        var sceneId = data.getSceneId();
        var scene = player.getScene();
        if (savePrevious) scene.setPrevScene(scene.getId());

        if (player.getWorld().transferPlayerToScene(player, sceneId, data)) {
            scene = player.getScene();
            scene.setDungeonManager(new DungeonManager(scene, data));
            scene.addDungeonSettleObserver(basicDungeonSettleObserver);
        }

        if (savePrevious) scene.setPrevScenePoint(pointId);
        return true;
    }

    /** used in tower dungeons handoff */
    public boolean handoffDungeon(
            Player player, int dungeonId, List<DungeonSettleListener> dungeonSettleListeners) {
        DungeonData data = GameData.getDungeonDataMap().get(dungeonId);

        if (data == null) {
            return false;
        }
        Grasscutter.getLogger()
                .info(
                        "{}({}) is trying to enter tower dungeon {}",
                        player.getNickname(),
                        player.getUid(),
                        dungeonId);

        if (player.getWorld().transferPlayerToScene(player, data.getSceneId(), data)) {
            var scene = player.getScene();
            var dungeonManager = new DungeonManager(scene, data);
            dungeonManager.setTowerDungeon(true);
            scene.setDungeonManager(dungeonManager);
            dungeonSettleListeners.forEach(scene::addDungeonSettleObserver);
        }
        return true;
    }

    public void exitDungeon(Player player) {
        Scene scene = player.getScene();

        if (scene == null || scene.getSceneType() != SceneType.SCENE_DUNGEON) {
            return;
        }

        // Get previous scene
        int prevScene =
                scene.getId() == 48000 ? 1004 : scene.getPrevScene() > 0 ? scene.getPrevScene() : 3;

        // Get previous position
        val dungeonManager = scene.getDungeonManager();
        DungeonData dungeonData = dungeonManager != null ? dungeonManager.getDungeonData() : null;
        Position prevPos = new Position(GameConstants.START_POSITION);

        if (dungeonData != null || scene.getId() == 48000) {
            ScenePointEntry entry =
                    GameData.getScenePointEntryById(
                            prevScene, scene.getId() == 48000 ? 2 : scene.getPrevScenePoint());

            if (entry != null) {
                prevPos.set(entry.getPointData().getTranPos());
            }
            if (dungeonManager != null && !dungeonManager.isFinishedSuccessfully()) {
                dungeonManager.quitDungeon();
            }

            if (dungeonManager != null) dungeonManager.unsetTrialTeam(player);
        }
        // clean temp team if it has
        if (!player.getTeamManager().cleanTemporaryTeam()) {
            // no temp team. Will use real current team, but check
            // for any dead avatar to prevent switching into them.
            player.getTeamManager().checkCurrentAvatarIsAlive(null);
        }
        player.getTowerManager().clearEntry();
        if (dungeonManager != null) dungeonManager.setTowerDungeon(false);

        // Transfer player back to world after a small delay.
        // This wait is important for avoiding double teleports,
        // which specifically happen when player quits a dungeon
        // by teleporting to map waypoints.
        // From testing, 200ms seem reasonable.
        player.getWorld().queueTransferPlayerToScene(player, prevScene, prevPos, 200);
    }

    public void restartDungeon(Player player) {
        var scene = player.getScene();
        var dungeonManager = scene.getDungeonManager();
        var dungeonData = dungeonManager.getDungeonData();
        var sceneId = dungeonData.getSceneId();

        // Forward over previous scene and scene point
        var prevScene = scene.getPrevScene();
        var pointId = scene.getPrevScenePoint();

        // Destroy then create scene again to reinitialize script state
        scene.getPlayers().forEach(scene::removePlayer);
        if (player.getWorld().transferPlayerToScene(player, sceneId, dungeonData)) {
            scene = player.getScene();
            scene.setPrevScene(prevScene);
            scene.setPrevScenePoint(pointId);
            scene.setDungeonManager(new DungeonManager(scene, dungeonData));
            scene.addDungeonSettleObserver(basicDungeonSettleObserver);
        }
    }
}
