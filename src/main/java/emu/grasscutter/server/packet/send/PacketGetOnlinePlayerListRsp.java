package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetOnlinePlayerListRspOuterClass.GetOnlinePlayerListRsp;
import java.util.List;

public class PacketGetOnlinePlayerListRsp extends BasePacket {
    public PacketGetOnlinePlayerListRsp(Player session) {
        super(PacketOpcodes.GetOnlinePlayerListRsp);

        List<Player> players =
                session.getServer().getPlayers().values().stream()
                        .filter(player -> player.getUid() != session.getUid() && player.isOnline())
                        .filter(player -> player.getWorld() != null && player.getWorld().getHost() == player)
                        .limit(50)
                        .toList();

        GetOnlinePlayerListRsp.Builder proto = GetOnlinePlayerListRsp.newBuilder();

        if (players.size() != 0) {
            for (Player player : players) {
                proto.addPlayerInfoList(player.getOnlinePlayerInfo());
            }
        }

        this.setData(proto);
    }
}
