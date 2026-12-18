package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DailyTaskFilterCityRspOuterClass.DailyTaskFilterCityRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public final class PacketDailyTaskFilterCityRsp extends BasePacket {
    public PacketDailyTaskFilterCityRsp(int city,Retcode result) {
        super(PacketOpcodes.DailyTaskFilterCityRsp);
        setData(DailyTaskFilterCityRsp.newBuilder().setCityId(city).setRetcode(result.getNumber()));
    }
}
