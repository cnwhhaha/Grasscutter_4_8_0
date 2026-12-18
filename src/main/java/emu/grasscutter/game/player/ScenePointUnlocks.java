package emu.grasscutter.game.player;

import emu.grasscutter.data.GameData;
import emu.grasscutter.server.packet.send.*;
import java.util.*;

/** Full map-point unlock requested by the GM command, including hidden/special entries. */
public final class ScenePointUnlocks {
    private ScenePointUnlocks() {}

    public static Map<Integer, Set<Integer>> knownPoints() {
        var points = new TreeMap<Integer, Set<Integer>>();
        GameData.getScenePointsPerScene()
                .forEach(
                        (scene, ids) -> points.computeIfAbsent(scene, ignored -> new TreeSet<>()).addAll(ids));
        for (var entry : GameData.getScenePointEntryMap().values()) {
            points
                    .computeIfAbsent(entry.getSceneId(), ignored -> new TreeSet<>())
                    .add(entry.getPointData().getId());
        }
        // Independently recovered 4.8 client points missing from the server resource export.
        // Recharge Disk; Simulanka combat and Flyppy Hat. These are point IDs, not icon IDs.
        points.computeIfAbsent(3, ignored -> new TreeSet<>()).add(1344);
        points.computeIfAbsent(100, ignored -> new TreeSet<>()).addAll(Set.of(25, 27));
        return points;
    }

    public static void unlockAll(Player player) {
        player.getPlayerProgress().setAllScenePointsUnlocked(true);
        knownPoints().forEach((scene, ids) -> player.getUnlockedScenePoints(scene).addAll(ids));
        for (var entry : GameData.getScenePointEntryMap().values()) {
            int area = entry.getPointData().getAreaId();
            if (area > 0) player.getUnlockedSceneAreas(entry.getSceneId()).add(area);
        }
    }

    public static Set<Integer> visiblePoints(Player player, int sceneId) {
        var points = new TreeSet<>(player.getUnlockedScenePoints(sceneId));
        if (player.getPlayerProgress() != null
                && player.getPlayerProgress().isAllScenePointsUnlocked()) {
            points.addAll(GameData.getScenePointsPerScene().getOrDefault(sceneId, List.of()));
            for (var entry : GameData.getScenePointEntryMap().values()) {
                if (entry.getSceneId() == sceneId) points.add(entry.getPointData().getId());
            }
            if (sceneId == 3) points.add(1344);
            if (sceneId == 100) points.addAll(Set.of(25, 27));
        }
        return points;
    }

    public static void send(Player player) {
        for (int scene : knownPoints().keySet()) {
            player.sendPacket(new PacketScenePointUnlockNotify(scene, visiblePoints(player, scene)));
            player.sendPacket(new PacketGetScenePointRsp(player, scene));
            player.sendPacket(
                    new PacketSceneAreaUnlockNotify(scene, player.getUnlockedSceneAreas(scene)));
            player.unfreezeUnlockedScenePoints(scene);
        }
        player.sendPacket(new PacketPlayerWorldSceneInfoListNotify(player));
        player.sendPacket(new PacketQuestListUpdateNotify(player));
    }
}
