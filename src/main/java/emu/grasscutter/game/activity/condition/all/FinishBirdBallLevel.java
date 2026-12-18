package emu.grasscutter.game.activity.condition.all;

import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.*;

@ActivityCondition(ActivityConditions.NEW_ACTIVITY_COND_FINISH_BIRD_BALL_SINGLE_LEVEL)
public class FinishBirdBallLevel extends ActivityConditionBaseHandler {
    @Override public boolean execute(PlayerActivityData data, ActivityConfigItem config, int... params) {
        return params.length > 0 && data.getActivityId() == 5200
                && data.getBirdBallScores(config.getScheduleId()).containsKey(params[0]);
    }
}
