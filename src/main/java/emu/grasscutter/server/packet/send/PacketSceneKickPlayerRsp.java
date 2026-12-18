package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass;
import emu.grasscutter.net.proto.SceneKickPlayerRspOuterClass.SceneKickPlayerRsp;

public class PacketSceneKickPlayerRsp extends BasePacket {

    public PacketSceneKickPlayerRsp(int targetUid) {
        this(targetUid, 0);
    }

    public PacketSceneKickPlayerRsp(int targetUid, int retcode) {
        super(PacketOpcodes.SceneKickPlayerRsp);

        SceneKickPlayerRsp proto =
                SceneKickPlayerRsp.newBuilder().setTargetUid(targetUid).setRetcode(retcode).build();

        this.setData(proto);
    }

    public PacketSceneKickPlayerRsp() {
        super(PacketOpcodes.SceneKickPlayerRsp);

        SceneKickPlayerRsp proto =
                SceneKickPlayerRsp.newBuilder()
                        .setRetcode(RetcodeOuterClass.Retcode.RET_SVR_ERROR_VALUE)
                        .build();

        this.setData(proto);
    }
}
