package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityCoinInfoNotifyOuterClass.ActivityCoinInfoNotify;
import java.util.Map;

public final class PacketActivityCoinInfoNotify extends BasePacket {
    public PacketActivityCoinInfoNotify(int activityId, int scheduleId, Map<Integer, Integer> coins) {
        super(PacketOpcodes.ActivityCoinInfoNotify);
        setData(ActivityCoinInfoNotify.newBuilder().setActivityId(activityId).setScheduleId(scheduleId)
                .putAllActivityCoinMap(coins));
    }
}
