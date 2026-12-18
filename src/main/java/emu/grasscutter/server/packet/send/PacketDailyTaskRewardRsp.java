package emu.grasscutter.server.packet.send;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.BasePacket;

/** 4.8 bonus reward response, verified against BFDGGCMHBKJ.COMBMGBCHEC. */
public class PacketDailyTaskRewardRsp extends BasePacket {
    public PacketDailyTaskRewardRsp(int retcode) {
        super(1);
        setData(
                UnknownFieldSet.newBuilder()
                        .addField(1, UnknownFieldSet.Field.newBuilder().addVarint(retcode).build())
                        .build()
                        .toByteArray());
    }
}
