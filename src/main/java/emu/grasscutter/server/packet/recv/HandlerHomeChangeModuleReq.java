package emu.grasscutter.server.packet.recv;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.HomeChangeModuleReqOuterClass.HomeChangeModuleReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketHomeAvatarTalkFinishInfoNotify;
import emu.grasscutter.server.packet.send.PacketHomeChangeModuleRsp;
import emu.grasscutter.server.packet.send.PacketHomeComfortInfoNotify;
import emu.grasscutter.server.packet.send.PacketPlayerHomeCompInfoNotify;

@Opcodes(PacketOpcodes.HomeChangeModuleReq)
public class HandlerHomeChangeModuleReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = HomeChangeModuleReq.parseFrom(payload);

        var homeWorld = session.getPlayer().getCurHomeWorld();
        var player = session.getPlayer();
        var module = emu.grasscutter.data.GameData.getHomeWorldModuleDataMap().get(req.getTargetModuleId());
        if (homeWorld == null || homeWorld.getHost().getUid() != player.getUid()
                || player.getRealmList() == null || !player.getRealmList().contains(req.getTargetModuleId())
                || module == null) {
            session.send(new PacketHomeChangeModuleRsp(Retcode.RET_INVALID_SCENE_ID));
            return;
        }
        if (!homeWorld.getGuests().isEmpty()) {
            session.send(new PacketHomeChangeModuleRsp(Retcode.RET_HOME_HAS_GUEST));
            return;
        }

        int realmId = module.getWorldSceneId();
        var scene = homeWorld.getSceneById(realmId);

        if (scene == null) {
            Grasscutter.getLogger().warn("scene == null! Changing module will fail.");
            session.send(new PacketHomeChangeModuleRsp(Retcode.RET_INVALID_SCENE_ID));
            return;
        }

        session.getPlayer().setCurrentRealmId(req.getTargetModuleId());
        player.save();
        homeWorld.refreshModuleManager();
        session.send(new PacketHomeAvatarTalkFinishInfoNotify(session.getPlayer()));
        session.send(new PacketHomeChangeModuleRsp(req.getTargetModuleId()));
        session.send(new PacketPlayerHomeCompInfoNotify(session.getPlayer()));
        session.send(new PacketHomeComfortInfoNotify(session.getPlayer()));

        var pos = homeWorld.getHome().getHomeSceneItem(realmId).getBornPos();

        if (player.getWorld() == homeWorld)
            homeWorld.transferPlayerToScene(session.getPlayer(), realmId, TeleportType.WAYPOINT, pos);
        homeWorld.getHome().save();
    }
}
