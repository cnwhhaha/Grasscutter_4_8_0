package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.SetWidgetSlotReq)
public class HandlerSetWidgetSlotReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var decoded =
                SetWidgetSlotReqOuterClass.SetWidgetSlotReq.parseFrom(payload);
        // GMFNPCMABIG.BKEIOOAAKFM sends only material and op. Companions use
        // ATTACH_AVATAR, rather than the ordinary quick-use slot.
        final var req = decoded.getTagListCount() == 0
                ? decoded.toBuilder().addAllTagList(
                        emu.grasscutter.game.player.WidgetSlots48.defaults(decoded.getMaterialId())).build()
                : decoded;

        Player player = session.getPlayer();
        var tags = req.getTagListList().stream()
                .filter(tag -> tag != WidgetSlotTagOuterClass.WidgetSlotTag.UNRECOGNIZED)
                .distinct().toList();
        if (tags.isEmpty() || req.getOp() == WidgetSlotOpOuterClass.WidgetSlotOp.UNRECOGNIZED) {
            session.send(new PacketSetWidgetSlotRsp(req, RetcodeOuterClass.Retcode.RET_INVALID_WIDGET_MATERIAL_ID));
            return;
        }

        boolean attach = req.getOp() == WidgetSlotOpOuterClass.WidgetSlotOp.WIDGET_SLOT_OP_ATTACH;
        if (attach && (req.getMaterialId() == 0 || player.getInventory().getItems().values().stream()
                .noneMatch(item -> item.getItemId() == req.getMaterialId() && item.getCount() > 0))) {
            session.send(new PacketSetWidgetSlotRsp(req, RetcodeOuterClass.Retcode.RET_ITEM_NOT_EXIST));
            return;
        }
        // A detach for a different item must not clear the currently equipped one.
        var changedTags = tags.stream().filter(tag -> attach
                || req.getMaterialId() == 0 || player.getWidgetSlotMaterial(tag) == req.getMaterialId()).toList();
        int previousCompanion = player.getAttachedWidgetId();
        player.updateWidgetSlots(changedTags, attach ? req.getMaterialId() : 0);
        for (var tag : changedTags) {
            session.send(new PacketWidgetSlotChangeNotify(
                    WidgetSlotChangeNotifyOuterClass.WidgetSlotChangeNotify.newBuilder()
                            .setOp(req.getOp())
                            .setSlot(WidgetSlotDataOuterClass.WidgetSlotData.newBuilder()
                                    .setTag(tag).setMaterialId(req.getMaterialId()).setIsActive(attach))
                            .build()));
        }
        if (changedTags.contains(WidgetSlotTagOuterClass.WidgetSlotTag.WIDGET_SLOT_TAG_ATTACH_AVATAR))
            emu.grasscutter.game.player.WidgetCompanion48.changed(player, previousCompanion);
        session.send(new PacketSetWidgetSlotRsp(req, RetcodeOuterClass.Retcode.RET_SUCC));
    }
}
