package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DealAddFriendResultTypeOuterClass.DealAddFriendResultType;
import emu.grasscutter.net.proto.DealAddFriendRspOuterClass.DealAddFriendRsp;

public class PacketDealAddFriendRsp extends BasePacket {

    public PacketDealAddFriendRsp(int targetUid, DealAddFriendResultType result) {
        this(targetUid, result, 0);
    }

    public PacketDealAddFriendRsp(int targetUid, DealAddFriendResultType result, int retcode) {
        super(PacketOpcodes.DealAddFriendRsp);

        DealAddFriendRsp proto =
                DealAddFriendRsp.newBuilder()
                        .setTargetUid(targetUid)
                        .setRetcode(retcode)
                        .setDealAddFriendResult(result)
                        .build();

        this.setData(proto);
    }
}
