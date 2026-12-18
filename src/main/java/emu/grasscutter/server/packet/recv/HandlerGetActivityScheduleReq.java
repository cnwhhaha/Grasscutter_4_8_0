package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGetActivityScheduleRsp;

@Opcodes(PacketOpcodes.GetActivityScheduleReq)
public class HandlerGetActivityScheduleReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        session.send(new PacketGetActivityScheduleRsp(
                session.getPlayer().getActivityManager().getActivityConfigs()));
    }
}
