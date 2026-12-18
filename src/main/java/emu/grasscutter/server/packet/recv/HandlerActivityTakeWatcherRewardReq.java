package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.activity.ActivityWatcherRewards;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityTakeWatcherRewardReqOuterClass;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketActivityTakeWatcherRewardRsp;
import java.util.List;

@Opcodes(PacketOpcodes.ActivityTakeWatcherRewardReq)
public class HandlerActivityTakeWatcherRewardReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req =
                ActivityTakeWatcherRewardReqOuterClass.ActivityTakeWatcherRewardReq.parseFrom(payload);

        var result = ActivityWatcherRewards.claim(
                session.getPlayer(), req.getActivityId(), List.of(req.getWatcherId()));
        session.send(new PacketActivityTakeWatcherRewardRsp(
                req.getActivityId(), req.getWatcherId(), result.retcode()));
    }
}
