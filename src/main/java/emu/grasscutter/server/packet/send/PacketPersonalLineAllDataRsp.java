package emu.grasscutter.server.packet.send;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PersonalLineAllDataRspOuterClass;
import java.util.*;
import java.util.stream.Collectors;
import com.google.protobuf.UnknownFieldSet;

public class PacketPersonalLineAllDataRsp extends BasePacket {

    public PacketPersonalLineAllDataRsp(Player player) {
        super(PacketOpcodes.PersonalLineAllDataRsp);
        var proto = PersonalLineAllDataRspOuterClass.PersonalLineAllDataRsp.newBuilder()
                .setLegendaryKeyCount(player.getLegendaryKey())
                .setCurFinishedDailyTaskCount(player.getProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM));
        var finished = UnknownFieldSet.Field.newBuilder();
        GameData.getPersonalLineDataMap().values().stream()
                .sorted(Comparator.comparingInt(emu.grasscutter.data.excels.PersonalLineData::getId))
                .forEach(line -> {
                    if (PersonalLineProgress.isFinished(player, line)) {
                        finished.addVarint(line.getId());
                        return;
                    }
                    if (PersonalLineProgress.isStarted(player, line)) {
                        proto.addOngoingPersonalLineList(line.getId());
                    } else {
                        var lock = PersonalLineProgress.lock(player, line);
                        if (lock == null) proto.addCanBeUnlockedPersonalLineList(line.getId());
                        else proto.addLockedPersonalLineList(lock);
                    }
                });
        // Internal carrier for the completed list, absent from the legacy generated schema.
        proto.mergeUnknownFields(UnknownFieldSet.newBuilder().addField(60000, finished.build()).build());
        this.setData(proto);
    }

    public PacketPersonalLineAllDataRsp(Collection<GameMainQuest> gameMainQuestList) {
        super(PacketOpcodes.PersonalLineAllDataRsp);

        var proto = PersonalLineAllDataRspOuterClass.PersonalLineAllDataRsp.newBuilder();

        var questList =
                gameMainQuestList.stream()
                        .map(GameMainQuest::getChildQuests)
                        .map(Map::values)
                        .flatMap(Collection::stream)
                        .map(GameQuest::getSubQuestId)
                        .collect(Collectors.toSet());

        GameData.getPersonalLineDataMap().values().stream()
                .filter(i -> !questList.contains(i.getStartQuestId()))
                .forEach(i -> proto.addCanBeUnlockedPersonalLineList(i.getId()));

        this.setData(proto);
    }
}
