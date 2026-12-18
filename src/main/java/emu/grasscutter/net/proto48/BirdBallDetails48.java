package emu.grasscutter.net.proto48;

import com.google.gson.Gson;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.game.activity.PlayerActivityData;
import emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import static emu.grasscutter.net.proto48.ClientPlayMessages48.*;

/** Native 4.8 single-player Bird Ball levels and per-schedule personal bests. */
public final class BirdBallDetails48 {
    public static final long MAX_COIN_LIMIT = 0xffff_ffffL;
    private static final int RECORD_CARRIER = 60001;
    private static final int SCORE_CARRIER = 60003;
    private static final int REWARDS_CARRIER = 60004;
    public static final class Goal {
        private int id;
        private int threshold;
        private int score;
        public int id() { return id; }
        public int threshold() { return threshold; }
        public int score() { return score; }
    }
    private static final class Level { int levelId; int openDay; String targetType; List<Goal> goals; }
    private static final class MultiplayerLevel { int levelID; int openDay; int matchId; int dungeonId; }
    private static final class Config { List<Level> levels; List<MultiplayerLevel> multiplayer; }
    private static final Config CONFIG = load();

    private BirdBallDetails48() {}

    private static Config load() {
        try (var stream = BirdBallDetails48.class.getResourceAsStream("/proto48/bird-ball-levels.json")) {
            if (stream == null) throw new IllegalStateException("Missing Bird Ball levels");
            return new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Config.class);
        } catch (IOException exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static void attachRecords(ActivityInfo.Builder info, PlayerActivityData data, int schedule) {
        var records = UnknownFieldSet.Field.newBuilder();
        var completed = data.getBirdBallGoalIds(schedule);
        data.getBirdBallScores(schedule).entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                .forEach(entry -> {
                    var record = UnknownFieldSet.newBuilder().addField(5, integerField(entry.getKey()))
                            .addField(3, integerField(entry.getValue()));
                    var goals = UnknownFieldSet.Field.newBuilder();
                    goals(entry.getKey()).stream().filter(goal -> completed.contains(goal.id()))
                            .forEach(goal -> goals.addVarint(goal.id()));
                    record.addField(14, goals.build());
                    records.addLengthDelimited(record.build().toByteString());
                });
        info.mergeUnknownFields(UnknownFieldSet.newBuilder().addField(RECORD_CARRIER, records.build()).build());
        var claimed = UnknownFieldSet.Field.newBuilder();
        data.getBirdBallClaimedRewards(schedule).stream().sorted().forEach(id -> claimed.addVarint(id));
        info.mergeUnknownFields(UnknownFieldSet.newBuilder()
                .addField(SCORE_CARRIER, integerField(totalScore(data.getBirdBallGoalIds(schedule))))
                .addField(REWARDS_CARRIER, claimed.build()).build());
    }

    /** Exhibition coin objectives are unique; replaying a level cannot mint additional score. */
    public static int totalScore(Set<Integer> attained) {
        return CONFIG.levels.stream().flatMap(level -> level.goals.stream())
                .filter(goal -> attained.contains(goal.id())).mapToInt(Goal::score).sum();
    }

    public static boolean isKickout(int level) {
        return CONFIG.levels.stream().anyMatch(entry -> entry.levelId == level
                && "Kickout".equals(entry.targetType));
    }

    public static List<Goal> goals(int level) {
        return CONFIG.levels.stream().filter(entry -> entry.levelId == level)
                .findFirst().map(entry -> List.copyOf(entry.goals)).orElse(List.of());
    }

    public static Set<Integer> attainedGoals(int level, int score, int statistic) {
        int value = isKickout(level) ? statistic : score;
        var result = new HashSet<Integer>();
        goals(level).stream().filter(goal -> value >= goal.threshold())
                .forEach(goal -> result.add(goal.id()));
        return Set.copyOf(result);
    }

    /** Native result tag 3 contains newly attained Exhibition goals, not a success bool. */
    public static UnknownFieldSet.Field goalResults(int level, Set<Integer> reached, Set<Integer> previous) {
        var result = UnknownFieldSet.Field.newBuilder();
        goals(level).stream().filter(goal -> reached.contains(goal.id()) && !previous.contains(goal.id()))
                .forEach(goal -> result.addLengthDelimited(UnknownFieldSet.newBuilder()
                        .addField(1, integerField(goal.id())).addField(2, integerField(goal.score()))
                        .build().toByteString()));
        return result.build();
    }

    public static int multiplayerDungeon(emu.grasscutter.game.player.Player player, int matchId) {
        var activities = player.getActivityManager();
        if (activities == null || !activities.isActivityActive(5200) || !activities.isActivityOpen(5200)) return 0;
        int day = activities.getOpenDay(5200);
        return CONFIG.multiplayer.stream().filter(level -> level.matchId == matchId && day >= level.openDay)
                .mapToInt(level -> level.dungeonId).findFirst().orElse(0);
    }

    static byte[] complete(byte[] payload, byte[] legacyPayload) throws IOException {
        var info = UnknownFieldSet.parseFrom(payload);
        if (integer(info, 1) != 4801 || integer(info, 10) != 5200) return payload;
        // Client display confirms tag 138 is the cap and tag 2042 the obtained score.
        // Keep the current score separate from the unsigned unlimited-cap sentinel.
        long obtained = value(info, 138);
        info = info.toBuilder().clearField(2042).addField(2042,
                UnknownFieldSet.Field.newBuilder().addVarint(obtained).build())
                .clearField(138).addField(138,
                UnknownFieldSet.Field.newBuilder().addVarint(MAX_COIN_LIMIT).build()).build();
        var legacy = UnknownFieldSet.parseFrom(legacyPayload);
        // The obtained amount follows real per-schedule objective progress.
        // The claimed reward list remains +0x20/tag1093 (0x3f35eb0).
        if (legacy.hasField(SCORE_CARRIER)) {
            info = info.toBuilder().clearField(2042).addField(2042, legacy.getField(SCORE_CARRIER))
                    .clearField(1093).addField(1093, legacy.getField(REWARDS_CARRIER)).build();
        }
        if (info.hasField(725)) return info.toByteArray();
        long now = System.currentTimeMillis() / 1000;
        long begin = value(info, 1157);
        if (begin == 0) begin = value(info, 15);
        long day = Math.floorDiv(now - begin, 86400) + 1;
        // ActivityInfo timestamps are uint32; read them as long (the configured end is in 2100).
        long open = value(info, 15), end = value(info, 3);
        boolean active = begin > 0 && open > 0 && now >= open && now < end && integer(info, 13) == 0;
        var scores = new HashMap<Integer, UnknownFieldSet>();
        for (var bytes : legacy.getField(RECORD_CARRIER).getLengthDelimitedList()) {
            var record = UnknownFieldSet.parseFrom(bytes);
            scores.put(integer(record, 5), record);
        }
        var levels = UnknownFieldSet.Field.newBuilder();
        for (var level : CONFIG.levels) {
            var entry = UnknownFieldSet.newBuilder().addField(5, integerField(level.levelId));
            if (active && day >= level.openDay) entry.addField(6, integerField(1));
            var score = scores.get(level.levelId);
            if (score != null) {
                entry.addField(1, integerField(1)).addField(3, score.getField(3));
                if (score.hasField(14)) entry.addField(14, score.getField(14));
            }
            levels.addLengthDelimited(entry.build().toByteString());
        }
        // NJDPOHOGCDM.PPBDIFDLPAH (tag 4, object +0x20) is the single-player list.
        var multiplayer = UnknownFieldSet.Field.newBuilder();
        for (var level : CONFIG.multiplayer) {
            multiplayer.addLengthDelimited(UnknownFieldSet.newBuilder().addField(5, integerField(level.levelID))
                    .addField(6, integerField(active && day >= level.openDay ? 1 : 0)).build().toByteString());
        }
        // NJDPOHOGCDM tag 12 is the multiplayer total-win count, displayed
        // by the MP page's _totalWinCount (+0x38), not the coin limit.
        var detail = UnknownFieldSet.newBuilder()
                .addField(4, levels.build()).addField(1, multiplayer.build()).build();
        return info.toBuilder().addField(725, messageField(detail.toByteString())).build().toByteArray();
    }

    private static long value(UnknownFieldSet message, int tag) {
        var values = message.getField(tag).getVarintList();
        return values.isEmpty() ? 0 : values.get(0);
    }
}
