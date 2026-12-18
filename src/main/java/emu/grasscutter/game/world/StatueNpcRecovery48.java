package emu.grasscutter.game.world;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.SceneNpcBornEntry;
import emu.grasscutter.game.player.Player;

/** Restore the client-owned goddess NPC when its server group has no instance. */
public final class StatueNpcRecovery48 {
    private StatueNpcRecovery48() {}

    public static boolean allows(Player player, int sceneId, SceneNpcBornEntry npc) {
        if (GAME_OPTIONS.questing.enabled
                || player == null
                || npc == null
                || npc.getSuiteIdList() == null
                || npc.getSuiteIdList().size() != 1
                || !Integer.valueOf(1).equals(npc.getSuiteIdList().get(0))) return false;
        for (var entry : GameData.getScenePointEntryMap().values()) {
            if (entry.getSceneId() != sceneId) continue;
            var point = entry.getPointData();
            if (point.getMaxSpringVolume() <= 0 || point.getNpcId() != npc.getConfigId()) continue;
            if (player.getUnlockedScenePoints(sceneId).contains(point.getId())
                    && player.getUnlockedSceneAreas(sceneId).contains(point.getAreaId())) return true;
        }
        return false;
    }
}
