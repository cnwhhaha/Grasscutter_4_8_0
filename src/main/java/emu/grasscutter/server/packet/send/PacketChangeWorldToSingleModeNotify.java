package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ChangeWorldToSingleModeNotifyOuterClass.ChangeWorldToSingleModeNotify;

public class PacketChangeWorldToSingleModeNotify extends BasePacket {
    public PacketChangeWorldToSingleModeNotify() {
        super(PacketOpcodes.ChangeWorldToSingleModeNotify);
        setData(ChangeWorldToSingleModeNotify.getDefaultInstance());
    }
}
