package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityTakeScoreRewardRspOuterClass.ActivityTakeScoreRewardRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public class PacketActivityTakeScoreRewardRsp extends BasePacket {
    public PacketActivityTakeScoreRewardRsp(int activityId, int rewardId, Retcode result) {
        super(PacketOpcodes.ActivityTakeScoreRewardRsp);
        setData(ActivityTakeScoreRewardRsp.newBuilder().setActivityId(activityId)
                .setRewardConfigId(rewardId).setRetcode(result.getNumber()));
    }
}
