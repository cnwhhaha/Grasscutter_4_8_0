package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TakeInvestigationTargetRewardReqOuterClass.TakeInvestigationTargetRewardReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketTakeInvestigationTargetRewardRsp;
import emu.grasscutter.game.player.InvestigationRewards50;

@Opcodes(1)
public class HandlerTakeInvestigationTargetRewardReq extends PacketHandler {
    @Override public void handle(GameSession session,byte[] header,byte[] payload)throws Exception {
        var request=TakeInvestigationTargetRewardReq.parseFrom(payload);
        session.send(new PacketTakeInvestigationTargetRewardRsp(request.getQuestId(),
                InvestigationRewards50.claim(session.getPlayer(),request.getQuestId(),false)));
    }
}
