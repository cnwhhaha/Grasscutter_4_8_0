package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketDailyTaskRewardRsp;

@Opcodes(1)
public class HandlerDailyTaskRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        var player = session.getPlayer();
        var board = player.getPlayerProgress().getDailyCommissionBoard();
        boolean claimed = board.claimScoreReward(player);
        session.send(new PacketDailyTaskRewardRsp(claimed ? 0 : 1));
    }
}
