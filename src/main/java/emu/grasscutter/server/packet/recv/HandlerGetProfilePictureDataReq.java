package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.ProfileMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.GetProfilePictureDataReq)
public final class HandlerGetProfilePictureDataReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        session.send(new ProfileMessages48.PictureListPacket(session.getPlayer().getUnlockedProfilePictureIds()));
    }
}
