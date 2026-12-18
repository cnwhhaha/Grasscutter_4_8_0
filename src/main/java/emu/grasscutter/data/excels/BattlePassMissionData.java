package emu.grasscutter.data.excels;

import com.google.gson.annotations.SerializedName;
import emu.grasscutter.data.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.net.proto.BattlePassMissionOuterClass.BattlePassMission.MissionStatus;
import java.util.*;
import java.util.stream.Collectors;
import lombok.Getter;

@ResourceType(name = {"BattlePassMissionExcelConfigData.json"})
@Getter
public class BattlePassMissionData extends GameResource {
    @Getter(onMethod_ = @Override)
    private int id;

    private int addPoint;
    private int scheduleId;
    private int progress;
    private TriggerConfig triggerConfig;
    private BattlePassMissionRefreshType refreshType;

    private transient Set<Integer> mainParams;

    public WatcherTriggerType getTriggerType() {
        return getTriggerConfig() == null ? null : getTriggerConfig().getTriggerType();
    }

    public boolean isCycleRefresh() {
        return getRefreshType() == null
                || getRefreshType() == BattlePassMissionRefreshType.BATTLE_PASS_MISSION_REFRESH_DAILY
                || getRefreshType() == BattlePassMissionRefreshType.BATTLE_PASS_MISSION_REFRESH_CYCLE
                || getRefreshType()
                        == BattlePassMissionRefreshType.BATTLE_PASS_MISSION_REFRESH_CYCLE_CROSS_SCHEDULE;
    }

    public boolean isValidRefreshType() {
        return getRefreshType() != BattlePassMissionRefreshType.BATTLE_PASS_MISSION_REFRESH_CYCLE
                        && isCycleRefresh()
                || getScheduleId() == emu.grasscutter.game.battlepass.BattlePassManager.CURRENT_SCHEDULE_ID;
    }

    @Override
    public void onLoad() {
        this.mainParams = Collections.emptySet();
        if (getTriggerConfig() != null && getTriggerConfig().isResinConsumption()) {
            this.mainParams = Set.of(106);
            return;
        }
        if (getTriggerConfig() != null
                && getTriggerConfig().getParamList() != null
                && getTriggerConfig().getParamList().length > 0) {
            var params = getTriggerConfig().getParamList()[0];
            if ((params != null) && !params.isEmpty()) {
                this.mainParams =
                        Arrays.stream(params.split("[:;,]")).map(Integer::parseInt).collect(Collectors.toSet());
            }
        }
    }

    public emu.grasscutter.net.proto.BattlePassMissionOuterClass.BattlePassMission toProto() {
        var protoBuilder =
                emu.grasscutter.net.proto.BattlePassMissionOuterClass.BattlePassMission.newBuilder();

        protoBuilder
                .setMissionId(getId())
                .setTotalProgress(this.getProgress())
                .setRewardBattlePassPoint(this.getAddPoint())
                .setMissionStatus(MissionStatus.MISSION_STATUS_UNFINISHED)
                .setMissionType(this.getRefreshType() == null ? 0 : this.getRefreshType().getValue());

        return protoBuilder.build();
    }

    @Getter
    public static class TriggerConfig {
        @SerializedName("triggerType")
        private String triggerName;

        private String[] paramList;

        public WatcherTriggerType getTriggerType() {
            return isResinConsumption()
                    ? WatcherTriggerType.TRIGGER_COST_MATERIAL
                    : WatcherTriggerType.getTypeByName(triggerName);
        }

        private boolean isResinConsumption() {
            return "TRIGGER_CONSUME_RESIN".equals(triggerName);
        }
    }
}
