package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.WidgetDoBagRspOuterClass;

public class PacketWidgetDoBagRsp extends BasePacket {

    public PacketWidgetDoBagRsp(int materialId) {
        this(materialId, emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_SUCC);
    }

    public PacketWidgetDoBagRsp(int materialId, emu.grasscutter.net.proto.RetcodeOuterClass.Retcode result) {
        super(PacketOpcodes.WidgetDoBagRsp);

        WidgetDoBagRspOuterClass.WidgetDoBagRsp proto =
                WidgetDoBagRspOuterClass.WidgetDoBagRsp.newBuilder()
                        .setMaterialId(materialId)
                        .setRetcode(result.getNumber())
                        .build();

        this.setData(proto);
    }

    public PacketWidgetDoBagRsp() {
        super(PacketOpcodes.WidgetDoBagRsp);

        WidgetDoBagRspOuterClass.WidgetDoBagRsp proto =
                WidgetDoBagRspOuterClass.WidgetDoBagRsp.newBuilder().build();

        this.setData(proto);
    }
}
