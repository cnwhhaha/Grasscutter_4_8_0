package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketPersonalLineAllDataRsp;
import emu.grasscutter.server.packet.send.PacketRedeemLegendaryKeyRsp;

@Opcodes(PacketOpcodes.RedeemLegendaryKeyReq)
public class HandlerRedeemLegendaryKeyReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        var player = session.getPlayer();
        synchronized (player) {
            int retcode;
            int completed = player.getProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM);
            if (player.getLegendaryKey() >= 3) {
                retcode = Retcode.RET_LEGENDARY_KEY_EXCEED_LIMIT_VALUE;
            } else if (completed < 8) {
                retcode = Retcode.RET_DAILY_TASK_NOT_ENOUGH_TO_REDEEM_VALUE;
            } else {
                player.setProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM, completed - 8);
                player.addLegendaryKey(1);
                player.save();
                retcode = 0;
            }
            session.send(new PacketRedeemLegendaryKeyRsp(player.getLegendaryKey(), retcode));
            if (retcode == 0) session.send(new PacketPersonalLineAllDataRsp(player));
        }
    }
}
