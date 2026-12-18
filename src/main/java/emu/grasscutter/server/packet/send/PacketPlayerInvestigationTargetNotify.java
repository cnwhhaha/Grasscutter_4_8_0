package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PlayerInvestigationAllInfoNotifyOuterClass.PlayerInvestigationAllInfoNotify;
import emu.grasscutter.net.proto.PlayerInvestigationTargetNotifyOuterClass.PlayerInvestigationTargetNotify;

public final class PacketPlayerInvestigationTargetNotify extends BasePacket {
    public PacketPlayerInvestigationTargetNotify(PlayerInvestigationAllInfoNotify snapshot) {
        super(PacketOpcodes.PlayerInvestigationTargetNotify);
        setData(PlayerInvestigationTargetNotify.newBuilder()
                .addAllInvestigationTargetList(snapshot.getInvestigationTargetListList()));
    }
}
