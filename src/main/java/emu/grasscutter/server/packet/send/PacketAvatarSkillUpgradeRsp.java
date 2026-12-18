package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AvatarSkillUpgradeRspOuterClass.AvatarSkillUpgradeRsp;

public class PacketAvatarSkillUpgradeRsp extends BasePacket {

    public PacketAvatarSkillUpgradeRsp(Avatar avatar, int skillId, int oldLevel, int newLevel) {
        this(avatar.getGuid(), skillId, oldLevel, newLevel, 0);
    }

    public PacketAvatarSkillUpgradeRsp(long guid, int skillId, int oldLevel, int newLevel, int retcode) {
        super(PacketOpcodes.AvatarSkillUpgradeRsp);

        AvatarSkillUpgradeRsp proto =
                AvatarSkillUpgradeRsp.newBuilder()
                        .setAvatarGuid(guid)
                        .setRetcode(retcode)
                        .setAvatarSkillId(skillId)
                        .setOldLevel(oldLevel)
                        .setCurLevel(newLevel)
                        .build();

        this.setData(proto);
    }
}
