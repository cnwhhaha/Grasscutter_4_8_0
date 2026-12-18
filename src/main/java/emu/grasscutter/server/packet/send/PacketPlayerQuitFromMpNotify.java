package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PlayerQuitFromMpNotifyOuterClass.PlayerQuitFromMpNotify;
import emu.grasscutter.net.proto.PlayerQuitFromMpNotifyOuterClass.PlayerQuitFromMpNotify.QuitReason;

public class PacketPlayerQuitFromMpNotify extends BasePacket {
    public PacketPlayerQuitFromMpNotify(QuitReason reason) {
        super(PacketOpcodes.PlayerQuitFromMpNotify);
        setData(PlayerQuitFromMpNotify.newBuilder().setReason(reason).build());
    }
}
