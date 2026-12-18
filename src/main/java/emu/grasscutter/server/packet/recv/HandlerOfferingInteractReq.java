package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.player.FountainOffering48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.OfferingInteractReqOuterClass.OfferingInteractReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.OfferingInteractReq)
public final class HandlerOfferingInteractReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        FountainOffering48.interact(
                session.getPlayer(), OfferingInteractReq.parseFrom(payload).getOfferingId());
    }
}
