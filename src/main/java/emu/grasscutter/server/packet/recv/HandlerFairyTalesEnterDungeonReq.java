package emu.grasscutter.server.packet.recv;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.activity.FairyTalesCombat48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.FairyTalesCombatMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(1)
public final class HandlerFairyTalesEnterDungeonReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) {
        int retcode = -1;
        try {
            var request = UnknownFieldSet.parseFrom(payload);
            retcode = FairyTalesCombat48.enter(session.getPlayer(),
                    session.getServer().getDungeonSystem(), request);
            Grasscutter.getLogger().info("[FairyCombat] UID {} level {} difficulty {} entry retcode {}",
                    session.getPlayer().getUid(),
                    emu.grasscutter.net.proto48.ClientPlayMessages48.integer(request, 2),
                    emu.grasscutter.net.proto48.ClientPlayMessages48.integer(request, 4), retcode);
        } catch (Exception error) {
            Grasscutter.getLogger().warn("[FairyCombat] UID {} could not enter Metropole Trials",
                    session.getPlayer().getUid(), error);
        }
        session.send(FairyTalesCombatMessages48.enterReply(retcode));
    }
}
