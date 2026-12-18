package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.WidgetDoBagReqOuterClass;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.WidgetDoBagReq)
public class HandlerWidgetDoBagReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        WidgetDoBagReqOuterClass.WidgetDoBagReq req =
                WidgetDoBagReqOuterClass.WidgetDoBagReq.parseFrom(payload);
        if (req.getMaterialId() == 220005) {
            session.send(new PacketWidgetDoBagRsp(220005, placeAnchor(session.getPlayer(), req)));
            return;
        }
        if (emu.grasscutter.game.player.WidgetSlots48.isCompanion(req.getMaterialId())) {
            var player = session.getPlayer();
            if (player.getInventory().getItems().values().stream()
                    .noneMatch(item -> item.getItemId() == req.getMaterialId() && item.getCount() > 0)) {
                session.send(
                        new PacketWidgetDoBagRsp(
                                req.getMaterialId(),
                                emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_ITEM_NOT_EXIST));
                return;
            }
            var tag =
                    emu.grasscutter.net.proto.WidgetSlotTagOuterClass.WidgetSlotTag
                            .WIDGET_SLOT_TAG_ATTACH_AVATAR;
            int previous = player.getAttachedWidgetId();
            player.updateWidgetSlots(java.util.List.of(tag), req.getMaterialId());
            session.send(
                    new PacketWidgetSlotChangeNotify(
                            emu.grasscutter.net.proto.WidgetSlotChangeNotifyOuterClass.WidgetSlotChangeNotify
                                    .newBuilder()
                                    .setOp(
                                            emu.grasscutter.net.proto.WidgetSlotOpOuterClass.WidgetSlotOp
                                                    .WIDGET_SLOT_OP_ATTACH)
                                    .setSlot(
                                            emu.grasscutter.net.proto.WidgetSlotDataOuterClass.WidgetSlotData.newBuilder()
                                                    .setTag(tag)
                                                    .setMaterialId(req.getMaterialId())
                                                    .setIsActive(true))
                                    .build()));
            emu.grasscutter.game.player.WidgetCompanion48.changed(player, previous);
            session.send(new PacketWidgetDoBagRsp(req.getMaterialId()));
            return;
        }
        session.send(
                new PacketWidgetDoBagRsp(
                        req.getMaterialId(), session.getPlayer().getWidgetGadgets48().use(req)));
    }

    public static emu.grasscutter.net.proto.RetcodeOuterClass.Retcode placeAnchor(
            emu.grasscutter.game.player.Player player, WidgetDoBagReqOuterClass.WidgetDoBagReq req) {
        var result =
                emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_INVALID_SCENE_TO_USE_ANCHOR_POINT;
        synchronized (player) {
            var scene = player.getScene();
            var item = player.getInventory().getFirstItem(220005);
            var location =
                    req.hasWidgetCreatorInfo() && req.getWidgetCreatorInfo().hasLocationInfo()
                            ? req.getWidgetCreatorInfo().getLocationInfo()
                            : req.getLocationInfo();
            // 4.8's generic widget sender also permits no location payload. The bag's
            // portable-anchor action then places at the player's authoritative location.
            boolean hasLocation =
                    req.hasLocationInfo()
                            || req.hasWidgetCreatorInfo() && req.getWidgetCreatorInfo().hasLocationInfo();
            var pos =
                    hasLocation && location.hasPos()
                            ? new Position(location.getPos())
                            : player.getPosition().clone();
            var rot =
                    hasLocation && location.hasRot()
                            ? new Position(location.getRot())
                            : player.getRotation().clone();
            if (item == null || item.getCount() < 1)
                result = emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_ITEM_NOT_EXIST;
            else if (emu.grasscutter.game.player.PortableAnchor.isInHome(player))
                result =
                        emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_CANT_USE_WIDGET_IN_HOME_SCENE;
            else if (scene != null
                    && scene.getSceneType() == emu.grasscutter.game.props.SceneType.SCENE_WORLD
                    && !emu.grasscutter.game.player.PortableAnchor.isInHome(player)
                    && player.getWorld() != null
                    && !player.getWorld().isMultiplayer()
                    && finite(pos)
                    && finite(rot)
                    && distanceSquared(pos, player.getPosition()) <= 100f) {
                if (player.getInventory().removeItem(item, 1)) {
                    if (player.getPortableAnchor() != null) player.getPortableAnchor().removeEntity();
                    player.setPortableAnchor(
                            new emu.grasscutter.game.player.PortableAnchor(
                                    player.allocatePortableAnchorId(),
                                    player.getSceneId(),
                                    pos,
                                    rot,
                                    (int) (System.currentTimeMillis() / 1000L + 7 * 86400)));
                    player.getPortableAnchor().spawn(player);
                    player.save();
                    player.sendPacket(new PacketAnchorPointDataNotify(player));
                    result = emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_SUCC;
                }
            }
        }
        return result;
    }

    private static boolean finite(Position pos) {
        return Float.isFinite(pos.getX()) && Float.isFinite(pos.getY()) && Float.isFinite(pos.getZ());
    }

    private static float distanceSquared(Position a, Position b) {
        float x = a.getX() - b.getX(), y = a.getY() - b.getY(), z = a.getZ() - b.getZ();
        return x * x + y * y + z * z;
    }
}
