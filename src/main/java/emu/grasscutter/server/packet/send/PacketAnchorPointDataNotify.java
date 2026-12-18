package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AnchorPointDataNotifyOuterClass.AnchorPointDataNotify;

public class PacketAnchorPointDataNotify extends BasePacket {
    public PacketAnchorPointDataNotify(Player player) {
        super(PacketOpcodes.AnchorPointDataNotify);
        setData(
                AnchorPointDataNotify.newBuilder().addAllAnchorPointList(player.getPortableAnchorData()));
    }
}
