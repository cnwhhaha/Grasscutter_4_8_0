package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.activity.ActivityWatcherRewards.Result;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityTakeWatcherRewardBatchRspOuterClass.ActivityTakeWatcherRewardBatchRsp;

public final class PacketActivityTakeWatcherRewardBatchRsp extends BasePacket {
    public PacketActivityTakeWatcherRewardBatchRsp(int activityId, Result result) {
        super(PacketOpcodes.ActivityTakeWatcherRewardBatchRsp);
        setData(ActivityTakeWatcherRewardBatchRsp.newBuilder().setActivityId(activityId)
                .setRetcode(result.retcode().getNumber()).addAllWatcherIdList(result.watcherIds())
                .addAllItemList(result.items()));
    }
}
