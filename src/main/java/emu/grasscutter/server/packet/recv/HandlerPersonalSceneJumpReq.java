package emu.grasscutter.server.packet.recv;

import emu.grasscutter.data.GameData;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.props.EnterReason;
import emu.grasscutter.game.world.data.TeleportProperties;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PersonalSceneJumpReqOuterClass.PersonalSceneJumpReq;
import emu.grasscutter.net.proto.EnterTypeOuterClass.EnterType;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketPersonalSceneJumpRsp;

@Opcodes(PacketOpcodes.PersonalSceneJumpReq)
public class HandlerPersonalSceneJumpReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        PersonalSceneJumpReq req = PersonalSceneJumpReq.parseFrom(payload);
        var player = session.getPlayer();
        var prevSceneId = player.getSceneId();

        var scenePointEntry =
                GameData.getScenePointEntryById(prevSceneId, req.getPointId());
        if (scenePointEntry == null || player.getWorld() == null) {
            session.send(new PacketPersonalSceneJumpRsp(Retcode.RET_ENTER_SCENE_FAIL));
            return;
        }
        var point = scenePointEntry.getPointData();
        int sceneId = point.getTranSceneId();
        if (sceneId <= 0 || !GameData.getSceneDataMap().containsKey(sceneId)
                || point.getTranPos() == null) {
            session.send(new PacketPersonalSceneJumpRsp(Retcode.RET_ENTER_SCENE_FAIL));
            return;
        }

        Grasscutter.getLogger().info("[PersonalScene] UID {} requested scene {} point {} -> scene {}",
                player.getUid(), prevSceneId, req.getPointId(), sceneId);
        var teleport = TeleportProperties.builder().sceneId(sceneId)
                .teleportType(TeleportType.INTERNAL).enterReason(EnterReason.PersonalScene)
                .enterType(prevSceneId == sceneId ? EnterType.ENTER_TYPE_GOTO : EnterType.ENTER_TYPE_JUMP)
                .teleportTo(point.getTranPos().clone())
                .teleportRot(point.getTranRot() == null ? null : point.getTranRot().clone()).build();
        if (!player.getWorld().transferPlayerToScene(player, teleport)) {
            session.send(new PacketPersonalSceneJumpRsp(Retcode.RET_ENTER_SCENE_FAIL));
            return;
        }
        player.getScene().setPrevScene(prevSceneId);
        session.send(new PacketPersonalSceneJumpRsp(player.getSceneId(), player.getPosition()));
    }
}
