package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ItemParamOuterClass.ItemParam;
import emu.grasscutter.net.proto.TakeCompoundOutputRspOuterClass.TakeCompoundOutputRsp;

public final class PacketTakeCompoundOutputRsp extends BasePacket {
    public PacketTakeCompoundOutputRsp(Iterable<ItemParam> items, int retcode) {
        super(PacketOpcodes.TakeCompoundOutputRsp);
        setData(TakeCompoundOutputRsp.newBuilder().setRetcode(retcode).addAllItemList(items));
    }
}
