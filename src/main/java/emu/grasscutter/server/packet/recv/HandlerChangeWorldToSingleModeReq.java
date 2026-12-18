package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketChangeWorldToSingleModeRsp;

@Opcodes(PacketOpcodes.ChangeWorldToSingleModeReq)
public class HandlerChangeWorldToSingleModeReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var player = session.getPlayer();
        boolean result =
                player.getWorld() != null
                        && player.getWorld().getHost() == player
                        && session.getServer().getMultiplayerSystem().leaveCoop(player);
        session.send(new PacketChangeWorldToSingleModeRsp(result ? 0 : Retcode.RET_FAIL_VALUE));
    }
}
