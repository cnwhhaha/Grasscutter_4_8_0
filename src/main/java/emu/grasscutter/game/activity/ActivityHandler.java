package emu.grasscutter.game.activity;

import com.esotericsoftware.reflectasm.ConstructorAccess;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.activity.ActivityData;
import emu.grasscutter.data.server.ActivityCondGroup;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.WatcherTriggerType;
import emu.grasscutter.game.quest.enums.QuestCond;
import emu.grasscutter.net.proto.ActivityInfoOuterClass;
import emu.grasscutter.utils.helpers.DateHelper;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
public abstract class ActivityHandler {
    /** Must set before initWatchers */
    @Getter ActivityConfigItem activityConfigItem;

    @Getter ActivityData activityData;
    Map<WatcherTriggerType, List<ActivityWatcher>> watchersMap = new HashMap<>();

    public abstract void onProtoBuild(
            PlayerActivityData playerActivityData,
            ActivityInfoOuterClass.ActivityInfo.Builder activityInfo);

    public abstract void onInitPlayerActivityData(PlayerActivityData playerActivityData);

    public void initWatchers(Map<WatcherTriggerType, ConstructorAccess<?>> activityWatcherTypeMap) {
        activityData = GameData.getActivityDataMap().get(activityConfigItem.getActivityId());

        // add watcher to map by id
        activityData
                .getWatcherDataList()
                .forEach(
                        watcherData -> {
                            var watcherType =
                                    activityWatcherTypeMap.get(
                                            watcherData.getTriggerConfig().getWatcherTriggerType());
                            ActivityWatcher watcher;
                            if (watcherType != null) {
                                watcher = (ActivityWatcher) watcherType.newInstance();
                            } else {
                                watcher = new DefaultWatcher();
                            }

                            watcher.setWatcherId(watcherData.getId());
                            watcher.setActivityHandler(this);
                            watcher.setActivityWatcherData(watcherData);
                            watchersMap.computeIfAbsent(
                                    watcherData.getTriggerConfig().getWatcherTriggerType(), k -> new ArrayList<>());
                            watchersMap.get(watcherData.getTriggerConfig().getWatcherTriggerType()).add(watcher);
                        });
    }

    protected void triggerCondEvents(Player player) {
        if (activityData == null) {
            return;
        }

        var questManager = player.getQuestManager();
        activityData
                .getCondGroupId()
                .forEach(
                        condGroupId -> {
                            var condGroup = GameData.getActivityCondGroupMap().get((int) condGroupId);
                            if (condGroup != null)
                                condGroup
                                        .getCondIds()
                                        .forEach(
                                                condition ->
                                                        questManager.queueEvent(QuestCond.QUEST_COND_ACTIVITY_COND, condition));
                        });
    }

    private List<Integer> getActivityConditions() {
        if (activityData == null) {
            return new ArrayList<>();
        }

        return activityData.getCondGroupId().stream()
                .map(condGroupId -> GameData.getActivityCondGroupMap().get((int) condGroupId))
                .filter(Objects::nonNull)
                .map(ActivityCondGroup::getCondIds)
                .flatMap(Collection::stream)
                .toList();
    }

    private List<Integer> getMeetConditions(ActivityConditionExecutor conditionExecutor) {
        var configured = activityConfigItem.getMeetCondList();
        return Stream.concat(
                        configured == null ? Stream.<Integer>empty() : configured.stream(),
                        conditionExecutor.getMeetActivitiesConditions(getActivityConditions()).stream())
                .distinct()
                .toList();
    }

    private Map<Integer, PlayerActivityData.WatcherInfo> initWatchersDataForPlayer() {
        return watchersMap.values().stream()
                .flatMap(Collection::stream)
                .map(PlayerActivityData.WatcherInfo::init)
                .collect(Collectors.toMap(PlayerActivityData.WatcherInfo::getWatcherId, y -> y));
    }

    public PlayerActivityData initPlayerActivityData(Player player) {
        PlayerActivityData playerActivityData =
                PlayerActivityData.of()
                        .activityId(activityConfigItem.getActivityId())
                        .uid(player.getUid())
                        .watcherInfoMap(initWatchersDataForPlayer())
                        .build();

        onInitPlayerActivityData(playerActivityData);
        return playerActivityData;
    }

    public ActivityInfoOuterClass.ActivityInfo toProto(
            PlayerActivityData playerActivityData, ActivityConditionExecutor conditionExecutor) {
        var proto = ActivityInfoOuterClass.ActivityInfo.newBuilder();
        proto
                .setActivityId(activityConfigItem.getActivityId())
                .setActivityType(activityConfigItem.getActivityType())
                .setScheduleId(activityConfigItem.getScheduleId())
                .setBeginTime(DateHelper.getUnixTime(activityConfigItem.getBeginTime()))
                .setFirstDayStartTime(DateHelper.getUnixTime(activityConfigItem.getBeginTime()))
                .setEndTime(DateHelper.getUnixTime(activityConfigItem.getEndTime()))
                .addAllMeetCondList(getMeetConditions(conditionExecutor));

        if (playerActivityData != null) {
            if (activityConfigItem.getActivityId() == 2032) {
                if (playerActivityData.synchronizeFairyTalesHatWatchers(activityConfigItem.getScheduleId())) {
                    playerActivityData.save();
                }
                proto.putAllActivityCoinMap(playerActivityData.getFairyTalesCoins(
                        activityConfigItem.getScheduleId()));
            }
            proto.addAllWatcherInfoList(playerActivityData.getAllWatcherInfoList());
            // Legacy opaque field bridged to 4.8 ActivityInfo.is_play_open_anim (tag 5).
            proto.setDKJDABCNGBP(playerActivityData.hasPlayedOpenAnimation(
                    activityConfigItem.getScheduleId()));
        }

        onProtoBuild(playerActivityData, proto);

        if (activityConfigItem.getActivityId() == 2032 && playerActivityData != null) {
            emu.grasscutter.net.proto48.ActivityDetails48.attachHatRecords(
                    proto, playerActivityData, activityConfigItem.getScheduleId());
            emu.grasscutter.net.proto48.ActivityDetails48.attachToyWishes(
                    proto, playerActivityData, activityConfigItem.getScheduleId());
        }
        if (activityConfigItem.getActivityId() == 5200 && playerActivityData != null) {
            emu.grasscutter.net.proto48.BirdBallDetails48.attachRecords(
                    proto, playerActivityData, activityConfigItem.getScheduleId());
            // The common "Gameplay Rules" panel enumerates these server-published
            // tutorial tabs; the text and illustrations themselves are in the client.
            for (int tipsId : new int[] {5200001, 5200002, 5200003, 5200004}) {
                proto.addActivityPushTipsDataList(emu.grasscutter.net.proto.ActivityPushTipsDataOuterClass
                        .ActivityPushTipsData.newBuilder().setActivityPushTipsId(tipsId)
                        .setState(emu.grasscutter.net.proto.ActivityPushTipsStateOuterClass
                                .ActivityPushTipsState.ACTIVITY_PUSH_TIPS_STATE_READ));
            }
        }
        if (activityConfigItem.getActivityId() == 5201 && playerActivityData != null) {
            PhotographActivity48.attach(proto, activityConfigItem, conditionExecutor);
        }
        if (playerActivityData != null && playerActivityData.getPlayer() != null
                && (activityConfigItem.getActivityId() == 5200 || activityConfigItem.getActivityId() == 2032)) {
            var current = playerActivityData.getPlayer().getActivityClientPlayManager().currentPlay(
                    activityConfigItem.getActivityId(), activityConfigItem.getScheduleId());
            proto.mergeUnknownFields(com.google.protobuf.UnknownFieldSet.newBuilder().addField(60002,
                    com.google.protobuf.UnknownFieldSet.Field.newBuilder()
                            .addLengthDelimited(current.toByteString()).build()).build());
        }

        return proto.build();
    }
}
