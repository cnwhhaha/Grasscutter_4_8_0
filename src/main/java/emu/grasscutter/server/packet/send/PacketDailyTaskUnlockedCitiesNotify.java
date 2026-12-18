package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DailyTaskUnlockedCitiesNotifyOuterClass.DailyTaskUnlockedCitiesNotify;

public final class PacketDailyTaskUnlockedCitiesNotify extends BasePacket {
    public PacketDailyTaskUnlockedCitiesNotify(Iterable<Integer> cities) {
        super(PacketOpcodes.DailyTaskUnlockedCitiesNotify);
        setData(DailyTaskUnlockedCitiesNotify.newBuilder().addAllUnlockedCityList(cities));
    }
}
