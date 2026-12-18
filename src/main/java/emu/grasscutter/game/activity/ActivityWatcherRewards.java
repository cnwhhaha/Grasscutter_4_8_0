package emu.grasscutter.game.activity;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.proto.ItemParamOuterClass.ItemParam;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.*;
import java.util.*;

/** Shared batch-claim validation; objective completion remains owned by each activity. */
public final class ActivityWatcherRewards {
    private ActivityWatcherRewards() {}

    public record Result(Retcode retcode, List<Integer> watcherIds, List<ItemParam> items) {
        static Result error(Retcode retcode) { return new Result(retcode, List.of(), List.of()); }
    }

    public static Result claim(Player player, int activityId, Collection<Integer> requested) {
        var manager = player.getActivityManager();
        var data = manager.getPlayerActivityDataMap().get(activityId);
        var info = manager.getInfoProtoByActivityId(activityId); // Also reconciles v36 saved scores.
        if (data == null || data.getWatcherInfoMap() == null || info == null || info.getIsFinished()
                || !manager.isActivityActive(activityId)) {
            return Result.error(Retcode.RET_FAIL);
        }
        var ids = new LinkedHashSet<>(requested);
        if (ids.isEmpty()) return Result.error(Retcode.RET_FAIL);
        synchronized (data) {
            var totals = new LinkedHashMap<Integer, Integer>();
            for (int id : ids) {
                var watcher = data.getWatcherInfoMap().get(id);
                if (watcher == null) return Result.error(Retcode.RET_FAIL);
                if (watcher.isTakenReward()) return Result.error(Retcode.RET_ACTIVITY_WATCHER_REWARD_TAKEN);
                if (watcher.getTotalProgress() <= 0 || !watcher.isFinished()) {
                    return Result.error(Retcode.RET_ACTIVITY_WATCHER_REWARD_NOT_FINISHED);
                }
                var metadata = watcher.getMetadata();
                var reward = metadata == null ? null : GameData.getRewardDataMap().get(metadata.getRewardID());
                if (reward == null || reward.getRewardItemList() == null) return Result.error(Retcode.RET_SVR_ERROR);
                for (var item : reward.getRewardItemList()) {
                    if (item.getItemId() <= 0 || item.getCount() <= 0) continue;
                    if (!GameData.getItemDataMap().containsKey(item.getItemId())) {
                        return Result.error(Retcode.RET_SVR_ERROR);
                    }
                    try { totals.merge(item.getItemId(), item.getCount(), Math::addExact); }
                    catch (ArithmeticException exception) { return Result.error(Retcode.RET_SVR_ERROR); }
                }
            }
            if (totals.isEmpty()) return Result.error(Retcode.RET_SVR_ERROR);
            var allItems = totals.entrySet().stream()
                    .map(entry -> new GameItem(entry.getKey(), entry.getValue())).toList();
            // Starsail Coins are activity currency, rather than an ordinary pack item.
            var inventoryItems = allItems.stream()
                    .filter(item -> activityId != 2032 || item.getItemId() != 176).toList();
            synchronized (player.getInventory()) {
                if (!canReceive(player.getInventory(), inventoryItems)) {
                    return Result.error(Retcode.RET_ITEM_EXCEED_LIMIT);
                }
                if (activityId == 2032 && totals.containsKey(176)
                        && (long) data.getFairyTalesCoins(info.getScheduleId()).getOrDefault(176, 0)
                                + totals.get(176) > Integer.MAX_VALUE) {
                    return Result.error(Retcode.RET_ITEM_EXCEED_LIMIT);
                }
                player.getInventory().addItems(inventoryItems);
                if (activityId == 2032 && totals.containsKey(176)) {
                    data.addFairyTalesCoins(info.getScheduleId(), 176, totals.get(176));
                }
                ids.forEach(id -> data.getWatcherInfoMap().get(id).setTakenReward(true));
                data.save();
                player.save(); // Persist virtual inventory currency as well as the activity claim.
            }
            player.sendPacket(new PacketItemAddHintNotify(allItems, ActionReason.ActivityWatcher));
            if (activityId == 2032 && totals.containsKey(176)) {
                player.sendPacket(new PacketActivityCoinInfoNotify(activityId, info.getScheduleId(),
                        data.getFairyTalesCoins(info.getScheduleId())));
            }
            ids.forEach(id -> player.sendPacket(new PacketActivityUpdateWatcherNotify(
                    activityId, data.getWatcherInfoMap().get(id))));
            player.sendPacket(new PacketActivityInfoNotify(manager.getInfoProtoByActivityId(activityId)));
            return new Result(Retcode.RET_SUCC, List.copyOf(ids),
                    allItems.stream().map(GameItem::toItemParam).toList());
        }
    }

    static boolean canReceive(Inventory inventory, List<GameItem> items) {
        var newSlots = new HashMap<InventoryTab, Integer>();
        for (var item : items) {
            var type = item.getItemType();
            if (type == ItemType.ITEM_VIRTUAL) continue;
            var tab = inventory.getInventoryTab(type);
            if (tab == null) return false;
            long count = type == ItemType.ITEM_WEAPON || type == ItemType.ITEM_RELIQUARY
                    ? item.getCount() : (long) tab.getItemCountById(item.getItemId()) + item.getCount();
            if ((type == ItemType.ITEM_MATERIAL || type == ItemType.ITEM_FURNITURE)
                    && count > item.getItemData().getInventoryStackLimit()) return false;
            if (tab.getItemById(item.getItemId()) == null) newSlots.merge(tab, 1, Integer::sum);
        }
        return newSlots.entrySet().stream().allMatch(entry ->
                (long) entry.getKey().getSize() + entry.getValue() <= entry.getKey().getMaxCapacity());
    }
}
