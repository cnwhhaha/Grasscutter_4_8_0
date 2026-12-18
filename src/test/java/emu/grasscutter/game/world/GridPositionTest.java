package emu.grasscutter.game.world;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.utils.JsonUtils;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;

class GridPositionTest {
    @Test
    void coordinatesAndWidthContributeToHash() {
        var origin = new GridPosition(0, 0, 20);
        assertNotEquals(origin.hashCode(), new GridPosition(1, 0, 20).hashCode());
        assertNotEquals(origin.hashCode(), new GridPosition(0, 1, 20).hashCode());
        assertNotEquals(origin.hashCode(), new GridPosition(0, 0, 40).hashCode());
        var hashes = new HashSet<Integer>();
        for (int x = -100; x < 100; x++) {
            for (int z = -100; z < 100; z++) hashes.add(new GridPosition(x, z, 20).hashCode());
        }
        assertTrue(hashes.size() > 6000, "Scene coordinates must not collapse into one bucket");
    }

    @Test
    void equalKeysStillMergeAndSurviveCacheSerialization() {
        var key = new GridPosition(-17, 23, 20);
        var parsed = new GridPosition(key.toString());
        assertEquals(key, parsed);
        assertEquals(key.hashCode(), parsed.hashCode());
        assertEquals(key, key.clone());
        var groups = new HashMap<GridPosition, Set<Integer>>();
        groups.computeIfAbsent(key, ignored -> new HashSet<>()).add(11);
        groups.computeIfAbsent(parsed, ignored -> new HashSet<>()).add(22);
        assertEquals(1, groups.size());
        assertEquals(Set.of(11, 22), groups.get(new GridPosition(-17, 23, 20)));
        var restored = JsonUtils.decode(JsonUtils.toJson(key), GridPosition.class);
        assertEquals(key, restored);
        assertEquals(key.hashCode(), restored.hashCode());
    }

    @Test
    void coldGridBuildHandlesManyDistinctCellsAndRepeatedEntities() {
        // The old implementation returns zero for every key. Fail before the
        // performance probe so a broken revision does not leave a spinning test.
        assertNotEquals(new GridPosition(1, 2, 20).hashCode(), new GridPosition(2, 2, 20).hashCode());
        assertTimeout(
                Duration.ofSeconds(5),
                () -> {
                    var groups = new HashMap<GridPosition, Set<Integer>>();
                    for (int pass = 0; pass < 4; pass++) {
                        for (int x = -150; x < 150; x++) {
                            for (int z = -150; z < 150; z++) {
                                groups
                                        .computeIfAbsent(new GridPosition(x, z, 20), ignored -> new HashSet<>())
                                        .add(pass);
                            }
                        }
                    }
                    assertEquals(90_000, groups.size());
                    assertTrue(groups.values().stream().allMatch(ids -> ids.equals(Set.of(0, 1, 2, 3))));
                });
    }
}
