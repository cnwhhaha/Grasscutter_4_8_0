package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.player.FountainOffering48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PlayerOfferingReqOuterClass.PlayerOfferingReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.PlayerOfferingReq)
public final class HandlerPlayerOfferingReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        FountainOffering48.offer(
                session.getPlayer(), PlayerOfferingReq.parseFrom(payload).getOfferingId());
    }
}
