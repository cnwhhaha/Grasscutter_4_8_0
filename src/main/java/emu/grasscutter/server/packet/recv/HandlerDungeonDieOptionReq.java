package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DungeonDieOptionReqOuterClass.DungeonDieOptionReq;
import emu.grasscutter.net.proto.PlayerDieOptionOuterClass.PlayerDieOption;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketDungeonDieOptionRsp;

@Opcodes(PacketOpcodes.DungeonDieOptionReq)
public class HandlerDungeonDieOptionReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        DungeonDieOptionReq req = DungeonDieOptionReq.parseFrom(payload);
        var dieOption = req.getDieOption();
        if (req.getIsQuitImmediately()) {
            session.getPlayer().getServer().getDungeonSystem().exitDungeon(session.getPlayer());
        } else if (dieOption == PlayerDieOption.DIE_OPT_REVIVE) {
            session.getPlayer().getTeamManager().respawnTeam();
        }
        session.send(new PacketDungeonDieOptionRsp(dieOption));
    }
}
