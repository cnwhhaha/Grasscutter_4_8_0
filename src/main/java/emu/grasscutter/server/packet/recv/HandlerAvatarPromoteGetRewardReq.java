package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AvatarPromoteGetRewardReqOuterClass.AvatarPromoteGetRewardReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketAvatarPromoteGetRewardRsp;

@Opcodes(PacketOpcodes.AvatarPromoteGetRewardReq)
public class HandlerAvatarPromoteGetRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = AvatarPromoteGetRewardReq.parseFrom(payload);
        var player = session.getPlayer();
        var result = Retcode.RET_FAIL;
        int rewardId = 0;
        synchronized (player) {
            var avatar = player.getAvatars().getAvatarByGuid(req.getAvatarGuid());
            var data = avatar == null ? null : avatar.getAvatarData();
            if (data != null && avatar.getPendingPromoteRewards().contains(req.getPromoteLevel())) {
                int index = data.getAvatarPromoteRewardLevelList().indexOf(req.getPromoteLevel());
                var ids = data.getAvatarPromoteRewardIdList();
                if (ids != null && index < ids.size()) {
                    int id = ids.get(index);
                    var items = RewardGrant.resolve(id);
                    if (items != null && InventoryCapacity50.canReceive(player.getInventory(), items)) {
                        player.getInventory().addItems(items, ActionReason.ActionReasionAvatarPromoteReward);
                        avatar.getRewardedPromoteLevels().add(req.getPromoteLevel());
                        avatar.save();
                        rewardId = id;
                        result = Retcode.RET_SUCC;
                    } else result = items == null ? Retcode.RET_SVR_ERROR : Retcode.RET_ITEM_EXCEED_LIMIT;
                }
            }
        }
        session.send(
                new PacketAvatarPromoteGetRewardRsp(
                        req.getAvatarGuid(), req.getPromoteLevel(), rewardId, result));
    }
}
