package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DungeonDieOptionRspOuterClass.DungeonDieOptionRsp;
import emu.grasscutter.net.proto.PlayerDieOptionOuterClass.PlayerDieOption;

public final class PacketDungeonDieOptionRsp extends BasePacket {
    public PacketDungeonDieOptionRsp(PlayerDieOption option) {
        super(PacketOpcodes.DungeonDieOptionRsp);
        setData(DungeonDieOptionRsp.newBuilder().setDieOption(option).build());
    }
}
