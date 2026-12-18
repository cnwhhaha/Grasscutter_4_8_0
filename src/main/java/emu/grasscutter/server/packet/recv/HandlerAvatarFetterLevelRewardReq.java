package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.inventory.InventoryCapacity50;
import emu.grasscutter.game.inventory.RewardGrant;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AvatarFetterLevelRewardReqOuterClass.AvatarFetterLevelRewardReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.AvatarFetterLevelRewardReq)
public class HandlerAvatarFetterLevelRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = AvatarFetterLevelRewardReq.parseFrom(payload);
        var player = session.getPlayer();
        synchronized (player) {
            var avatar = player.getAvatars().getAvatarByGuid(req.getAvatarGuid());
            if (avatar == null) {
                session.send(
                        new PacketAvatarFetterLevelRewardRsp(
                                req.getAvatarGuid(),
                                req.getFetterLevel(),
                                0,
                                Retcode.RET_AVATAR_NOT_EXIST_IN_TEAM));
                return;
            }
            if (req.getFetterLevel() != 10 || avatar.getFetterLevel() < 10) {
                session.send(
                        new PacketAvatarFetterLevelRewardRsp(
                                req.getAvatarGuid(),
                                req.getFetterLevel(),
                                0,
                                Retcode.RET_FETTER_REWARD_LEVEL_NOT_ENOUGH));
                return;
            }
            int rewardId = avatar.getNameCardRewardId();
            var items = RewardGrant.resolve(rewardId);
            if (items == null
                    || items.size() != 1
                    || items.get(0).getItemId() != avatar.getNameCardId()) {
                session.send(
                        new PacketAvatarFetterLevelRewardRsp(
                                req.getAvatarGuid(), 10, 0, Retcode.RET_SVR_ERROR));
                return;
            }
            if (!player.getNameCardList().contains(avatar.getNameCardId())) {
                if (!InventoryCapacity50.canReceive(player.getInventory(), items)) {
                    session.send(
                            new PacketAvatarFetterLevelRewardRsp(
                                    req.getAvatarGuid(), 10, 0, Retcode.RET_ITEM_EXCEED_LIMIT));
                    return;
                }
                player.getInventory().addItems(items, ActionReason.FetterLevelReward);
                player.save();
            }
            // Reconcile clients whose card was granted by an earlier version or GM command.
            session.send(new PacketAvatarFetterDataNotify(avatar));
            session.send(new PacketAvatarFetterLevelRewardRsp(req.getAvatarGuid(), 10, rewardId));
        }
    }
}
