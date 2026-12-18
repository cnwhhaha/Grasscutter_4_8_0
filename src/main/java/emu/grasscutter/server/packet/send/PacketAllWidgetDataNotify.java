package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto.AllWidgetDataNotifyOuterClass.AllWidgetDataNotify;
import java.util.List;

public class PacketAllWidgetDataNotify extends BasePacket {

    public PacketAllWidgetDataNotify(Player player) {
        super(PacketOpcodes.AllWidgetDataNotify);

        AllWidgetDataNotify.Builder proto =
                AllWidgetDataNotify.newBuilder()
                        .addAllBackgroundActiveWidgetList(player.getBackgroundActiveWidgetList())
                        .setLunchBoxData(player.getLunchBoxData())
                        .addAllOneoffGatherPointDetectorDataList(List.of())
                        .addAllCoolDownGroupDataList(List.of())
                        .addAllAnchorPointList(player.getPortableAnchorData())
                        .addAllClientCollectorDataList(List.of())
                        .addAllNormalCoolDownDataList(List.of());

        proto.addAllSlotList(player.getWidgetSlots());

        var cage = emu.grasscutter.net.proto48.WispCageMessages48.data(player);
        if (cage.length != 0)
            proto.mergeUnknownFields(
                    com.google.protobuf.UnknownFieldSet.newBuilder()
                            .addField(
                                    emu.grasscutter.net.proto48.WispCageMessages48.MODEL_ALL_WIDGET_FIELD,
                                    com.google.protobuf.UnknownFieldSet.Field.newBuilder()
                                            .addLengthDelimited(com.google.protobuf.ByteString.copyFrom(cage))
                                            .build())
                            .build());

        AllWidgetDataNotify protoData = proto.build();

        this.setData(protoData);
    }
}
