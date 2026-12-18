package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.TakeInvestigationRewardRspOuterClass.TakeInvestigationRewardRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public class PacketTakeInvestigationRewardRsp extends BasePacket {
    public PacketTakeInvestigationRewardRsp(int id,Retcode result) {
        super(1);setData(TakeInvestigationRewardRsp.newBuilder().setId(id).setRetcode(result.getNumber()));
    }
}
