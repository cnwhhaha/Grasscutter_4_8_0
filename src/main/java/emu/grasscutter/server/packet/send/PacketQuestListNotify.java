package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.game.quest.StatueInteraction48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.QuestListNotifyOuterClass.QuestListNotify;

public class PacketQuestListNotify extends BasePacket {

    public PacketQuestListNotify(Player player) {
        super(PacketOpcodes.QuestListNotify, true);

        QuestListNotify.Builder proto = QuestListNotify.newBuilder();
        var statueStates = StatueInteraction48.unlockedQuestStates(player);

        player
                .getQuestManager()
                .forEachQuest(
                        quest -> {
                            if (quest.getState() != QuestState.QUEST_STATE_UNSTARTED) {
                                var actual = quest.toProto();
                                var statue = statueStates.remove(quest.getSubQuestId());
                                proto.addQuestList(statue == null ? actual
                                        : actual.toBuilder().setState(statue.getState()).build());
                            }
                        });

        proto.addAllQuestList(statueStates.values());
        this.setData(proto);
    }
}
