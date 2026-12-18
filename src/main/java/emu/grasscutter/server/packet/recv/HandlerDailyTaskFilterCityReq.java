package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.player.DailyTaskUnlock52;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DailyTaskFilterCityReqOuterClass.DailyTaskFilterCityReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.DailyTaskFilterCityReq)
public final class HandlerDailyTaskFilterCityReq extends PacketHandler {
    @Override public void handle(GameSession session,byte[] header,byte[] payload) throws Exception {
        DailyTaskUnlock52.selectCity(session.getPlayer(),DailyTaskFilterCityReq.parseFrom(payload).getCityId());
    }
}
