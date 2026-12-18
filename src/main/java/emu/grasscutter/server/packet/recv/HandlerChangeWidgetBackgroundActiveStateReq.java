package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ChangeWidgetBackgroundActiveStateReqOuterClass.ChangeWidgetBackgroundActiveStateReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.ChangeWidgetBackgroundActiveStateReq)
public final class HandlerChangeWidgetBackgroundActiveStateReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = ChangeWidgetBackgroundActiveStateReq.parseFrom(payload);
        var player = session.getPlayer();
        int materialId = request.getMaterialId();
        // Both gadgets use a background toggle independent of the quick-use slot.
        // MaterialExcel 220065 is the Fishing Line Stabilizer.
        if (materialId != 220093 && materialId != 220065) {
            session.send(new PacketChangeWidgetBackgroundActiveStateRsp(
                    materialId, Retcode.RET_INVALID_WIDGET_MATERIAL_ID));
            return;
        }
        synchronized (player) {
            if (request.getIsActive() && !player.getInventory().hasItem(materialId, 1)) {
                session.send(new PacketChangeWidgetBackgroundActiveStateRsp(
                        materialId, Retcode.RET_ITEM_NOT_EXIST));
                return;
            }
            player.setWidgetBackgroundActive(materialId, request.getIsActive());
            session.send(new PacketAllWidgetBackgroundActiveStateNotify(player));
            if (player.getTeamManager() != null) {
                player.getTeamManager().syncWidgetAbilities();
            }
            session.send(new PacketChangeWidgetBackgroundActiveStateRsp(materialId, Retcode.RET_SUCC));
        }
    }
}
