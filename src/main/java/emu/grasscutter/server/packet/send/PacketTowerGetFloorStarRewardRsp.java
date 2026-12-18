package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.TowerGetFloorStarRewardRspOuterClass.TowerGetFloorStarRewardRsp;

public class PacketTowerGetFloorStarRewardRsp extends BasePacket {
    public PacketTowerGetFloorStarRewardRsp(int floor, Retcode result) {
        super(PacketOpcodes.TowerGetFloorStarRewardRsp);
        setData(
                TowerGetFloorStarRewardRsp.newBuilder().setFloorId(floor).setRetcode(result.getNumber()));
    }
}
