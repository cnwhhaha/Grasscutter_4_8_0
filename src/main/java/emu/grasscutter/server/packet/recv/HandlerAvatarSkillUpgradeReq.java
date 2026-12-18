package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AvatarSkillUpgradeReqOuterClass.AvatarSkillUpgradeReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketAvatarSkillUpgradeRsp;

@Opcodes(PacketOpcodes.AvatarSkillUpgradeReq)
public class HandlerAvatarSkillUpgradeReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        AvatarSkillUpgradeReq req = AvatarSkillUpgradeReq.parseFrom(payload);

        // Sanity checks
        var avatar = session.getPlayer().getAvatars().getAvatarByGuid(req.getAvatarGuid());
        if (avatar != null) {
            synchronized (avatar) {
                int level = avatar.getSkillLevelMap().getOrDefault(req.getAvatarSkillId(), 0);
                if (avatar.getSkillLevelMap().containsKey(req.getAvatarSkillId())
                        && level == req.getOldLevel() && avatar.upgradeSkill(req.getAvatarSkillId())) return;
                session.send(new PacketAvatarSkillUpgradeRsp(req.getAvatarGuid(), req.getAvatarSkillId(), level, level, -1));
            }
        } else {
            session.send(new PacketAvatarSkillUpgradeRsp(req.getAvatarGuid(), req.getAvatarSkillId(), req.getOldLevel(), req.getOldLevel(), -1));
        }
    }
}
