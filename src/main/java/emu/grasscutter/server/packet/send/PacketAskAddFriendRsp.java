package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AskAddFriendRspOuterClass.AskAddFriendRsp;

public class PacketAskAddFriendRsp extends BasePacket {

    public PacketAskAddFriendRsp(int targetUid) {
        this(targetUid, 0);
    }

    public PacketAskAddFriendRsp(int targetUid, int retcode) {
        super(PacketOpcodes.AskAddFriendRsp);

        AskAddFriendRsp proto =
                AskAddFriendRsp.newBuilder().setTargetUid(targetUid).setRetcode(retcode).build();

        this.setData(proto);
    }
}
