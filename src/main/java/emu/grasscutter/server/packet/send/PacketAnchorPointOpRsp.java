package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AnchorPointOpRspOuterClass.AnchorPointOpRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public class PacketAnchorPointOpRsp extends BasePacket {
    public PacketAnchorPointOpRsp(int id, int operation, Retcode result) {
        super(PacketOpcodes.AnchorPointOpRsp);
        setData(
                AnchorPointOpRsp.newBuilder()
                        .setAnchorPointId(id)
                        .setAnchorPointOpType(operation)
                        .setRetcode(result.getNumber()));
    }
}
