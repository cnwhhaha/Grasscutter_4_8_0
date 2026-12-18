package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.quest.GameQuest;
import emu.grasscutter.game.quest.StatueInteraction48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.QuestListUpdateNotifyOuterClass.QuestListUpdateNotify;
import java.util.List;

public class PacketQuestListUpdateNotify extends BasePacket {

    public PacketQuestListUpdateNotify(emu.grasscutter.game.player.Player player) {
        super(PacketOpcodes.QuestListUpdateNotify);
        this.setData(QuestListUpdateNotify.newBuilder()
                .addAllQuestList(StatueInteraction48.unlockedQuestStates(player).values()).build());
    }

    public PacketQuestListUpdateNotify(GameQuest quest) {
        super(PacketOpcodes.QuestListUpdateNotify);

        QuestListUpdateNotify proto =
                QuestListUpdateNotify.newBuilder().addQuestList(StatueInteraction48.snapshot(quest)).build();

        this.setData(proto);
    }

    public PacketQuestListUpdateNotify(List<GameQuest> quests) {
        super(PacketOpcodes.QuestListUpdateNotify);
        var proto = QuestListUpdateNotify.newBuilder();
        for (GameQuest quest : quests) {
            proto.addQuestList(StatueInteraction48.snapshot(quest));
        }
        proto.build();

        this.setData(proto);
    }
}
