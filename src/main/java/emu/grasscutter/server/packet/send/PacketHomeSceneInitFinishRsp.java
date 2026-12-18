package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.HomeSceneInitFinishRspOuterClass;

public class PacketHomeSceneInitFinishRsp extends BasePacket {

    public PacketHomeSceneInitFinishRsp() {
        super(PacketOpcodes.HomeSceneInitFinishRsp);

        var proto = HomeSceneInitFinishRspOuterClass.HomeSceneInitFinishRsp.newBuilder();

        this.setData(proto);
    }
}
