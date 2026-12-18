package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SkipPlayerGameTimeReqOuterClass.SkipPlayerGameTimeReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.SkipPlayerGameTimeReq)
public class HandlerSkipPlayerGameTimeReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = SkipPlayerGameTimeReq.parseFrom(payload);
        var player = session.getPlayer();

        var newTime = Integer.toUnsignedLong(req.getGameTime()) * 1000L;
        player.updatePlayerGameTime(newTime);
        player.getWorld().updateTime();
        player.sendPacket(new PacketSkipPlayerGameTimeRsp(req));
    }
}
