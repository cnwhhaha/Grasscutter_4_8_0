package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetFriendShowAvatarInfoReqOuterClass.GetFriendShowAvatarInfoReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGetFriendShowAvatarInfoRsp;
import java.util.List;

@Opcodes(PacketOpcodes.GetFriendShowAvatarInfoReq)
public class HandlerGetFriendShowAvatarInfoReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        GetFriendShowAvatarInfoReq req = GetFriendShowAvatarInfoReq.parseFrom(payload);

        int targetUid = req.getUid();
        Player targetPlayer = session.getServer().getPlayerByUid(targetUid, true);

        session.send(
                new PacketGetFriendShowAvatarInfoRsp(
                        targetUid,
                        targetPlayer != null && targetPlayer.isShowAvatars()
                                ? targetPlayer.getShowAvatarInfoList()
                                : List.of(),
                        targetPlayer == null ? Retcode.RET_PLAYER_NOT_EXIST_VALUE : 0));
    }
}
