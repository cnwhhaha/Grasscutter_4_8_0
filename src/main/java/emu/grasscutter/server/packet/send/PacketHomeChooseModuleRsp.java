package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.HomeChooseModuleRspOuterClass;

public class PacketHomeChooseModuleRsp extends BasePacket {

    public PacketHomeChooseModuleRsp(int moduleId) {
        this(moduleId, 0);
    }

    public PacketHomeChooseModuleRsp(int moduleId, int retcode) {
        super(PacketOpcodes.HomeChooseModuleRsp);

        HomeChooseModuleRspOuterClass.HomeChooseModuleRsp proto =
                HomeChooseModuleRspOuterClass.HomeChooseModuleRsp.newBuilder()
                        .setRetcode(retcode)
                        .setModuleId(moduleId)
                        .build();

        this.setData(proto);
    }
}
