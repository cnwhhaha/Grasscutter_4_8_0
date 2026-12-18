package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.dailytask.DailyCommissionBoard;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DailyTaskDataNotifyOuterClass.DailyTaskDataNotify;

public class PacketDailyTaskDataNotify extends BasePacket {
    public PacketDailyTaskDataNotify(DailyCommissionBoard board) {
        super(PacketOpcodes.DailyTaskDataNotify);
        setData(
                DailyTaskDataNotify.newBuilder()
                        .setFinishedNum(board.finishedCount())
                        .setScoreRewardId(board.getScoreRewardId())
                        .setIsTakenScoreReward(board.isScoreRewardTaken()));
    }
}
