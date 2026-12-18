package emu.grasscutter.server.packet.recv;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.InventoryCapacity50;
import emu.grasscutter.game.inventory.RewardGrant;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetHomeLevelUpRewardReqOuterClass.GetHomeLevelUpRewardReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGetHomeLevelUpRewardRsp;

@Opcodes(PacketOpcodes.GetHomeLevelUpRewardReq)
public class HandlerGetHomeLevelUpRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var player = session.getPlayer();
        int level = GetHomeLevelUpRewardReq.parseFrom(payload).getLevel();
        synchronized (player) {
            var data = GameData.getHomeWorldLevelDataMap().get(level);
            if (level <= 0
                    || player.getHome() == null
                    || level > player.getHome().getLevel()
                    || data == null) {
                session.send(new PacketGetHomeLevelUpRewardRsp(level, Retcode.RET_FAIL));
                return;
            }
            if (player.getHomeRewardedLevels().contains(level)) {
                session.send(new PacketGetHomeLevelUpRewardRsp(level, Retcode.RET_REWARD_HAS_TAKEN));
                return;
            }
            var items = RewardGrant.resolve(data.getRewardId());
            if (items == null) {
                session.send(new PacketGetHomeLevelUpRewardRsp(level, Retcode.RET_SVR_ERROR));
                return;
            }
            if (!InventoryCapacity50.canReceive(player.getInventory(), items)) {
                session.send(new PacketGetHomeLevelUpRewardRsp(level, Retcode.RET_ITEM_EXCEED_LIMIT));
                return;
            }
            player.getInventory().addItems(items, ActionReason.GetHomeLevelupReward);
            player.getHomeRewardedLevels().add(level);
            player.save();
            player.getHome().onClaimReward(player);
            session.send(new PacketGetHomeLevelUpRewardRsp(level, data.getRewardId()));
        }
    }
}
