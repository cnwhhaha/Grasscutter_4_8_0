package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.props.EnterReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AnchorPointOpReqOuterClass.AnchorPointOpReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketAnchorPointDataNotify;
import emu.grasscutter.server.packet.send.PacketAnchorPointOpRsp;

@Opcodes(PacketOpcodes.AnchorPointOpReq)
public class HandlerAnchorPointOpReq extends PacketHandler {
    // 4.8: op 1 is sent by the teleport flow; op 2 removes the map entry.
    private static final int TELEPORT = 1;
    private static final int REMOVE = 2;

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = AnchorPointOpReq.parseFrom(payload);
        var player = session.getPlayer();
        var result = Retcode.RET_WIDGET_ANCHOR_POINT_NOT_FOUND;
        synchronized (player) {
            var anchor = player.getPortableAnchor();
            if (anchor != null && anchor.isActive() && anchor.getId() == req.getAnchorPointId()) {
                result = Retcode.RET_INVALID_SCENE_TO_USE_ANCHOR_POINT;
                if (req.getAnchorPointOpType() == REMOVE) {
                    anchor.removeEntity();
                    player.setPortableAnchor(null);
                    player.save();
                    session.send(new PacketAnchorPointDataNotify(player));
                    result = Retcode.RET_SUCC;
                } else if (req.getAnchorPointOpType() == TELEPORT
                        && player.getWorld() != null
                        && !emu.grasscutter.game.player.PortableAnchor.isInHome(player)
                        && !player.getWorld().isMultiplayer()
                        && player
                                .getWorld()
                                .transferPlayerToScene(
                                        player,
                                        anchor.getSceneId(),
                                        TeleportType.WAYPOINT,
                                        EnterReason.AnchorPoint,
                                        null,
                                        anchor.getPosition().clone())) {
                    result = Retcode.RET_SUCC;
                }
            } else session.send(new PacketAnchorPointDataNotify(player));
        }
        session.send(
                new PacketAnchorPointOpRsp(req.getAnchorPointId(), req.getAnchorPointOpType(), result));
    }
}
