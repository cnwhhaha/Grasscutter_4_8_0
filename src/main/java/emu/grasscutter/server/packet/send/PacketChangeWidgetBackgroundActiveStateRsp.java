package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ChangeWidgetBackgroundActiveStateRspOuterClass.ChangeWidgetBackgroundActiveStateRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public final class PacketChangeWidgetBackgroundActiveStateRsp extends BasePacket {
    public PacketChangeWidgetBackgroundActiveStateRsp(int materialId, Retcode result) {
        super(PacketOpcodes.ChangeWidgetBackgroundActiveStateRsp);
        setData(ChangeWidgetBackgroundActiveStateRsp.newBuilder()
                .setMaterialId(materialId).setRetcode(result.getNumber()));
    }
}
