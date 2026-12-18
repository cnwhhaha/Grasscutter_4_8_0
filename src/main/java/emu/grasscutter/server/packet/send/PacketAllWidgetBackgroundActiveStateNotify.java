package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AllWidgetBackgroundActiveStateNotifyOuterClass.AllWidgetBackgroundActiveStateNotify;

public final class PacketAllWidgetBackgroundActiveStateNotify extends BasePacket {
    public PacketAllWidgetBackgroundActiveStateNotify(Player player) {
        super(PacketOpcodes.AllWidgetBackgroundActiveStateNotify);
        setData(AllWidgetBackgroundActiveStateNotify.newBuilder()
                .addAllBackgroundActiveWidgetList(player.getBackgroundActiveWidgetList()));
    }
}
