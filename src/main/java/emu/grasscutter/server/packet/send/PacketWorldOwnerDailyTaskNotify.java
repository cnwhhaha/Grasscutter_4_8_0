package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.dailytask.DailyCommissionBoard;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.WorldOwnerDailyTaskNotifyOuterClass.WorldOwnerDailyTaskNotify;

public class PacketWorldOwnerDailyTaskNotify extends BasePacket {
    public PacketWorldOwnerDailyTaskNotify(DailyCommissionBoard board) {
        super(PacketOpcodes.WorldOwnerDailyTaskNotify);
        var proto =
                WorldOwnerDailyTaskNotify.newBuilder()
                        .setFilterCityId(board.getCityId())
                        .setFinishedDailyTaskNum(board.finishedCount());
        board.getTasks().forEach(t -> proto.addTaskList(t.toProto()));
        setData(proto);
    }
}
