package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.activity.BirdBallScoreRewards48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityTakeScoreRewardReqOuterClass.ActivityTakeScoreRewardReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketActivityTakeScoreRewardRsp;
import java.util.List;

@Opcodes(PacketOpcodes.ActivityTakeScoreRewardReq)
public class HandlerActivityTakeScoreRewardReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = ActivityTakeScoreRewardReq.parseFrom(payload);
        var result = BirdBallScoreRewards48.claim(session.getPlayer(), request.getActivityId(),
                List.of(request.getRewardConfigId()));
        session.send(new PacketActivityTakeScoreRewardRsp(request.getActivityId(),
                request.getRewardConfigId(), result.retcode()));
    }
}
