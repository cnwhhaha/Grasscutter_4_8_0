package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.WidgetUseAttachAbilityGroupChangeNotifyOuterClass.WidgetUseAttachAbilityGroupChangeNotify;

public final class PacketWidgetUseAttachAbilityGroupChangeNotify extends BasePacket {
    public PacketWidgetUseAttachAbilityGroupChangeNotify(int materialId, boolean attached) {
        super(PacketOpcodes.WidgetUseAttachAbilityGroupChangeNotify, true);
        setData(
                WidgetUseAttachAbilityGroupChangeNotify.newBuilder()
                        .setMaterialId(materialId)
                        .setIsAttach(attached));
    }
}
