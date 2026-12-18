package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;

public class PacketTakeBattlePassMissionPointRsp extends BasePacket {
    public PacketTakeBattlePassMissionPointRsp() {
        this(java.util.List.of());
    }

    public PacketTakeBattlePassMissionPointRsp(java.util.Collection<Integer> ids) {
        super(PacketOpcodes.TakeBattlePassMissionPointRsp);
        setData(
                emu.grasscutter.net.proto.TakeBattlePassMissionPointRspOuterClass
                        .TakeBattlePassMissionPointRsp.newBuilder()
                        .addAllMissionIdList(ids));
    }
}
