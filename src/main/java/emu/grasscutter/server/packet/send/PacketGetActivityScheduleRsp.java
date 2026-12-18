package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.activity.ActivityConfigItem;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetActivityScheduleRspOuterClass.GetActivityScheduleRsp;
import java.util.Collection;

public class PacketGetActivityScheduleRsp extends BasePacket {
    public PacketGetActivityScheduleRsp(Collection<ActivityConfigItem> activities) {
        super(PacketOpcodes.GetActivityScheduleRsp);
        var proto = GetActivityScheduleRsp.newBuilder();
        activities.forEach(item -> proto.addActivityScheduleList(item.toScheduleProto()));
        setData(proto);
    }
}
