package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetOnlinePlayerInfoRspOuterClass.GetOnlinePlayerInfoRsp;

public class PacketGetOnlinePlayerInfoRsp extends BasePacket {
    public PacketGetOnlinePlayerInfoRsp(int targetUid, Player target, int retcode) {
        super(PacketOpcodes.GetOnlinePlayerInfoRsp);
        var proto = GetOnlinePlayerInfoRsp.newBuilder().setTargetUid(targetUid).setRetcode(retcode);
        if (retcode == 0 && target != null) proto.setTargetPlayerInfo(target.getOnlinePlayerInfo());
        setData(proto);
    }
}
