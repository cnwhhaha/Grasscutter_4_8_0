package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;

/** Publish rank eligibility, real objective progress and persistent reward states. */
public final class PacketPlayerInvestigationAllInfoNotify extends BasePacket {
    public PacketPlayerInvestigationAllInfoNotify(Player player) {
        super(PacketOpcodes.PlayerInvestigationAllInfoNotify);
        setData(emu.grasscutter.game.player.InvestigationProgress50.snapshot(player));
    }
}
