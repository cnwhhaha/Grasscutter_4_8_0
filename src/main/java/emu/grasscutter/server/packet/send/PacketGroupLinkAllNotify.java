package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.GroupLinkAllNotifyOuterClass.GroupLinkAllNotify;
import emu.grasscutter.net.proto.GroupLinkBundleOuterClass.GroupLinkBundle;
import java.util.Collection;

public final class PacketGroupLinkAllNotify extends BasePacket {
    public PacketGroupLinkAllNotify(Collection<GroupLinkBundle> bundles) {
        super(PacketOpcodes.GroupLinkAllNotify);
        setData(GroupLinkAllNotify.newBuilder().addAllBundleList(bundles));
    }
}
