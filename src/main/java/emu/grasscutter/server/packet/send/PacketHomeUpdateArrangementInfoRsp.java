package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;

public class PacketHomeUpdateArrangementInfoRsp extends BasePacket {

    public PacketHomeUpdateArrangementInfoRsp() {
        this(0);
    }

    public PacketHomeUpdateArrangementInfoRsp(int retcode) {
        super(PacketOpcodes.HomeUpdateArrangementInfoRsp);
        setData(emu.grasscutter.net.proto.HomeUpdateArrangementInfoRspOuterClass
                .HomeUpdateArrangementInfoRsp.newBuilder().setRetcode(retcode));
    }
}
