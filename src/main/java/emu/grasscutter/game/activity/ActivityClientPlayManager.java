package emu.grasscutter.game.activity;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.*;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto48.BirdBallDetails48;
import emu.grasscutter.net.proto48.ClientPlayMessages48.ClientPlayPacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketActivityInfoNotify;
import java.io.IOException;

/** The client simulates these games; the server acknowledges their lifecycle and saves results. */
public final class ActivityClientPlayManager {
    private static final int ACTIVITY = 2032;
    private static final int BIRD_BALL_ACTIVITY = 5200;
    private final Player player;
    private int activeActivity;
    private int activeType;
    private int activeLevel;
    private int activeSchedule;
    private long startedAt;
    private byte[] lastEndRequest;
    private ClientPlayPacket lastEndReply;
    // Activity serialization also runs while Player.onTick owns the Player
    // monitor. It must not acquire this manager's monitor: start/end already
    // acquire Player while building their activity notifications.
    private record PlayState(int activity, int type, int level, int schedule) {}

    private volatile PlayState publishedPlay = new PlayState(0, 0, 0, 0);

    public ActivityClientPlayManager(Player player) {
        this.player = player;
    }

    public synchronized ClientPlayPacket start(UnknownFieldSet request) throws IOException {
        int activity = integer(request, 11), type = integer(request, 4), level = integer(request, 14);
        int error = 0;
        int schedule = 0;
        boolean birdBall = activity == BIRD_BALL_ACTIVITY && type == BIRD_BALL;
        boolean hat = activity == ACTIVITY && type == FAIRY_TALES_HAT;
        // Building activity info can initialize and persist schedule state. Reject
        // invalid play requests before that work so a failed request has no side effects.
        if ((!hat && !birdBall) || level < 1 || level > (birdBall ? 8 : 3))
            return startReply(activity, type, level, -1);
        var activities = player.getActivityManager();
        var info = activities.getInfoProtoByActivityId(activity);
        if ((!hat && !birdBall)
                || level < 1
                || level > (birdBall ? 8 : 3)
                || info == null
                || info.getIsFinished()
                || !activities.isActivityActive(activity)
                || !activities.isActivityOpen(activity)) {
            error = -1;
        } else {
            schedule = info.getScheduleId();
            var wire = UnknownFieldSet.parseFrom(Protocol48.outbound("ActivityInfo", info.toByteArray()));
            var details = wire.getField(birdBall ? 725 : 1128).getLengthDelimitedList();
            boolean open = false;
            if (!details.isEmpty()) {
                for (var bytes :
                        UnknownFieldSet.parseFrom(details.get(0))
                                .getField(birdBall ? 4 : 13)
                                .getLengthDelimitedList()) {
                    var entry = UnknownFieldSet.parseFrom(bytes);
                    if (integer(entry, birdBall ? 5 : 15) == level && integer(entry, birdBall ? 6 : 5) == 1)
                        open = true;
                }
            }
            if (!open || !activities.getPlayerActivityDataMap().containsKey(activity)) error = -1;
        }
        if (error == 0
                && activeLevel != 0
                && (activeActivity != activity || (activeSchedule == schedule && activeLevel != level))) {
            error = 10904; // RET_ACTIVITY_CLIENT_PLAY_OTHER_PLAY_IS_RUNNING
        }
        if (error == 0) {
            if (activeLevel == 0 || activeSchedule != schedule) startedAt = System.nanoTime();
            activeActivity = activity;
            activeType = type;
            activeLevel = level;
            activeSchedule = schedule;
            publishedPlay = new PlayState(activity, type, level, schedule);
            lastEndRequest = null;
            lastEndReply = null;
            // The client's completion sender checks ActivityInfo.current_client_play,
            // independently of the successful start response.
            sendActivityUpdate();
        }
        return startReply(activity, type, level, error);
    }

    public synchronized ClientPlayPacket end(UnknownFieldSet request) throws IOException {
        int activity = integer(request, 5), type = integer(request, 6), level = integer(request, 9);
        boolean cancel = integer(request, 4) != 0;
        byte[] encoded = request.toByteArray();
        var activities = player.getActivityManager();
        var info = activities.getInfoProtoByActivityId(activity);
        if (lastEndReply != null
                && java.util.Arrays.equals(encoded, lastEndRequest)
                && info != null
                && info.getScheduleId() == activeSchedule) return lastEndReply;
        if (activity != activeActivity
                || type != activeType
                || level != activeLevel
                || activeLevel == 0) {
            return endReply(activity, type, level, cancel, -1, null);
        }
        var data = activities.getPlayerActivityDataMap().get(activity);
        if (data == null || info == null || info.getScheduleId() != activeSchedule) {
            clearPlay();
            return endReply(activity, type, level, cancel, -1, null);
        }
        if (type == BIRD_BALL) {
            return endBirdBall(request, encoded, data, activity, type, level, cancel);
        }
        var values = request.getField(1864).getLengthDelimitedList();
        if (!cancel && values.size() != 1) return endReply(activity, type, level, cancel, -1, null);
        var submitted =
                values.isEmpty()
                        ? UnknownFieldSet.getDefaultInstance()
                        : UnknownFieldSet.parseFrom(values.get(0));
        int score = integer(submitted, 12);
        if (score < 0) return endReply(activity, type, level, cancel, -1, null);

        // Only the verified hat statistics are echoed. The client calculates the
        // score locally; finished/new-record flags are decided from this lifecycle.
        var result = UnknownFieldSet.newBuilder();
        for (int tag : new int[] {1, 2, 3, 4, 5, 6, 10, 11, 12, 13, 14, 15}) {
            if (submitted.hasField(tag)) result.addField(tag, submitted.getField(tag));
        }
        boolean newRecord = !cancel && data.recordFairyTalesHatResult(activeSchedule, level, score);
        result.addField(7, integerField(cancel ? 0 : 1)).addField(9, integerField(newRecord ? 1 : 0));
        var reply = endReply(activity, type, level, cancel, 0, result.build());
        clearPlay();
        lastEndRequest = encoded;
        lastEndReply = reply;
        return reply;
    }

    private ClientPlayPacket endBirdBall(
            UnknownFieldSet request,
            byte[] encoded,
            PlayerActivityData data,
            int activity,
            int type,
            int level,
            boolean cancel)
            throws IOException {
        var values = request.getField(1900).getLengthDelimitedList();
        if (!cancel && values.size() != 1) return endReply(activity, type, level, false, -1, null);
        var submitted =
                values.isEmpty()
                        ? UnknownFieldSet.getDefaultInstance()
                        : UnknownFieldSet.parseFrom(values.get(0));
        int score = integer(submitted, 13), statistic = integer(submitted, 8);
        if (!cancel && (score < 0 || statistic < 0)) {
            return endReply(activity, type, level, false, -1, null);
        }
        var previousGoals = data.getBirdBallGoalIds(activeSchedule);
        var attainedGoals = BirdBallDetails48.attainedGoals(level, score, statistic);
        boolean newRecord =
                !cancel
                        && data.recordBirdBallResult(
                                activeSchedule,
                                level,
                                score,
                                statistic,
                                BirdBallDetails48.isKickout(level),
                                attainedGoals);
        // HHMFJEPBMMM reads cumulative goals from its ActivityInfo cache while
        // handling EndRsp. Publish them before the result, keeping the active
        // play gate until the existing post-response state-clear notification.
        if (!cancel) sendActivityUpdate();
        var result =
                cancel
                        ? null
                        : UnknownFieldSet.newBuilder()
                                .addField(3, BirdBallDetails48.goalResults(level, attainedGoals, previousGoals))
                                .addField(4, integerField(statistic))
                                .addField(5, integerField(score))
                                .addField(
                                        6,
                                        integerField(
                                                (int)
                                                        Math.min(
                                                                Integer.MAX_VALUE,
                                                                java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(
                                                                        System.nanoTime() - startedAt))))
                                .addField(7, integerField(level))
                                .addField(10, integerField(newRecord ? 1 : 0))
                                .build();
        var reply = endReply(activity, type, level, cancel, 0, result);
        clearPlay();
        lastEndRequest = encoded;
        lastEndReply = reply;
        return reply;
    }

    public void sendActivityUpdate() {
        var current = publishedPlay;
        var info = player.getActivityManager().getInfoProtoByActivityId(current.activity());
        if (info == null) return;
        // Publish the state owned by this session. PlayerActivityData.player is a
        // transient persistence back-reference; using it as the only source for
        // the completion gate can silently omit the gate after data restoration.
        var state = currentPlay(current, current.activity(), info.getScheduleId());
        info =
                info.toBuilder()
                        .setUnknownFields(
                                info.getUnknownFields().toBuilder()
                                        .clearField(60002)
                                        .addField(60002, messageField(state.toByteString()))
                                        .build())
                        .build();
        player.sendPacket(new PacketActivityInfoNotify(info));
        emu.grasscutter.Grasscutter.getLogger()
                .info(
                        "[ClientPlay] UID {} published activity {} schedule {} current type {} level {}",
                        player.getUid(),
                        current.activity(),
                        info.getScheduleId(),
                        integer(state, 15),
                        integer(state, 11));
    }

    private void clearPlay() {
        activeLevel = 0;
        publishedPlay = new PlayState(activeActivity, 0, 0, activeSchedule);
    }

    public UnknownFieldSet currentPlay(int activity, int schedule) {
        return currentPlay(publishedPlay, activity, schedule);
    }

    private static UnknownFieldSet currentPlay(PlayState current, int activity, int schedule) {
        var state = UnknownFieldSet.newBuilder();
        if (current.level() != 0 && current.activity() == activity && current.schedule() == schedule) {
            state.addField(11, integerField(current.level())).addField(15, integerField(current.type()));
        }
        return state.build();
    }
}
