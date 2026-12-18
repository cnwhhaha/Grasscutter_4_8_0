package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.dailytask.DailyCommissionBoard;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DailyTaskProgressNotifyOuterClass.DailyTaskProgressNotify;

public class PacketDailyTaskProgressNotify extends BasePacket {
    public PacketDailyTaskProgressNotify(DailyCommissionBoard.Task task) {
        super(PacketOpcodes.DailyTaskProgressNotify);
        setData(DailyTaskProgressNotify.newBuilder().setInfo(task.toProto()));
    }
}
