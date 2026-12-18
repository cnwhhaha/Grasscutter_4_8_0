package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SetUpLunchBoxWidgetReqOuterClass;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.game.inventory.MaterialType;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketSetUpLunchBoxWidgetRsp;

@Opcodes(PacketOpcodes.SetUpLunchBoxWidgetReq)
public class HandlerSetUpLunchBoxWidgetReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = SetUpLunchBoxWidgetReqOuterClass.SetUpLunchBoxWidgetReq.parseFrom(payload);

        var player = session.getPlayer();
        var slots = req.getLunchBoxData().getSlotMaterialMapMap();
        var result = Retcode.RET_SUCC;
        if (player.getInventory().getItems().values().stream()
                .noneMatch(item -> item.getItemId() == 220008 && item.getCount() > 0)) {
            result = Retcode.RET_ITEM_NOT_EXIST;
        } else if (slots.size() > 2 || slots.entrySet().stream().anyMatch(entry ->
                (entry.getKey() != 1 && entry.getKey() != 2) || (entry.getValue() != 0 && player.getInventory().getItems().values().stream()
                        .noneMatch(item -> item.getItemId() == entry.getValue() && item.getCount() > 0
                                && item.getItemData() != null
                                && (item.getItemData().getMaterialType() == MaterialType.MATERIAL_FOOD
                                    || item.getItemData().getMaterialType() == MaterialType.MATERIAL_NOTICE_ADD_HP))))) {
            result = Retcode.RET_LUNCH_BOX_DATA_ERROR;
        } else {
            player.setLunchBoxData(req.getLunchBoxData());
        }
        session.send(new PacketSetUpLunchBoxWidgetRsp(player.getLunchBoxData(), result));
    }
}
