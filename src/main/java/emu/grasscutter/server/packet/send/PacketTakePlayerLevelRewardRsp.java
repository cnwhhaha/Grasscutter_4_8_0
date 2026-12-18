package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TakePlayerLevelRewardRspOuterClass.TakePlayerLevelRewardRsp;

public class PacketTakePlayerLevelRewardRsp extends BasePacket {

    public PacketTakePlayerLevelRewardRsp(int level, int rewardId) {
        this(level, rewardId, rewardId == 0
                ? emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_FAIL
                : emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_SUCC);
    }

    public PacketTakePlayerLevelRewardRsp(int level, int rewardId,
            emu.grasscutter.net.proto.RetcodeOuterClass.Retcode result) {
        super(PacketOpcodes.TakePlayerLevelRewardRsp);

        TakePlayerLevelRewardRsp proto =
                TakePlayerLevelRewardRsp.newBuilder()
                        .setLevel(level)
                        .setRewardId(rewardId)
                        .setRetcode(result.getNumber())
                        .build();

        this.setData(proto);
    }
}
