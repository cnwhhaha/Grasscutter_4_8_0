package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AvatarPromoteGetRewardRspOuterClass.AvatarPromoteGetRewardRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public class PacketAvatarPromoteGetRewardRsp extends BasePacket {
    public PacketAvatarPromoteGetRewardRsp(long guid, int level, int reward, Retcode result) {
        super(PacketOpcodes.AvatarPromoteGetRewardRsp);
        setData(
                AvatarPromoteGetRewardRsp.newBuilder()
                        .setAvatarGuid(guid)
                        .setPromoteLevel(level)
                        .setRewardId(reward)
                        .setRetcode(result.getNumber()));
    }
}
