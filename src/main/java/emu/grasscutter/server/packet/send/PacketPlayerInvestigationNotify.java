package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PlayerInvestigationAllInfoNotifyOuterClass.PlayerInvestigationAllInfoNotify;
import emu.grasscutter.net.proto.PlayerInvestigationNotifyOuterClass.PlayerInvestigationNotify;

/** Incremental notification also refreshes an already open handbook. */
public final class PacketPlayerInvestigationNotify extends BasePacket {
    public PacketPlayerInvestigationNotify(PlayerInvestigationAllInfoNotify snapshot) {
        super(PacketOpcodes.PlayerInvestigationNotify);
        setData(PlayerInvestigationNotify.newBuilder()
                .addAllInvestigationList(snapshot.getInvestigationListList()));
    }
}
