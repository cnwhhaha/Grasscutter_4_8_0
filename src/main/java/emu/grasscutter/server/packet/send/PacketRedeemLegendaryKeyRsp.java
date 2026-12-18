package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RedeemLegendaryKeyRspOuterClass.RedeemLegendaryKeyRsp;

public class PacketRedeemLegendaryKeyRsp extends BasePacket {
    public PacketRedeemLegendaryKeyRsp(int count, int retcode) {
        super(PacketOpcodes.RedeemLegendaryKeyRsp);
        setData(RedeemLegendaryKeyRsp.newBuilder().setLegendaryKeyCount(count).setRetcode(retcode));
    }
}
