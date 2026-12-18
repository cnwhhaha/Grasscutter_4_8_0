package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;

public class PacketSetUpLunchBoxWidgetRsp extends BasePacket {

    public PacketSetUpLunchBoxWidgetRsp(LunchBoxDataOuterClass.LunchBoxData lunchBoxData) {
        this(lunchBoxData, RetcodeOuterClass.Retcode.RET_SUCC);
    }

    public PacketSetUpLunchBoxWidgetRsp(LunchBoxDataOuterClass.LunchBoxData lunchBoxData,
            RetcodeOuterClass.Retcode retcode) {
        super(PacketOpcodes.SetUpLunchBoxWidgetRsp);
        var rsp = SetUpLunchBoxWidgetRspOuterClass.SetUpLunchBoxWidgetRsp.newBuilder();
        rsp.setLunchBoxData(lunchBoxData);
        rsp.setRetcode(retcode.getNumber());

        setData(rsp.build());
    }
}
