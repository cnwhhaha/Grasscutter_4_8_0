package emu.grasscutter.server.packet.recv;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.dungeons.DungeonManager;
import emu.grasscutter.game.props.EnterReason;
import emu.grasscutter.game.world.data.TeleportProperties;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.EnterTypeOuterClass.EnterType;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.server.game.GameSession;

/** The map's preparation-room button sends a dedicated empty request, rather than a waypoint. */
@Opcodes(6994)
public final class HandlerRoleCombatEnterRestRoomReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        var player = session.getPlayer();
        var data = GameData.getDungeonDataMap().get(156);
        if (data == null
                || player.getWorld() == null
                || !GameData.getSceneDataMap().containsKey(data.getSceneId())) {
            Grasscutter.getLogger().warn("[RoleCombat] Preparation room resources unavailable");
            return;
        }
        // The client may repeat this request while closing the theatre interface.
        if (player.getSceneId() == data.getSceneId()) return;
        emu.grasscutter.game.world.Position pos, rot;
        try {
            pos = data.getStartPosition();
            rot = data.getStartRotation();
        } catch (RuntimeException exception) {
            Grasscutter.getLogger().warn("[RoleCombat] Could not load preparation room spawn", exception);
            return;
        }
        if (pos == null) return;
        var teleport =
                TeleportProperties.builder()
                        .sceneId(data.getSceneId())
                        .dungeonId(data.getId())
                        .teleportType(TeleportType.INTERNAL)
                        .enterReason(EnterReason.DungeonEnter)
                        .enterType(EnterType.ENTER_TYPE_DUNGEON)
                        .teleportTo(pos.clone())
                        .teleportRot(rot == null ? null : rot.clone())
                        .build();
        if (player.getWorld().transferPlayerToScene(player, teleport)) {
            player.getScene().setDungeonManager(new DungeonManager(player.getScene(), data));
            // Room 48000 belongs to the Knights' headquarters entrance (1004/2).
            player.getScene().setPrevScene(1004);
            player.getScene().setPrevScenePoint(2);
            Grasscutter.getLogger()
                    .info(
                            "[RoleCombat] UID {} entered preparation room scene {}",
                            player.getUid(),
                            data.getSceneId());
        }
    }
}
