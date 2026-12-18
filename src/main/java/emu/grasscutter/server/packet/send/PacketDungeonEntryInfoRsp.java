package emu.grasscutter.server.packet.send;

import emu.grasscutter.data.common.PointData;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DungeonEntryInfoOuterClass.DungeonEntryInfo;
import emu.grasscutter.net.proto.DungeonEntryInfoRspOuterClass.DungeonEntryInfoRsp;
import emu.grasscutter.net.proto.DungeonEntryPointInfoOuterClass.DungeonEntryPointInfo;
import java.util.*;

public class PacketDungeonEntryInfoRsp extends BasePacket {

    public PacketDungeonEntryInfoRsp(List<DungeonEntryPointInfo> points) {
        super(PacketOpcodes.DungeonEntryInfoRsp);
        var proto = DungeonEntryInfoRsp.newBuilder().addAllDungeonEntryPointList(points);
        // Older callers and the entrance animation also consume the first point's list.
        if (!points.isEmpty()) {
            proto.setPointId(points.get(0).getPointId())
                    .addAllDungeonEntryList(points.get(0).getDungeonEntryListList());
        } else {
            proto.setRetcode(emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_ENTER_SCENE_FAIL_VALUE);
        }
        this.setData(proto);
    }

    public PacketDungeonEntryInfoRsp(int pointId, Collection<Integer> dungeonIds) {
        super(PacketOpcodes.DungeonEntryInfoRsp);
        var proto = DungeonEntryInfoRsp.newBuilder().setPointId(pointId);
        dungeonIds.forEach(id -> proto.addDungeonEntryList(DungeonEntryInfo.newBuilder().setDungeonId(id)));
        this.setData(proto);
    }

    public PacketDungeonEntryInfoRsp(PointData pointData) {
        super(PacketOpcodes.DungeonEntryInfoRsp);

        DungeonEntryInfoRsp.Builder proto =
                DungeonEntryInfoRsp.newBuilder().setPointId(pointData.getId());

        if (pointData.getDungeonIds() != null) {
            for (int dungeonId : pointData.getDungeonIds()) {
                DungeonEntryInfo info = DungeonEntryInfo.newBuilder().setDungeonId(dungeonId).build();
                proto.addDungeonEntryList(info);
            }
        }

        this.setData(proto);
    }

    /**
     * Used in conjunction with quest-related dungeons.
     *
     * @param pointData The data associated with the dungeon.
     * @param additional A collection of additional quest-related dungeon IDs.
     */
    public PacketDungeonEntryInfoRsp(PointData pointData, List<Integer> additional) {
        super(PacketOpcodes.DungeonEntryInfoRsp);

        var packet = DungeonEntryInfoRsp.newBuilder().setPointId(pointData.getId());

        // Add dungeon IDs from the point data.
        if (pointData.getDungeonIds() != null) {
            Arrays.stream(pointData.getDungeonIds())
                    .forEach(
                            id -> packet.addDungeonEntryList(DungeonEntryInfo.newBuilder().setDungeonId(id)));
        }

        // Add additional dungeon IDs.
        additional.forEach(
                id -> packet.addDungeonEntryList(DungeonEntryInfo.newBuilder().setDungeonId(id)));

        this.setData(packet);
    }

    public PacketDungeonEntryInfoRsp() {
        super(PacketOpcodes.DungeonEntryInfoRsp);

        DungeonEntryInfoRsp proto = DungeonEntryInfoRsp.newBuilder().setRetcode(1).build();

        this.setData(proto);
    }
}
