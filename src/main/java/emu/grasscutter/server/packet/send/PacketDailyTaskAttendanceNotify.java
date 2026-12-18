package emu.grasscutter.server.packet.send;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.BasePacket;

/**
 * 4.8 BCJJEAAODOG (2971): initializes the shared commission/encounter-point progress bar. Native
 * field 12 is the total point threshold; the client divides it by its four-reward quota. The local
 * point scale is 1000 per reward. No encounter points have been earned or claimed here. Remaining
 * scalar meanings are unresolved and keep their protobuf zero defaults.
 */
public final class PacketDailyTaskAttendanceNotify extends BasePacket {
    public PacketDailyTaskAttendanceNotify() {
        super(1);
        setData(
                UnknownFieldSet.newBuilder()
                        .addField(12, UnknownFieldSet.Field.newBuilder().addVarint(4000).build())
                        .build()
                        .toByteArray());
    }
}
