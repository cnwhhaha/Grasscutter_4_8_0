package emu.grasscutter.server.packet.recv;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SceneTransToPointReqOuterClass.SceneTransToPointReq;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketSceneTransToPointRsp;

@Opcodes(PacketOpcodes.SceneTransToPointReq)
public class HandlerSceneTransToPointReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        SceneTransToPointReq req = SceneTransToPointReq.parseFrom(payload);
        var player = session.getPlayer();
        Grasscutter.getLogger().info(
                "[Waypoint] UID {} requested scene {} point {}",
                player.getUid(), req.getSceneId(), req.getPointId());

        ScenePointEntry scenePointEntry =
                GameData.getScenePointEntryById(req.getSceneId(), req.getPointId());

        if (scenePointEntry != null) {
            var destination = scenePointEntry.getPointData().getTranPos();
            if (destination == null) {
                session.send(new PacketSceneTransToPointRsp());
                return;
            }
            if (player.getCurHomeWorld() != null && player.getCurHomeWorld().isInHome(player)) {
                session
                        .getServer()
                        .getHomeWorldMPSystem()
                        .leaveCoop(
                                player, req.getSceneId(), destination.clone());
                session.send(new PacketSceneTransToPointRsp(player, req.getPointId(), req.getSceneId()));
                return;
            } else if (player
                    .getWorld()
                    .transferPlayerToScene(
                            player,
                            req.getSceneId(),
                            TeleportType.WAYPOINT,
                            destination.clone())) {
                session.send(new PacketSceneTransToPointRsp(player, req.getPointId(), req.getSceneId()));
                return;
            }
        }

        Grasscutter.getLogger().warn(
                "[Waypoint] Transfer rejected for scene {} point {}",
                req.getSceneId(), req.getPointId());
        session.send(new PacketSceneTransToPointRsp());
    }
}
