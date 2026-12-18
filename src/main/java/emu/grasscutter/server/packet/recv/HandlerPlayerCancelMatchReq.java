package emu.grasscutter.server.packet.recv;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.ClientPlayMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(3176)
public final class HandlerPlayerCancelMatchReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = UnknownFieldSet.parseFrom(payload);
        session.getServer().getMultiplayerSystem().getMatchmaking48()
                .cancel(session.getPlayer(), ClientPlayMessages48.integer(request, 8));
    }
}
