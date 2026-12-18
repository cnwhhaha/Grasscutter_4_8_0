package emu.grasscutter.game.battlepass;

import dev.morphia.annotations.*;
import emu.grasscutter.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.net.proto.BattlePassCycleOuterClass.BattlePassCycle;
import emu.grasscutter.net.proto.BattlePassRewardTakeOptionOuterClass.BattlePassRewardTakeOption;
import emu.grasscutter.net.proto.BattlePassScheduleOuterClass.BattlePassSchedule;
import emu.grasscutter.net.proto.BattlePassUnlockStatusOuterClass.BattlePassUnlockStatus;
import emu.grasscutter.server.packet.send.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import lombok.Getter;
import org.bson.types.ObjectId;

@Entity(value = "battlepass", useDiscriminator = false)
public class BattlePassManager extends BasePlayerDataManager {
    public static final int CURRENT_SCHEDULE_ID = 4700;
    @Id @Getter private ObjectId id;

    @Indexed private int ownerUid;
    @Getter private int point;
    @Getter private int cyclePoints; // Weekly maximum cap
    @Getter private int level;

    @Getter private boolean viewed;
    private boolean paid;

    private Map<Integer, BattlePassMission> missions;
    private Map<Integer, BattlePassReward> takenRewards;

    @Deprecated // Morphia only
    public BattlePassManager() {}

    public BattlePassManager(Player player) {
        super(player);
        this.ownerUid = player.getUid();
    }

    public void setPlayer(Player player) {
        this.player = player;
        this.ownerUid = player.getUid();
    }

    public void updateViewed() {
        if (this.viewed) return;
        this.viewed = true;
        this.save();
    }

    public boolean setLevel(int level) {
        if (level >= 0 && level <= GameConstants.BATTLE_PASS_MAX_LEVEL) {
            this.level = level;
            this.point = 0;
            this.player.sendPacket(new PacketBattlePassCurScheduleUpdateNotify(this.player));
            return true;
        }
        return false;
    }

    public void addPoints(int points) {
        this.addPointsDirectly(points, false);

        this.player.sendPacket(new PacketBattlePassCurScheduleUpdateNotify(player));
        this.save();
    }

    public void addPointsDirectly(int points, boolean isWeekly) {
        int amount = points;

        if (isWeekly) {
            amount = Math.min(amount, GameConstants.BATTLE_PASS_POINT_PER_WEEK - this.cyclePoints);
        }

        if (amount <= 0) {
            return;
        }

        this.point += amount;
        if (isWeekly) this.cyclePoints += amount;

        if (this.point >= GameConstants.BATTLE_PASS_POINT_PER_LEVEL
                && this.getLevel() < GameConstants.BATTLE_PASS_MAX_LEVEL) {
            int levelups = Math.floorDiv(this.point, GameConstants.BATTLE_PASS_POINT_PER_LEVEL);

            // Make sure player cant go above max BP level
            levelups = Math.min(levelups, GameConstants.BATTLE_PASS_MAX_LEVEL - this.level);

            // Set new points after level up
            this.point = this.point - (levelups * GameConstants.BATTLE_PASS_POINT_PER_LEVEL);
            this.level += levelups;
        }
    }

    public Map<Integer, BattlePassMission> getMissions() {
        if (this.missions == null) this.missions = new HashMap<>();
        return this.missions;
    }

    // Will return a new empty mission if the mission id is not found
    public BattlePassMission loadMissionById(int id) {
        return getMissions().computeIfAbsent(id, i -> new BattlePassMission(i));
    }

    public boolean hasMission(int id) {
        return getMissions().containsKey(id);
    }

    public boolean isPaid() {
        // ToDo: Change this when we actually support unlocking "paid" BP.
        return true;
    }

    public Map<Integer, BattlePassReward> getTakenRewards() {
        if (this.takenRewards == null) this.takenRewards = new HashMap<>();
        return this.takenRewards;
    }

    // Mission triggers
    public void triggerMission(WatcherTriggerType triggerType) {
        getPlayer().getServer().getBattlePassSystem().triggerMission(getPlayer(), triggerType);
    }

    public void triggerMission(WatcherTriggerType triggerType, int param, int progress) {
        if (triggerType == WatcherTriggerType.TRIGGER_DO_FORGE
                || triggerType == WatcherTriggerType.TRIGGER_WORLD_BOSS_REWARD
                || triggerType == WatcherTriggerType.TRIGGER_OPEN_BLOSSOM_CHEST
                || triggerType == WatcherTriggerType.TRIGGER_AVATAR_EXPEDITION)
            emu.grasscutter.game.player.InvestigationProgress50.record(
                    getPlayer(), triggerType.name(), param, progress);
        getPlayer()
                .getServer()
                .getBattlePassSystem()
                .triggerMission(getPlayer(), triggerType, param, progress);
    }

    // Handlers
    public synchronized List<Integer> takeMissionPoint(List<Integer> missionIdList) {
        // Obvious exploit check
        if (missionIdList.size() > GameData.getBattlePassMissionDataMap().size()) {
            return List.of();
        }

        List<BattlePassMission> updatedMissions = new ArrayList<>(missionIdList.size());

        for (int id : missionIdList) {
            // Skip if we dont have this mission
            if (!this.hasMission(id)) {
                continue;
            }

            BattlePassMission mission = this.loadMissionById(id);

            if (mission.getData() == null || !mission.getData().isValidRefreshType()) {
                this.getMissions().remove(mission.getId());
                continue;
            }

            // Take reward
            if (mission.getStatus() == BattlePassMissionStatus.MISSION_STATUS_FINISHED) {
                this.addPointsDirectly(mission.getData().getAddPoint(), mission.getData().isCycleRefresh());
                mission.setStatus(BattlePassMissionStatus.MISSION_STATUS_POINT_TAKEN);

                updatedMissions.add(mission);
            }
        }

        if (!updatedMissions.isEmpty()) {
            // Save to db
            this.save();

            // Packet
            getPlayer().sendPacket(new PacketBattlePassMissionUpdateNotify(updatedMissions));
            getPlayer().sendPacket(new PacketBattlePassCurScheduleUpdateNotify(getPlayer()));
        }
        return updatedMissions.stream().map(BattlePassMission::getId).toList();
    }

    private List<GameItem> resolveRewardItems(int rewardId, int optionIndex) {
        var configured = emu.grasscutter.game.inventory.RewardGrant.resolve(rewardId);
        if (configured == null) return null;
        var items = new ArrayList<GameItem>();
        for (var item : configured) {
            var data = item.getItemData();
            if (data.getMaterialType() != MaterialType.MATERIAL_SELECTABLE_CHEST) {
                items.add(item);
                continue;
            }
            if (data.getItemUse() == null || data.getItemUse().isEmpty()) return null;
            var use = data.getItemUse().get(0);
            var parameters = use.getUseParam();
            if (parameters == null || parameters.length == 0) return null;
            var choices = parameters[0].split(",");
            if (optionIndex <= 0 || optionIndex > choices.length) return null;
            final int chosen;
            try {
                chosen = Integer.parseInt(choices[optionIndex - 1].trim());
            } catch (NumberFormatException exception) {
                return null;
            }
            if (use.getUseOp() == ItemUseOp.ITEM_USE_ADD_SELECT_ITEM) {
                var definition = GameData.getItemDataMap().get(chosen);
                if (definition == null) return null;
                items.add(new GameItem(definition, item.getCount()));
            } else if (use.getUseOp() == ItemUseOp.ITEM_USE_GRANT_SELECT_REWARD) {
                var selected = emu.grasscutter.game.inventory.RewardGrant.resolve(chosen);
                if (selected == null) return null;
                for (var entry : selected) {
                    long count = (long) entry.getCount() * item.getCount();
                    if (count > Integer.MAX_VALUE) return null;
                    entry.setCount((int) count);
                    items.add(entry);
                }
            } else return null;
        }
        return items;
    }

    public synchronized void takeReward(List<BattlePassRewardTakeOption> takeOptionList) {
        var accepted = new ArrayList<BattlePassRewardTakeOption>();
        var rewards = new ArrayList<GameItem>();
        var seen = new HashSet<Integer>();
        for (var option : takeOptionList) {
            var tag = option.getTag();
            int id = tag.getRewardId();
            if (!seen.add(id) || getTakenRewards().containsKey(id)) continue;
            var table =
                    GameData.getBattlePassRewardDataMap()
                            .get(GameConstants.BATTLE_PASS_CURRENT_INDEX * 100 + tag.getLevel());
            if (tag.getLevel() <= 0
                    || tag.getLevel() > getLevel()
                    || table == null
                    || !(table.getFreeRewardIdList().contains(id)
                            || isPaid() && table.getPaidRewardIdList().contains(id))) {
                getPlayer()
                        .sendPacket(
                                new PacketTakeBattlePassRewardRsp(
                                        emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_FAIL));
                return;
            }
            var items = resolveRewardItems(id, option.getOptionIdx());
            if (items == null) {
                getPlayer()
                        .sendPacket(
                                new PacketTakeBattlePassRewardRsp(
                                        emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_FAIL));
                return;
            }
            accepted.add(option);
            rewards.addAll(items);
        }
        if (!emu.grasscutter.game.inventory.InventoryCapacity50.canReceive(
                getPlayer().getInventory(), rewards)) {
            getPlayer()
                    .sendPacket(
                            new PacketTakeBattlePassRewardRsp(
                                    emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_ITEM_EXCEED_LIMIT));
            return;
        }
        if (!accepted.isEmpty()) {
            getPlayer().getInventory().addItems(rewards);
            for (var option : accepted) {
                var tag = option.getTag();
                getTakenRewards()
                        .put(
                                tag.getRewardId(),
                                new BattlePassReward(
                                        tag.getLevel(),
                                        tag.getRewardId(),
                                        tag.getUnlockStatus()
                                                == BattlePassUnlockStatus.BATTLE_PASS_UNLOCK_STATUS_PAID));
            }
            save();
            getPlayer().save();
            getPlayer().sendPacket(new PacketBattlePassCurScheduleUpdateNotify(getPlayer()));
        }
        getPlayer().sendPacket(new PacketTakeBattlePassRewardRsp(accepted, rewards));
    }

    public int buyLevels(int buyLevel) {
        int boughtLevels = Math.min(buyLevel, GameConstants.BATTLE_PASS_MAX_LEVEL - buyLevel);

        if (boughtLevels > 0) {
            int price = GameConstants.BATTLE_PASS_LEVEL_PRICE * boughtLevels;

            if (getPlayer().getPrimogems() < price) {
                return 0;
            }

            this.level += boughtLevels;
            this.save();

            getPlayer().sendPacket(new PacketBattlePassCurScheduleUpdateNotify(getPlayer()));
        }

        return boughtLevels;
    }

    public void resetDailyMissions() {
        var resetMissions = new ArrayList<BattlePassMission>();

        for (var mission : getMissions().values()) {
            if (mission.getData() == null) continue;
            if (mission.getData().getRefreshType() == null
                    || mission.getData().getRefreshType()
                            == BattlePassMissionRefreshType.BATTLE_PASS_MISSION_REFRESH_DAILY) {
                mission.setStatus(BattlePassMissionStatus.MISSION_STATUS_UNFINISHED);
                mission.setProgress(0);

                resetMissions.add(mission);
            }
        }

        this.getPlayer().sendPacket(new PacketBattlePassMissionUpdateNotify(resetMissions));
        this.getPlayer().sendPacket(new PacketBattlePassCurScheduleUpdateNotify(this.getPlayer()));
    }

    public void resetWeeklyMissions() {
        this.cyclePoints = 0;
        var resetMissions = new ArrayList<BattlePassMission>();

        for (var mission : getMissions().values()) {
            if (mission.getData() == null) continue;
            if (mission.getData().getRefreshType()
                    == BattlePassMissionRefreshType.BATTLE_PASS_MISSION_REFRESH_CYCLE_CROSS_SCHEDULE) {
                mission.setStatus(BattlePassMissionStatus.MISSION_STATUS_UNFINISHED);
                mission.setProgress(0);

                resetMissions.add(mission);
            }
        }

        this.getPlayer().sendPacket(new PacketBattlePassMissionUpdateNotify(resetMissions));
        this.getPlayer().sendPacket(new PacketBattlePassCurScheduleUpdateNotify(this.getPlayer()));
    }

    //
    public BattlePassSchedule getScheduleProto() {
        var currentDate = LocalDate.now();
        var nextSundayDate =
                (currentDate.getDayOfWeek() == DayOfWeek.SUNDAY)
                        ? currentDate
                        : LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.SUNDAY));
        var nextSundayTime =
                LocalDateTime.of(
                        nextSundayDate.getYear(),
                        nextSundayDate.getMonthValue(),
                        nextSundayDate.getDayOfMonth(),
                        23,
                        59,
                        59);

        BattlePassSchedule.Builder schedule =
                BattlePassSchedule.newBuilder()
                        .setScheduleId(CURRENT_SCHEDULE_ID)
                        .setLevel(this.getLevel())
                        .setPoint(this.getPoint())
                        .setBeginTime(0)
                        .setEndTime(2059483200)
                        .setIsViewed(this.isViewed())
                        .setUnlockStatus(
                                this.isPaid()
                                        ? BattlePassUnlockStatus.BATTLE_PASS_UNLOCK_STATUS_PAID
                                        : BattlePassUnlockStatus.BATTLE_PASS_UNLOCK_STATUS_FREE)
                        .setPaidPlatformFlags(2) // Not bought on Playstation.
                        .setCurCyclePoints(this.getCyclePoints())
                        .setCurCycle(
                                BattlePassCycle.newBuilder()
                                        .setBeginTime(0)
                                        .setEndTime((int) nextSundayTime.atZone(ZoneId.systemDefault()).toEpochSecond())
                                        .setCycleIdx(3));

        for (BattlePassReward reward : getTakenRewards().values()) {
            schedule.addRewardTakenList(reward.toProto());
        }

        return schedule.build();
    }

    public void save() {
        DatabaseHelper.saveBattlePass(this);
    }
}
