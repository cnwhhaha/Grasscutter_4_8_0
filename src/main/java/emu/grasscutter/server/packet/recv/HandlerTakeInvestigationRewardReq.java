package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TakeInvestigationRewardReqOuterClass.TakeInvestigationRewardReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketTakeInvestigationRewardRsp;
import emu.grasscutter.game.player.InvestigationRewards50;

@Opcodes(1)
public class HandlerTakeInvestigationRewardReq extends PacketHandler {
    @Override public void handle(GameSession session,byte[] header,byte[] payload)throws Exception {
        var request=TakeInvestigationRewardReq.parseFrom(payload);
        session.send(new PacketTakeInvestigationRewardRsp(request.getId(),
                InvestigationRewards50.claim(session.getPlayer(),request.getId(),true)));
    }
}
