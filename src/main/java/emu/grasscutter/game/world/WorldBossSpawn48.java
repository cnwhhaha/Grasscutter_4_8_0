package emu.grasscutter.game.world;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.scripts.data.SceneBlock;
import emu.grasscutter.scripts.data.SceneGroup;
import java.util.*;

/** Load original boss groups near players even when the distributed spatial grid omits them. */
public final class WorldBossSpawn48 {
    private List<WorldDataSystem.BossDefinition> definitions;
    private record HeldGroup(SceneGroup group, boolean previouslyHeld) {}
    private final Map<Integer, HeldGroup> held = new HashMap<>();
    private long nextCheck;

    public void tick(Scene scene) {
        if (scene.getWorld() == null || scene.getWorld().getServer() == null
                || !scene.getScriptManager().isInit() || scene.getPlayers().isEmpty()
                || System.currentTimeMillis() < nextCheck) return;
        nextCheck = System.currentTimeMillis() + 1000;
        if (definitions == null) definitions = scene.getWorld().getServer().getWorldDataSystem()
                .getWorldBossDefinitions().stream().filter(d -> d.sceneId() == scene.getId()).toList();
        for (var entry : definitions) {
            double distance = scene.getPlayers().stream()
                    .mapToDouble(p -> p.getPosition().computeDistance(entry.monster().pos)).min().orElse(Double.MAX_VALUE);
            if (distance > 250) {
                var old = held.remove(entry.group().id);
                if (old != null) old.group().dontUnload = old.previouslyHeld();
                continue;
            }
            if (distance > 150 || held.containsKey(entry.group().id)) continue;
            try {
                var manager = scene.getScriptManager();
                var group = manager.getGroupById(entry.group().id);
                if (group == null) {
                    // Use the authored Lua group; the synthetic block only repairs spatial indexing.
                    group = SceneGroup.of(entry.group().id).load(scene.getId());
                    group.block_id = group.id / 1000 % 10000;
                    group.pos = entry.monster().pos.clone();
                    var block = manager.getBlocks().get(group.block_id);
                    if (block == null) {
                        block = new SceneBlock();
                        block.id = group.block_id;
                        block.sceneId = scene.getId();
                        block.min = group.pos.clone().addX(-200).addZ(-200);
                        block.max = group.pos.clone().addX(200).addZ(200);
                        block.groups = new HashMap<>();
                        block.setLoaded(true);
                        manager.getBlocks().put(block.id, block);
                    }
                    var groups = new HashMap<>(block.groups);
                    groups.put(group.id, group);
                    block.groups = groups;
                    scene.onLoadGroup(List.of(group));
                    scene.onRegisterGroups();
                }
                held.put(group.id, new HeldGroup(group, group.dontUnload));
                group.dontUnload = true;
                Grasscutter.getLogger().debug("[WorldBoss] Loaded native group {} in scene {}", group.id, scene.getId());
            } catch (RuntimeException error) {
                Grasscutter.getLogger().warn("[WorldBoss] Could not load group {}: {}", entry.group().id, error.toString());
            }
        }
    }
}
