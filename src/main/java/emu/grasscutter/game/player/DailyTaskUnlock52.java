package emu.grasscutter.game.player;

import emu.grasscutter.data.GameData;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.*;
import java.util.List;

/** Daily commission region availability is separate from OpenState flags in 4.8. */
public final class DailyTaskUnlock52 {
    private DailyTaskUnlock52() {}

    public static List<Integer> cities(Player player) {
        if (!player.getPlayerProgress().isDailyTaskCitiesUnlocked()) return List.of();
        // The local resource pack also contains Natlan and non-country city records.
        return GameData.getCityDataMap()
                .keySet()
                .intStream()
                .filter(id -> id >= 1 && id <= 5)
                .sorted()
                .boxed()
                .toList();
    }

    public static void send(Player player) {
        if (!player.getPlayerProgress().isDailyTaskCitiesUnlocked()) return;
        player.getPlayerProgress().getDailyCommissionBoard().sync(player);
        player.sendPacket(new PacketDailyTaskUnlockedCitiesNotify(cities(player)));
        player.sendPacket(
                new PacketDailyTaskFilterCityRsp(
                        player.getPlayerProgress().getDailyTaskFilterCity(), Retcode.RET_SUCC));
    }

    public static void selectCity(Player player, int city) {
        synchronized (player) {
            var available = cities(player);
            if (available.isEmpty() || (city != 0 && !available.contains(city))) {
                player.sendPacket(new PacketDailyTaskFilterCityRsp(city, Retcode.RET_FAIL));
                return;
            }
            player.getPlayerProgress().setDailyTaskFilterCity(city);
            player.save();
            player.sendPacket(new PacketDailyTaskFilterCityRsp(city, Retcode.RET_SUCC));
        }
    }
}
