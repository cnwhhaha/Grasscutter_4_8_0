package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.QuickUseWidgetRspOuterClass.QuickUseWidgetRsp;

/** A named packet is required: legacy opcode 1 is shared by unmapped placeholder constants. */
public final class PacketQuickUseWidgetRsp extends BasePacket {
    public PacketQuickUseWidgetRsp(QuickUseWidgetRsp.Builder data) {
        super(PacketOpcodes.QuickUseWidgetRsp);
        setData(data);
    }
}
