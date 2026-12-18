package emu.grasscutter.server.packet.recv;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.ClientPlayMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(22370)
public final class HandlerPlayerConfirmMatchResultReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = UnknownFieldSet.parseFrom(payload);
        session.getServer().getMultiplayerSystem().getMatchmaking48().confirm(session.getPlayer(),
                ClientPlayMessages48.integer(request, 10), ClientPlayMessages48.integer(request, 4) != 0, true);
    }
}
