package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.HomeChooseModuleReqOuterClass;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.HomeChooseModuleReq)
public class HandlerHomeChooseModuleReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        HomeChooseModuleReqOuterClass.HomeChooseModuleReq req =
                HomeChooseModuleReqOuterClass.HomeChooseModuleReq.parseFrom(payload);
        var player = session.getPlayer();
        var module = emu.grasscutter.data.GameData.getHomeWorldModuleDataMap().get(req.getModuleId());
        if (module == null || module.getWorldSceneId() <= 0) {
            session.send(new PacketHomeChooseModuleRsp(req.getModuleId(),
                    emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_INVALID_SCENE_ID_VALUE));
            return;
        }
        player.addRealmList(req.getModuleId());
        player.setCurrentRealmId(req.getModuleId());
        player.save();
        var world = session.getServer().getHomeWorldOrCreate(player);
        player.setCurHomeWorld(world);
        world.refreshModuleManager();
        world.getHome().save();
        session.send(new PacketHomeChooseModuleRsp(req.getModuleId()));
        session.send(new PacketPlayerHomeCompInfoNotify(session.getPlayer()));
        session.send(new PacketHomeComfortInfoNotify(session.getPlayer()));
        session.send(new PacketHomeBasicInfoNotify(player, false));
    }
}
