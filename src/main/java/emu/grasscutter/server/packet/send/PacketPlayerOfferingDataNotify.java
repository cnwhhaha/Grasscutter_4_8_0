package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PlayerOfferingDataNotifyOuterClass.PlayerOfferingDataNotify;

public final class PacketPlayerOfferingDataNotify extends BasePacket {
    public PacketPlayerOfferingDataNotify(Player player) {
        super(PacketOpcodes.PlayerOfferingDataNotify);
        setData(
                PlayerOfferingDataNotify.newBuilder()
                        .addOfferingDataList(FountainOffering48.snapshot(player)));
    }
}
