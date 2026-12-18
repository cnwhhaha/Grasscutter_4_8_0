package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SetWidgetSlotRspOuterClass;
import emu.grasscutter.net.proto.SetWidgetSlotReqOuterClass.SetWidgetSlotReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public class PacketSetWidgetSlotRsp extends BasePacket {

    public PacketSetWidgetSlotRsp(SetWidgetSlotReq request, Retcode retcode) {
        super(PacketOpcodes.SetWidgetSlotRsp);

        SetWidgetSlotRspOuterClass.SetWidgetSlotRsp proto =
                SetWidgetSlotRspOuterClass.SetWidgetSlotRsp.newBuilder()
                        .setMaterialId(request.getMaterialId()).setOpValue(request.getOpValue())
                        .addAllTagListValue(request.getTagListValueList()).setRetcode(retcode.getNumber()).build();

        this.setData(proto);
    }
}
