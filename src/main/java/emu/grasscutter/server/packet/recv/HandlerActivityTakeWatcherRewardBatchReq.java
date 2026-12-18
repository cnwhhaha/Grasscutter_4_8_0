package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.activity.ActivityWatcherRewards;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityTakeWatcherRewardBatchReqOuterClass.ActivityTakeWatcherRewardBatchReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketActivityTakeWatcherRewardBatchRsp;

@Opcodes(PacketOpcodes.ActivityTakeWatcherRewardBatchReq)
public final class HandlerActivityTakeWatcherRewardBatchReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = ActivityTakeWatcherRewardBatchReq.parseFrom(payload);
        var result = ActivityWatcherRewards.claim(session.getPlayer(), request.getActivityId(),
                request.getWatcherIdListList());
        session.send(new PacketActivityTakeWatcherRewardBatchRsp(request.getActivityId(), result));
    }
}
