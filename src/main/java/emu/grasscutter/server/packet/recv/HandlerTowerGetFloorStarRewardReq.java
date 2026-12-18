package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TowerGetFloorStarRewardReqOuterClass.TowerGetFloorStarRewardReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketTowerGetFloorStarRewardRsp;

@Opcodes(PacketOpcodes.TowerGetFloorStarRewardReq)
public class HandlerTowerGetFloorStarRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        int floor = TowerGetFloorStarRewardReq.parseFrom(payload).getFloorId();
        session.send(
                new PacketTowerGetFloorStarRewardRsp(
                        floor, session.getPlayer().getTowerManager().claimStarRewards(floor)));
    }
}
