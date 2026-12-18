package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.TakeInvestigationTargetRewardRspOuterClass.TakeInvestigationTargetRewardRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public class PacketTakeInvestigationTargetRewardRsp extends BasePacket {
    public PacketTakeInvestigationTargetRewardRsp(int id,Retcode result) {
        super(1);setData(TakeInvestigationTargetRewardRsp.newBuilder().setQuestId(id).setRetcode(result.getNumber()));
    }
}
