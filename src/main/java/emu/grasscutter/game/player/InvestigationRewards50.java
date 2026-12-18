package emu.grasscutter.game.player;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.*;

public final class InvestigationRewards50 {
    private InvestigationRewards50() {}
    public static Retcode claim(Player player,int id,boolean chapterReward) {
        synchronized(player) {
            int rewardId;
            var progress=player.getPlayerProgress();
            if(progress==null)return Retcode.RET_FAIL;
            var claimed=chapterReward?progress.getInvestigationChapterRewards():progress.getInvestigationTargetRewards();
            if(claimed.contains(id))return Retcode.RET_FAIL;
            var state=InvestigationProgress50.snapshot(player);
            if(chapterReward) {
                var chapter=GameData.getInvestigationDataMap().get(id);
                if(chapter==null||!chapter.isRankChapter()||state.getInvestigationListList().stream()
                        .noneMatch(entry -> entry.getId()==id&&entry.getStateValue()==2))return Retcode.RET_FAIL;
                rewardId=chapter.getRewardId();
            } else {
                var target=GameData.getInvestigationTargetDataMap().get(id);
                if(target==null||state.getInvestigationTargetListList().stream()
                        .noneMatch(entry -> entry.getQuestId()==id&&entry.getStateValue()==2))return Retcode.RET_FAIL;
                rewardId=target.getRewardId();
            }
            var reward=GameData.getRewardDataMap().get(rewardId);
            if(reward==null||reward.getRewardItemList()==null||reward.getRewardItemList().isEmpty()
                    ||reward.getRewardItemList().stream().anyMatch(item -> !GameData.getItemDataMap().containsKey(item.getId())))
                return Retcode.RET_SVR_ERROR;
            var items=reward.getRewardItemList().stream().map(GameItem::new).toList();
            synchronized(player.getInventory()) {
                if(!InventoryCapacity50.canReceive(player.getInventory(),items))return Retcode.RET_ITEM_EXCEED_LIMIT;
                player.getInventory().addItems(items,chapterReward?ActionReason.InvestigationReward:ActionReason.InvestigationTargetReward);
                claimed.add(id);player.save();
            }
            player.getProgressManager().sendInvestigationUpdates();
            return Retcode.RET_SUCC;
        }
    }
}
