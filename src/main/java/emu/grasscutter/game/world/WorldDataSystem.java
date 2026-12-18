package emu.grasscutter.game.world;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.world.WorldLevelData;
import emu.grasscutter.game.entity.gadget.chest.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.InvestigationMonsterOuterClass;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.server.game.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.nio.file.Files;
import emu.grasscutter.utils.FileUtils;
import org.luaj.vm2.LuaError;

public class WorldDataSystem extends BaseGameSystem {
    private final Map<String, ChestInteractHandler> chestInteractHandlerMap; // chestType-Handler
    private final Map<String, SceneGroup> sceneInvestigationGroupMap; // <sceneId_groupId, Group>

    public WorldDataSystem(GameServer server) {
        super(server);
        this.chestInteractHandlerMap = new HashMap<>();
        this.sceneInvestigationGroupMap = new ConcurrentHashMap<>();

        loadChestConfig();
    }

    public synchronized void loadChestConfig() {
        // set the special chest first
        chestInteractHandlerMap.put("SceneObj_Chest_Flora", new BossChestInteractHandler());

        try {
            DataLoader.loadList("ChestReward.json", ChestReward.class)
                    .forEach(
                            reward ->
                                    reward
                                            .getObjNames()
                                            .forEach(
                                                    name ->
                                                            chestInteractHandlerMap.computeIfAbsent(
                                                                    name, x -> new NormalChestInteractHandler(reward))));
        } catch (Exception e) {
            Grasscutter.getLogger().error("Unable to load chest reward config.", e);
        }
    }

    public Map<String, ChestInteractHandler> getChestInteractHandlerMap() {
        return chestInteractHandlerMap;
    }

    public RewardPreviewData getRewardByBossId(int monsterId) {
        var investigationMonsterData =
                GameData.getInvestigationMonsterDataMap().values().parallelStream()
                        .filter(imd -> imd.getMonsterIdList() != null && !imd.getMonsterIdList().isEmpty())
                        .filter(imd -> imd.getMonsterIdList().contains(monsterId))
                        .findFirst();

        return investigationMonsterData
                .map(
                        monsterData -> GameData.getRewardPreviewDataMap().get(monsterData.getRewardPreviewId()))
                .orElse(null);
    }

    protected synchronized SceneGroup getInvestigationGroup(int sceneId, int groupId) {
        var key = sceneId + "_" + groupId;
        if (!sceneInvestigationGroupMap.containsKey(key)) {
            try {
                var group = SceneGroup.of(groupId).load(sceneId);
                sceneInvestigationGroupMap.putIfAbsent(key, group);
                return group;
            } catch (LuaError luaError) {
                Grasscutter.getLogger()
                        .error("failed to get investigationGroup {} in scene{}:", groupId, sceneId, luaError);
            }
        }
        return sceneInvestigationGroupMap.get(key);
    }

    public static int investigationScene(int preferredScene, int groupId) {
        // Enkanomiya and Chasm bosses share a city with the surface, but have their own scene.
        for (int candidate : new int[] {preferredScene, 3, 5, 6, 4}) {
            if (candidate > 0 && Files.isRegularFile(FileUtils.getResourcePath(
                    "Scripts/Scene/" + candidate + "/scene" + candidate + "_group" + groupId + ".lua")))
                return candidate;
        }
        return preferredScene;
    }

    public record BossDefinition(int sceneId, InvestigationMonsterData data, SceneGroup group,
            SceneMonster monster) {}

    public List<BossDefinition> getWorldBossDefinitions() {
        var result = new ArrayList<BossDefinition>();
        for (var data : GameData.getInvestigationMonsterDataMap().values()) {
            if (!"Boss".equals(data.getMonsterCategory()) || data.getGroupIdList() == null
                    || data.getMonsterIdList() == null) continue;
            var city = GameData.getCityDataMap().get(data.getCityId());
            if (city == null) continue;
            for (int id : data.getGroupIdList()) {
                int scene = investigationScene(city.getSceneId(), id);
                var group = getInvestigationGroup(scene, id);
                if (group == null || group.monsters == null) continue;
                var monster = group.monsters.values().stream()
                        .filter(m -> data.getMonsterIdList().contains(m.monster_id) && m.pos != null)
                        .min(Comparator.comparingInt(m -> m.config_id)).orElse(null);
                if (monster != null) result.add(new BossDefinition(scene, data, group, monster));
            }
        }
        return result;
    }

    public List<InvestigationMonsterOuterClass.InvestigationMonster> getWorldBosses(Player player) {
        return GameData.getInvestigationMonsterDataMap().values().stream()
                .filter(d -> "Boss".equals(d.getMonsterCategory()))
                .sorted(Comparator.comparingInt(InvestigationMonsterData::getId))
                .map(d -> getInvestigationMonster(player, d)).filter(Objects::nonNull).toList();
    }

    public int getMonsterLevel(SceneMonster monster, World world) {
        // Calculate level
        int level = monster.level;
        WorldLevelData worldLevelData = GameData.getWorldLevelDataMap().get(world.getWorldLevel());

        if (worldLevelData != null) {
            level = Math.max(level, worldLevelData.getMonsterLevel());
        }
        return level;
    }

    private InvestigationMonsterOuterClass.InvestigationMonster getInvestigationMonster(
            Player player, InvestigationMonsterData imd) {
        if (imd.getGroupIdList() == null || imd.getMonsterIdList() == null
                || imd.getGroupIdList().isEmpty() || imd.getMonsterIdList().isEmpty()) {
            return null;
        }

        var city = imd.getCityData() != null ? imd.getCityData() : GameData.getCityDataMap().get(imd.getCityId());
        if (city == null) return null;
        int sceneId = city.getSceneId(), groupId = 0;
        if (sceneId <= 0) return null;
        SceneGroup group = null;
        SceneMonster monster = null;
        for (int candidate : imd.getGroupIdList()) {
            int candidateScene = investigationScene(city.getSceneId(), candidate);
            var loaded = getInvestigationGroup(candidateScene, candidate);
            if (loaded == null || loaded.monsters == null) continue;
            var found = loaded.monsters.values().stream()
                    .filter(m -> imd.getMonsterIdList().contains(m.monster_id) && m.pos != null)
                    .min(Comparator.comparingInt(m -> m.config_id));
            if (found.isPresent()) {
                sceneId = candidateScene; groupId = candidate; group = loaded; monster = found.get(); break;
            }
        }
        if (monster == null) return null;
        int monsterId = monster.monster_id;

        var builder = InvestigationMonsterOuterClass.InvestigationMonster.newBuilder();

        builder
                .setId(imd.getId())
                .setCityId(imd.getCityId())
                .setSceneId(sceneId)
                .setGroupId(groupId)
                .setMonsterId(monsterId)
                .setLevel(getMonsterLevel(monster, player.getWorld()))
                .setIsAlive(true)
                .setNextRefreshTime(Integer.MAX_VALUE)
                .setRefreshInterval(Integer.MAX_VALUE)
                .setPos(monster.pos.toProto());

        if ("Boss".equals(imd.getMonsterCategory())) {
            var bossChest = group.searchBossChestInGroup();
            if (bossChest.isPresent()) {
                builder.setResin(bossChest.get().resin);
                builder.setMaxBossChestNum(bossChest.get().take_num);
            }
        }
        return builder.build();
    }

    public List<InvestigationMonsterOuterClass.InvestigationMonster> getInvestigationMonstersByCityId(
            Player player, int cityId) {
        var cityData = GameData.getCityDataMap().get(cityId);
        if (cityData == null) {
            Grasscutter.getLogger().warn("City not exist {}", cityId);
            return List.of();
        }

        return GameData.getInvestigationMonsterDataMap().values().stream()
                .filter(imd -> imd.getCityId() == cityId)
                .map(imd -> this.getInvestigationMonster(player, imd))
                .filter(Objects::nonNull)
                .toList();
    }
}
