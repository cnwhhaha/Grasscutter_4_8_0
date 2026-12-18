package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.WidgetGadgetAllDataNotifyOuterClass.WidgetGadgetAllDataNotify;

public class PacketWidgetGadgetAllDataNotify extends BasePacket {

    public PacketWidgetGadgetAllDataNotify() {
        this(java.util.List.of());
    }

    public PacketWidgetGadgetAllDataNotify(
            java.util.List<emu.grasscutter.net.proto.WidgetGadgetDataOuterClass.WidgetGadgetData> data) {
        super(PacketOpcodes.WidgetGadgetAllDataNotify);

        WidgetGadgetAllDataNotify proto =
                WidgetGadgetAllDataNotify.newBuilder().addAllWidgetGadgetData(data).build();

        this.setData(proto);
    }
}
