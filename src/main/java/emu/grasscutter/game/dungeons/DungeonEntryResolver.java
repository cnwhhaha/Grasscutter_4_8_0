package emu.grasscutter.game.dungeons;

import emu.grasscutter.data.GameData;
import java.util.*;

/** The handbook recommendation and the entrance panel must use the same current roster. */
public final class DungeonEntryResolver {
    private DungeonEntryResolver() {}

    public static List<Integer> dungeonIds(int sceneId, int pointId) {
        var entry = GameData.getScenePointEntryById(sceneId, pointId);
        if (entry == null || entry.getPointData() == null) return List.of();
        var point = entry.getPointData();
        point.updateDailyDungeon();
        var ids = new LinkedHashSet<Integer>();
        if (point.getDungeonIds() != null) Arrays.stream(point.getDungeonIds()).forEach(ids::add);
        // Weekly entrances keep their difficulty roster in DungeonEntry, rather than ScenePoint.
        if (ids.isEmpty()) {
            GameData.getDungeonEntryDataMap().values().stream()
                    .filter(d -> d.getSceneId() == sceneId && d.getDungeonEntryId() == pointId)
                    .filter(d -> d.getCooldownTipsDungeonId() != null)
                    .sorted(
                            Comparator.comparingInt(emu.grasscutter.data.excels.dungeon.DungeonEntryData::getId))
                    .forEach(d -> Arrays.stream(d.getCooldownTipsDungeonId()).forEach(ids::add));
        }
        return ids.stream().filter(GameData.getDungeonDataMap()::containsKey).toList();
    }
}
