package emu.grasscutter.server.packet.recv;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.home.HomeWorld;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.HomeTransferReqOuterClass;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.HomeTransferReq)
public class HandlerHomeTransferReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = HomeTransferReqOuterClass.HomeTransferReq.parseFrom(payload);
        var player = session.getPlayer();
        if (!(player.getWorld() instanceof HomeWorld world) || player.getCurHomeWorld() != world)
            return;
        var home = world.getHome();
        int sceneId = world.getActiveOutdoorSceneId();
        var outdoor = world.getSceneById(sceneId);
        if (outdoor == null) return;
        var item = home.getHomeSceneItem(sceneId);

        Position pos = null;
        if (req.getIsTransferToMainHousePoint()) {
            pos = item.getBornPos();
        } else if (req.getIsTransferToSafePoint()) {
            var config = outdoor.getScriptManager().getConfig();
            pos = config != null && config.born_pos != null ? config.born_pos : item.getBornPos();
        } else if (req.getGuid() != 0) {
            // HomeTransferReq has no scene id. A player inside the mansion can select
            // an outdoor waypoint, and a player outside can select an indoor waypoint.
            for (int candidate : new int[] {sceneId, world.getActiveIndoorSceneId()}) {
                if (candidate <= 0) continue;
                var sceneItem = home.getHomeSceneItem(candidate);
                var house = sceneItem.getMainHouse();
                var target =
                        house != null && house.getGuid() == req.getGuid()
                                ? sceneItem.getBornPos()
                                : sceneItem.getTeleportPointPos(req.getGuid());
                if (target == null) continue;
                sceneId = sceneItem.getSceneId();
                pos = target;
                break;
            }
        }

        if (pos == null) {
            Grasscutter.getLogger()
                    .warn(
                            "[HomeTransfer] No destination for UID {} waypoint {}",
                            player.getUid(),
                            req.getGuid());
            return;
        }
        // The full PlayerEnterSceneNotify/scene handshake completes the transfer.
        // HomeTransferRsp still has an unresolved placeholder opcode; do not send it as cmd 1.
        world.transferPlayerToScene(player, sceneId, new Position(pos));
    }
}
