package emu.grasscutter.game.activity;

import emu.grasscutter.net.proto.ActivityScheduleInfoOuterClass.ActivityScheduleInfo;
import emu.grasscutter.utils.helpers.DateHelper;
import java.util.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ActivityConfigItem {
    int activityId;
    int activityType;
    int scheduleId;
    List<Integer> meetCondList;
    Date beginTime;
    Date openTime;
    Date closeTime;
    Date endTime;

    transient ActivityHandler activityHandler;

    void onLoad() {
        if (meetCondList == null) {
            meetCondList = List.of();
        }
        if (openTime == null) {
            this.openTime = beginTime;
        }

        if (closeTime == null) {
            this.closeTime = endTime;
        }
    }

    public ActivityScheduleInfo toScheduleProto() {
        var now = new Date();
        var opens = openTime == null ? beginTime : openTime;
        var closes = closeTime == null ? endTime : closeTime;
        return ActivityScheduleInfo.newBuilder()
                .setActivityId(activityId)
                .setScheduleId(scheduleId)
                .setIsOpen(!now.before(opens) && now.before(closes))
                .setBeginTime(DateHelper.getUnixTime(beginTime))
                .setEndTime(DateHelper.getUnixTime(endTime))
                .build();
    }
}
