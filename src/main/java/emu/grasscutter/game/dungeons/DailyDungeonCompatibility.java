package emu.grasscutter.game.dungeons;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.dungeon.DungeonData;
import emu.grasscutter.game.dungeons.challenge.WorldChallenge;
import emu.grasscutter.game.dungeons.challenge.trigger.ChallengeTrigger;
import emu.grasscutter.game.dungeons.enums.*;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.GadgetWorktop;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.scripts.constants.ScriptGadgetState;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.server.packet.send.PacketChallengeDataNotify;
import java.util.*;

/**
 * Compatibility encounter for daily material domains whose distributed Lua is incomplete.
 * Uses the configured preview enemy roster, not invented original waves.
 * Complete native scripts, event dungeons and the Abyss never use this path.
 */
public class DailyDungeonCompatibility {
    private final DungeonManager manager;
    private final Scene scene;
    private final boolean needed;
    private final SceneGroup group;
    private final Set<Integer> alive = new HashSet<>();
    private EntityGadget key;
    private EntityGadget tree;
    private boolean entered;
    private Position entry;
    private Position rotation;

    public DailyDungeonCompatibility(DungeonManager manager) {
        this.manager = manager;
        this.scene = manager.getScene();
        this.needed = isMaterialDomain(manager.getDungeonData()) && !hasNativeChallengeObjects(scene);
        this.group = SceneGroup.of(200_000_000 + scene.getId() * 1000 + 999);
        group.monsters = new HashMap<>();
    }

    public static boolean isMaterialDomain(DungeonData data) {
        return data != null && data.getType() == DungeonType.DUNGEON_DAILY_FIGHT
                && switch (data.getSubType()) {
                    case DUNGEON_SUB_TALENT, DUNGEON_SUB_WEAPON, DUNGEON_SUB_RELIQUARY -> true;
                    default -> false;
                };
    }

    public static boolean hasNativeChallengeObjects(Scene scene) {
        boolean key = false, tree = false;
        // Inspect later suites and dynamic groups too; delayed spawning is not missing Lua.
        for (var block : scene.getScriptManager().getBlocks().values()) {
            scene.getScriptManager().loadBlockFromScript(block);
            for (var group : block.groups.values()) {
                group.load(scene.getId());
                if (group.gadgets == null) continue;
                for (var gadget : group.gadgets.values()) {
                    key |= gadget.gadget_id == 70360010;
                    var data = GameData.getGadgetDataMap().get(gadget.gadget_id);
                    tree |= data != null && data.getType() == emu.grasscutter.game.props.EntityType.RewardStatue;
                }
            }
        }
        // Never put a second controller over a partially supplied native encounter.
        return key || tree;
    }

    public synchronized void ensureEntry() {
        if (!needed || entered) return;
        var config = scene.getScriptManager().getConfig();
        if (config == null || config.born_pos == null) return;
        var roster = manager.getDungeonData().getPreviewMonsterList();
        if (roster == null || roster.length == 0
                || Arrays.stream(roster).anyMatch(id -> !GameData.getMonsterDataMap().containsKey(id))) {
            entered = true;
            Grasscutter.getLogger().warn("Daily domain {} has neither complete Lua nor a usable preview roster",
                    manager.getDungeonData().getId());
            return;
        }
        entered = true;
        entry = config.born_pos.clone();
        rotation = config.born_rot == null ? new Position() : config.born_rot.clone();
        spawnKey();
        Grasscutter.getLogger().info("Daily domain {} uses preview-roster compatibility challenge ({} enemies)",
                manager.getDungeonData().getId(), roster.length);
    }

    private void spawnKey() {
        if (key != null || tree != null) return;
        key = createGadget(70360010, entry.clone().addX(2), 990001, ScriptGadgetState.GearStop);
        key.buildContent();
        if (!(key.getContent() instanceof GadgetWorktop worktop))
            throw new IllegalStateException("Missing daily challenge worktop definition");
        worktop.addWorktopOptions(new int[]{7});
        worktop.setOnSelectWorktopOptionEvent((gadget, option) -> {
            if (option == 7) start();
            return false;
        });
        scene.addEntity(key);
    }

    protected EntityGadget createGadget(int id, Position pos, int configId, int state) {
        var gadget = new EntityGadget(scene, id, pos, rotation);
        gadget.setGroupId(group.id); gadget.setConfigId(configId);
        gadget.setState(state);
        return gadget;
    }

    protected EntityMonster createMonster(int id, Position pos, int configId) {
        var monster = new EntityMonster(scene, GameData.getMonsterDataMap().get(id), pos, rotation,
                manager.getLevelForMonster(id));
        monster.setGroupId(group.id); monster.setConfigId(configId);
        return monster;
    }

    private synchronized void start() {
        if (key == null || tree != null || !alive.isEmpty() || manager.isFinishedSuccessfully()) return;
        var roster = manager.getDungeonData().getPreviewMonsterList();
        var enemies = new ArrayList<EntityMonster>();
        group.monsters.clear();
        for (int i = 0; i < roster.length; i++) {
            // Use the known spawn floor rather than claiming missing native arena coordinates.
            double angle = 2 * Math.PI * i / roster.length;
            var pos = entry.clone().addX((float)(3 * Math.cos(angle)))
                    .addZ((float)(3 * Math.sin(angle)) - 5);
            var enemy = createMonster(roster[i], pos, 991000 + i);
            var definition = new SceneMonster(); definition.config_id = enemy.getConfigId();
            group.monsters.put(definition.config_id, definition);
            enemies.add(enemy); alive.add(enemy.getId());
        }
        scene.removeEntity(key, VisionType.VISION_TYPE_REMOVE); key = null;
        var trigger = new ChallengeTrigger() {
            @Override public void onBegin(WorldChallenge challenge) {
                scene.broadcastPacket(new PacketChallengeDataNotify(challenge, 1, 0));
            }
            @Override public void onMonsterDeath(WorldChallenge challenge, EntityMonster monster) {
                synchronized (DailyDungeonCompatibility.this) {
                    if (!alive.remove(monster.getId())) return;
                    scene.broadcastPacket(new PacketChallengeDataNotify(challenge, 1, challenge.increaseScore()));
                    if (alive.isEmpty()) challenge.done();
                }
            }
            @Override public void onFinish(WorldChallenge challenge) {
                synchronized (DailyDungeonCompatibility.this) {
                    alive.clear();
                    if (challenge.isSuccess() && manager.isFinishedSuccessfully()) spawnReward();
                    else spawnKey();
                }
            }
        };
        var challenge = new WorldChallenge(scene, group, 1, 1,
                List.of(roster.length, group.id), 0, roster.length, List.of(trigger));
        scene.setChallenge(challenge);
        challenge.start();
        scene.addEntities(enemies);
    }

    private void spawnReward() {
        if (tree != null) return;
        // Retain DungeonManager's success, resin and repeat-claim checks.
        tree = createGadget(70340012, entry.clone().addX(2), 990002, ScriptGadgetState.StatueActive);
        tree.buildContent();
        scene.addEntity(tree);
    }
}
