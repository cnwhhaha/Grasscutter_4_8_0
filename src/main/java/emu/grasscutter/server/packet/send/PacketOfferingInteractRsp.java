package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.OfferingInteractRspOuterClass.OfferingInteractRsp;

public final class PacketOfferingInteractRsp extends BasePacket {
    public PacketOfferingInteractRsp(Player player, int error) {
        super(PacketOpcodes.OfferingInteractRsp);
        setData(
                OfferingInteractRsp.newBuilder()
                        .setRetcode(error)
                        .setOfferingData(FountainOffering48.snapshot(player)));
    }
}
