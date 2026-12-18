package emu.grasscutter.server.packet.send;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.player.Player;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DungeonEntryBlockReasonOuterClass.DungeonEntryBlockReason;
import emu.grasscutter.net.proto.DungeonEntryCondOuterClass.DungeonEntryCond;
import emu.grasscutter.net.proto.GetDungeonEntryExploreConditionRspOuterClass.GetDungeonEntryExploreConditionRsp;

public class PacketGetDungeonEntryExploreConditionRsp extends BasePacket {
    public PacketGetDungeonEntryExploreConditionRsp(int dungeonId) {
        this(null, dungeonId);
    }

    public PacketGetDungeonEntryExploreConditionRsp(Player player, int dungeonId) {
        super(PacketOpcodes.GetDungeonEntryExploreConditionRsp);
        var data = GameData.getDungeonEntryDataMap().get(dungeonId);
        var proto = GetDungeonEntryExploreConditionRsp.newBuilder();
        if (data == null) {
            proto.setRetcode(-1);
        } else {
            var condition = DungeonEntryCond.newBuilder();
            if (player != null && player.getLevel() < data.getLevelCondition()) {
                condition.setCondReason(DungeonEntryBlockReason.DUNGEON_ENTRY_REASON_LEVEL)
                        .setParam1(data.getLevelCondition());
            } else if (player != null && GAME_OPTIONS.questing.enabled && data.getQuestCondition() > 0) {
                var quest = player.getQuestManager().getMainQuestById(data.getQuestCondition());
                if (quest == null || !quest.isFinished()) condition
                        .setCondReason(DungeonEntryBlockReason.DUNGEON_ENTRY_REASON_QUEST)
                        .setParam1(data.getQuestCondition());
            }
            proto.setDungeonEntryCond(condition);
        }
        this.setData(proto);
    }
}
