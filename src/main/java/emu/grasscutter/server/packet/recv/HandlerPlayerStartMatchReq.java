package emu.grasscutter.server.packet.recv;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;

@Opcodes(20874)
public final class HandlerPlayerStartMatchReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        session.getServer().getMultiplayerSystem().getMatchmaking48()
                .start(session.getPlayer(), UnknownFieldSet.parseFrom(payload));
    }
}
