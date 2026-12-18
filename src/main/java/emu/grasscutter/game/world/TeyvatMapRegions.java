package emu.grasscutter.game.world;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.player.Player;
import java.util.*;

/** Map switch entries are MapTag IDs, distinct from cities, scenes and statue areas. */
public final class TeyvatMapRegions {
    // The five countries present in 4.8: city ID -> MapTagDataConfigData ID.
    private static final Map<Integer, Integer> COUNTRY_TAGS =
            Map.of(1, 4, 2, 5, 3, 6, 4, 11, 5, 14);

    private TeyvatMapRegions() {}

    public static Set<Integer> unlockedTags(Player player) {
        var unlockedAreas = new HashSet<>(
                player.getUnlockedSceneAreas().getOrDefault(3, Set.of()));
        for (int point : player.getUnlockedScenePoints().getOrDefault(3, Set.of())) {
            var entry = GameData.getScenePointEntryById(3, point);
            if (entry != null) unlockedAreas.add(entry.getPointData().getAreaId());
        }

        var tags = new TreeSet<Integer>();
        tags.add(4); // Mondstadt is the client's default map entry.
        COUNTRY_TAGS.forEach((cityId, tagId) -> {
            var city = GameData.getCityDataMap().get(cityId.intValue());
            if (city != null && city.getAreaIdVec() != null
                    && city.getAreaIdVec().stream().anyMatch(unlockedAreas::contains)) {
                tags.add(tagId);
            }
        });
        return tags;
    }
}
