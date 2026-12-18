package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.player.FountainOffering48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TakeOfferingLevelRewardReqOuterClass.TakeOfferingLevelRewardReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.TakeOfferingLevelRewardReq)
public final class HandlerTakeOfferingLevelRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = TakeOfferingLevelRewardReq.parseFrom(payload);
        FountainOffering48.claim(session.getPlayer(), request.getOfferingId(), request.getLevel());
    }
}
