package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TowerFloorRecordChangeNotifyOuterClass.TowerFloorRecordChangeNotify;
import emu.grasscutter.net.proto.TowerFloorRecordOuterClass.TowerFloorRecord;
import emu.grasscutter.net.proto.TowerLevelRecordOuterClass.TowerLevelRecord;

public class PacketTowerFloorRecordChangeNotify extends BasePacket {
    public PacketTowerFloorRecordChangeNotify(emu.grasscutter.game.tower.TowerLevelRecord record) {
        super(PacketOpcodes.TowerFloorRecordChangeNotify);
        var floor =
                TowerFloorRecord.newBuilder()
                        .setFloorId(record.getFloorId())
                        .setFloorStarRewardProgress(record.getFloorStarRewardProgress())
                        .putAllPassedLevelMap(record.getPassedLevelMap());
        record
                .getPassedLevelMap()
                .forEach(
                        (level, stars) ->
                                floor.addPassedLevelRecordList(
                                        TowerLevelRecord.newBuilder()
                                                .setLevelId(level)
                                                .addAllSatisfiedCondList(
                                                        java.util.stream.IntStream.rangeClosed(1, stars).boxed().toList())));
        setData(TowerFloorRecordChangeNotify.newBuilder().addTowerFloorRecordList(floor));
    }

    public PacketTowerFloorRecordChangeNotify(int floorId, int stars, boolean canEnterScheduleFloor) {
        super(PacketOpcodes.TowerFloorRecordChangeNotify);

        TowerFloorRecordChangeNotify proto =
                TowerFloorRecordChangeNotify.newBuilder()
                        .addTowerFloorRecordList(
                                TowerFloorRecord.newBuilder()
                                        .setFloorId(floorId)
                                        .setFloorStarRewardProgress(stars)
                                        .addPassedLevelRecordList(
                                                TowerLevelRecord.newBuilder()
                                                        .setLevelId(1)
                                                        .addSatisfiedCondList(1)
                                                        .addSatisfiedCondList(2)
                                                        .addSatisfiedCondList(3)
                                                        .build())
                                        .build())
                        .setIsFinishedEntranceFloor(canEnterScheduleFloor)
                        .build();

        this.setData(proto);
    }
}
