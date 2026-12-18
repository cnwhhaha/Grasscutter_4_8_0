package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.HomeEnterEditModeFinishRspOuterClass.HomeEnterEditModeFinishRsp;

public class PacketHomeEnterEditModeFinishRsp extends BasePacket {

    public PacketHomeEnterEditModeFinishRsp() {
        this(0);
    }

    public PacketHomeEnterEditModeFinishRsp(int retcode) {
        super(PacketOpcodes.HomeEnterEditModeFinishRsp);
        setData(HomeEnterEditModeFinishRsp.newBuilder().setRetcode(retcode));
    }
}
