package emu.grasscutter.game.inventory;

import emu.grasscutter.data.GameData;
import java.util.ArrayList;
import java.util.List;

/** Resolve the entire configured reward before mutating inventory or claim state. */
public final class RewardGrant {
    private RewardGrant() {}

    public static List<GameItem> resolve(int rewardId) {
        var reward = GameData.getRewardDataMap().get(rewardId);
        if (reward == null
                || reward.getRewardItemList() == null
                || reward.getRewardItemList().isEmpty()) return null;
        var items = new ArrayList<GameItem>();
        for (var entry : reward.getRewardItemList()) {
            if (entry == null
                    || entry.getCount() <= 0
                    || !GameData.getItemDataMap().containsKey(entry.getItemId())) return null;
            var item = new GameItem(entry);
            item.setCount(entry.getCount());
            items.add(item);
        }
        return items;
    }
}
