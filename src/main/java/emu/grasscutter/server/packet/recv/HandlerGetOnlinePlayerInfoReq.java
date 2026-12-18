package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetOnlinePlayerInfoReqOuterClass.GetOnlinePlayerInfoReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGetOnlinePlayerInfoRsp;

@Opcodes(PacketOpcodes.GetOnlinePlayerInfoReq)
public class HandlerGetOnlinePlayerInfoReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = GetOnlinePlayerInfoReq.parseFrom(payload);
        // PC UID search is the supported identity. PSN/online IDs must still receive a reply.
        var target = req.hasTargetUid() ? session.getServer().getPlayerByUid(req.getTargetUid()) : null;
        int retcode =
                !req.hasTargetUid()
                        ? Retcode.RET_ONLINE_ID_NOT_FOUND_VALUE
                        : target == null || !target.isOnline() ? Retcode.RET_PLAYER_NOT_ONLINE_VALUE : 0;
        session.send(new PacketGetOnlinePlayerInfoRsp(req.getTargetUid(), target, retcode));
    }
}
