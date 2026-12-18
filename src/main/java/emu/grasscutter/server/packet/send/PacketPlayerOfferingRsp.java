package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PlayerOfferingRspOuterClass.PlayerOfferingRsp;

public final class PacketPlayerOfferingRsp extends BasePacket {
    public PacketPlayerOfferingRsp(Player player, int error) {
        super(PacketOpcodes.PlayerOfferingRsp);
        setData(
                PlayerOfferingRsp.newBuilder()
                        .setRetcode(error)
                        .setOfferingData(FountainOffering48.snapshot(player)));
    }
}
