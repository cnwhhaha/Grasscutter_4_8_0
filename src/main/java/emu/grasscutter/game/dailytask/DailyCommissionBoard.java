package emu.grasscutter.game.dailytask;

import dev.morphia.annotations.Entity;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.entity.EntityMonster;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.DailyTaskInfoOuterClass.DailyTaskInfo;
import emu.grasscutter.scripts.data.SceneGroup;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.FileUtils;
import java.nio.file.Files;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import lombok.Getter;

/** A persisted four-commission board. Only complete, supported combat groups are issued. */
@Getter
@Entity
public class DailyCommissionBoard {
    private long gameDay;
    private int cityId;
    private int scoreRewardId;
    private boolean scoreRewardTaken;
    private List<Task> tasks = new ArrayList<>();
    private static final Map<Integer, Optional<Position>> SUPPORTED = new ConcurrentHashMap<>();

    public static long day(Instant instant) {
        return instant.atZone(ZoneId.of("Asia/Shanghai")).minusHours(4).toLocalDate().toEpochDay();
    }

    public static boolean unlocked(Player player) {
        return player.getLevel() >= 12
                && (player.getPlayerProgress().isDailyTaskCitiesUnlocked()
                        || player.getProgressManager() != null
                                && player.getProgressManager().getOpenState(16) == 1);
    }

    /** Resolve resources without changing any shared scene/block instances. */
    public static Optional<Position> supportedPosition(DailyTaskData data) {
        if (data == null
                || !"DAILY_TASK_SCENE".equals(data.getType())
                || !"DAILY_FINISH_MONSTER_NUM".equals(data.getFinishType())
                || data.getFinishProgress() <= 0
                || data.getNewGroupVec() == null
                || data.getNewGroupVec().size() != 1) return Optional.empty();
        return SUPPORTED.computeIfAbsent(
                data.getId(),
                ignored -> {
                    int groupId = data.getNewGroupVec().get(0);
                    if (!Files.isRegularFile(
                            FileUtils.getScriptPath("Scene/3/scene3_group" + groupId + ".lua")))
                        return Optional.empty();
                    var group = SceneGroup.of(groupId).load(3);
                    if (group.init_config == null || group.suites == null || group.monsters == null)
                        return Optional.empty();
                    var suite = group.getSuiteByIndex(group.init_config.suite);
                    // Multi-wave/challenge commissions need additional lifecycle handling; don't issue
                    // a board containing tasks this server cannot finish.
                    if (suite == null
                            || suite.monsters.size() != data.getFinishProgress()
                            || !group.monsters.keySet().containsAll(suite.monsters)) return Optional.empty();
                    var monster = group.monsters.get(suite.monsters.get(0));
                    return monster == null || monster.pos == null
                            ? Optional.empty()
                            : Optional.of(monster.pos.clone());
                });
    }

    public synchronized boolean ensure(Player player, Instant now) {
        long today = day(now);
        if (!unlocked(player) || gameDay == today) return false;
        var level =
                GameData.getDailyTaskLevelDataMap().values().stream()
                        .filter(
                                d ->
                                        d.getMinPlayerLevel() <= player.getLevel()
                                                && d.getMaxPlayerLevel() >= player.getLevel())
                        .findFirst()
                        .orElse(null);
        if (level == null || !hasReward(level.getScorePreviewRewardId())) return false;
        int filter = player.getPlayerProgress().getDailyTaskFilterCity();
        var candidates =
                GameData.getDailyTaskDataMap().values().stream()
                        .filter(d -> d.getCityId() >= 1 && d.getCityId() <= 5)
                        .filter(d -> reward(d, level) > 0 && supportedPosition(d).isPresent())
                        .toList();
        var cities =
                candidates.stream()
                        .map(DailyTaskData::getCityId)
                        .distinct()
                        .filter(c -> candidates.stream().filter(d -> d.getCityId() == c).count() >= 4)
                        .sorted()
                        .toList();
        if (cities.isEmpty()) return false;
        int selected = cities.contains(filter) ? filter : cities.get(0);
        if (filter == 0)
            selected = cities.get(new Random(player.getUid() * 31L + today).nextInt(cities.size()));
        int chosen = selected;
        var pool = new ArrayList<>(candidates.stream().filter(d -> d.getCityId() == chosen).toList());
        pool.sort(Comparator.comparingInt(DailyTaskData::getId));
        Collections.shuffle(pool, new Random(player.getUid() * 31L + today));
        var next = new ArrayList<Task>();
        var groups = new HashSet<Integer>();
        for (var data : pool) {
            int groupId = data.getNewGroupVec().get(0);
            if (!groups.add(groupId)) continue;
            next.add(new Task(data.getId(), groupId, reward(data, level), data.getFinishProgress()));
            if (next.size() == 4) break;
        }
        if (next.size() != 4) return false;
        tasks = next;
        cityId = selected;
        scoreRewardId = level.getScorePreviewRewardId();
        scoreRewardTaken = false;
        gameDay = today;
        player.save();
        return true;
    }

    private static int reward(DailyTaskData data, DailyTaskLevelData level) {
        var rewards = GameData.getDailyTaskRewardDataMap().get(data.getTaskRewardId());
        int index = level.getId() - 1;
        if (rewards == null
                || rewards.getDropVec() == null
                || index < 0
                || index >= rewards.getDropVec().size()) return 0;
        int id = rewards.getDropVec().get(index).getPreviewRewardId();
        return hasReward(id) ? id : 0;
    }

    private static boolean hasReward(int id) {
        var reward = GameData.getRewardPreviewDataMap().get(id);
        return reward != null
                && reward.getPreviewItems() != null
                && reward.getPreviewItems().length > 0;
    }

    public int finishedCount() {
        return (int) getTasks().stream().filter(Task::isFinished).count();
    }

    public List<Task> getTasks() {
        if (tasks == null) tasks = new ArrayList<>();
        return tasks;
    }

    public synchronized void sync(Player player) {
        ensure(player, Instant.now());
        if (!unlocked(player)) return;
        // Initialize the progress-bar divisor even if resources cannot supply today's board.
        player.sendPacket(new PacketDailyTaskAttendanceNotify());
        if (gameDay != day(Instant.now())) return;
        player.sendPacket(new PacketDailyTaskDataNotify(this));
        player.sendPacket(new PacketWorldOwnerDailyTaskNotify(this));
    }

    public synchronized Set<Integer> activeGroups(Player player) {
        if (gameDay != day(Instant.now()) || player.getSceneId() != 3) return Set.of();
        var result = new HashSet<Integer>();
        for (var task : getTasks()) {
            var data = GameData.getDailyTaskDataMap().get(task.taskId);
            if (!task.finished
                    && supportedPosition(data)
                            .filter(p -> p.computeDistance(player.getPosition()) <= 180)
                            .isPresent()) result.add(task.groupId);
        }
        return result;
    }

    public synchronized boolean ownsGroup(int group) {
        return gameDay == day(Instant.now())
                && getTasks().stream().anyMatch(t -> !t.finished && t.groupId == group);
    }

    public synchronized void monsterDied(Player owner, EntityMonster monster) {
        if (monster.getScene().getId() != 3
                || gameDay != day(Instant.now())
                || monster.getMetaMonster() == null
                || monster.getPosition().computeDistance(owner.getPosition()) > 200) return;
        for (var task : getTasks()) {
            if (task.finished || task.groupId != monster.getGroupId()) continue;
            if (task.killedConfigs == null) task.killedConfigs = new HashSet<>();
            if (!task.killedConfigs.add(monster.getConfigId())) continue;
            task.progress = Math.min(task.finishProgress, task.killedConfigs.size());
            task.finished = task.progress >= task.finishProgress;
            owner.save();
            owner.sendPacket(new PacketDailyTaskProgressNotify(task));
            if (task.finished) {
                grant(owner, task.rewardId, ActionReason.DailyTaskHost);
                owner.getBattlePassManager().triggerMission(WatcherTriggerType.TRIGGER_DAILY_TASK, 0, 1);
                owner.setProperty(
                        PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM,
                        Math.min(
                                8, owner.getProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM) + 1));
                owner.save();
                sync(owner);
            }
        }
    }

    public synchronized boolean claimScoreReward(Player player) {
        ensure(player, Instant.now());
        if (!unlocked(player)
                || gameDay != day(Instant.now())
                || finishedCount() != 4
                || scoreRewardTaken
                || !hasReward(scoreRewardId)) return false;
        scoreRewardTaken = true;
        player.save();
        grant(player, scoreRewardId, ActionReason.DailyTaskScore);
        sync(player);
        return true;
    }

    private static void grant(Player player, int rewardId, ActionReason reason) {
        var reward = GameData.getRewardPreviewDataMap().get(rewardId);
        if (reward == null || reward.getPreviewItems() == null) return;
        player
                .getInventory()
                .addItems(
                        Arrays.stream(reward.getPreviewItems())
                                .map(item -> new GameItem(item.getId(), item.getCount()))
                                .toList(),
                        reason);
    }

    @Getter
    @Entity
    public static class Task {
        private int taskId;
        private int groupId;
        private int rewardId;
        private int finishProgress;
        private int progress;
        private boolean finished;
        private Set<Integer> killedConfigs = new HashSet<>();

        public Task() {}

        public Task(int task, int group, int reward, int finish) {
            taskId = task;
            groupId = group;
            rewardId = reward;
            finishProgress = finish;
        }

        public DailyTaskInfo toProto() {
            return DailyTaskInfo.newBuilder()
                    .setDailyTaskId(taskId)
                    .setRewardId(rewardId)
                    .setFinishProgress(finishProgress)
                    .setProgress(progress)
                    .setIsFinished(finished)
                    .build();
        }
    }
}
