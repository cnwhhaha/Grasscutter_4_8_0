package emu.grasscutter.game.activity;

import com.google.gson.JsonParser;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto48.BirdBallDetails48;
import emu.grasscutter.server.packet.send.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Native NewActivityScoreReward claims, separate from activity watchers. */
public final class BirdBallScoreRewards48 {
    public record Reward(int id, int score, int rewardId) {}
    public record Result(Retcode retcode, List<Integer> ids) {
        static Result error(Retcode code) { return new Result(code, List.of()); }
    }
    private static final Map<Integer, Reward> REWARDS = load();
    private BirdBallScoreRewards48() {}

    private static Map<Integer, Reward> load() {
        var result = new LinkedHashMap<Integer, Reward>();
        try (var input = BirdBallScoreRewards48.class.getResourceAsStream("/proto48/bird-ball-score-rewards.json")) {
            if (input == null) throw new IllegalStateException("Missing Bird Ball score rewards");
            for (var row : JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonArray()) {
                var object = row.getAsJsonObject();
                var reward = new Reward(object.get("id").getAsInt(), object.get("score").getAsInt(),
                        object.get("rewardID").getAsInt());
                result.put(reward.id(), reward);
            }
            return Collections.unmodifiableMap(result);
        } catch (java.io.IOException exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static Result claim(Player player, int activityId, Collection<Integer> requested) {
        var manager = player.getActivityManager();
        var data = manager.getPlayerActivityDataMap().get(activityId);
        var info = manager.getInfoProtoByActivityId(activityId);
        if (activityId != 5200 || data == null || info == null || info.getIsFinished()
                || !manager.isActivityActive(activityId) || !manager.isActivityOpen(activityId)) {
            return Result.error(Retcode.RET_FAIL);
        }
        synchronized (data) {
            var score = BirdBallDetails48.totalScore(data.getBirdBallGoalIds(info.getScheduleId()));
            var claimed = data.getBirdBallClaimedRewards(info.getScheduleId());
            var ids = requested == null ? REWARDS.values().stream()
                    .filter(reward -> reward.score() <= score && !claimed.contains(reward.id()))
                    .map(Reward::id).toList() : List.copyOf(new LinkedHashSet<>(requested));
            if (ids.isEmpty()) return Result.error(Retcode.RET_FAIL);
            var totals = new LinkedHashMap<Integer, Integer>();
            for (int id : ids) {
                var config = REWARDS.get(id);
                if (config == null) return Result.error(Retcode.RET_FAIL);
                if (claimed.contains(id)) return Result.error(Retcode.RET_ACTIVITY_WATCHER_REWARD_TAKEN);
                if (score < config.score()) return Result.error(Retcode.RET_ACTIVITY_WATCHER_REWARD_NOT_FINISHED);
                var reward = GameData.getRewardDataMap().get(config.rewardId());
                if (reward == null || reward.getRewardItemList() == null) return Result.error(Retcode.RET_SVR_ERROR);
                for (var item : reward.getRewardItemList()) {
                    if (item.getItemId() <= 0 || item.getCount() <= 0) continue;
                    if (!GameData.getItemDataMap().containsKey(item.getItemId())) return Result.error(Retcode.RET_SVR_ERROR);
                    try { totals.merge(item.getItemId(), item.getCount(), Math::addExact); }
                    catch (ArithmeticException exception) { return Result.error(Retcode.RET_SVR_ERROR); }
                }
            }
            if (totals.isEmpty()) return Result.error(Retcode.RET_SVR_ERROR);
            var items = totals.entrySet().stream().map(entry -> new GameItem(entry.getKey(), entry.getValue())).toList();
            synchronized (player.getInventory()) {
                if (!ActivityWatcherRewards.canReceive(player.getInventory(), items)) {
                    return Result.error(Retcode.RET_ITEM_EXCEED_LIMIT);
                }
                player.getInventory().addItems(items);
                data.markBirdBallRewardsClaimed(info.getScheduleId(), ids);
                player.save();
            }
            player.sendPacket(new PacketItemAddHintNotify(items, ActionReason.ActivityScore));
            player.sendPacket(new PacketActivityInfoNotify(manager.getInfoProtoByActivityId(activityId)));
            return new Result(Retcode.RET_SUCC, ids);
        }
    }
}
