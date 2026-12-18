package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGetDailyDungeonEntryInfoRsp;

/** The 4.8 handbook clears its cache when this notification is sent. */
@Opcodes(PacketOpcodes.InteractDailyDungeonInfoNotify)
public class HandlerInteractDailyDungeonInfoNotify extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        session.send(new PacketGetDailyDungeonEntryInfoRsp(session.getPlayer(), 0));
    }
}
