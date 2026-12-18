package emu.grasscutter.server.packet.send;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.WispCageMessages48;

public final class PacketWispCageDataNotify extends BasePacket {
    public PacketWispCageDataNotify(Player player) {
        super(23544);
        setData(
                UnknownFieldSet.newBuilder()
                        .addField(
                                1,
                                UnknownFieldSet.Field.newBuilder()
                                        .addLengthDelimited(ByteString.copyFrom(WispCageMessages48.data(player)))
                                        .build())
                        .build()
                        .toByteArray());
    }
}
