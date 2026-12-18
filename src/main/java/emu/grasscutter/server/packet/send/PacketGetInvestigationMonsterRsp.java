package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.WorldDataSystem;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetInvestigationMonsterRspOuterClass;
import java.util.List;
import emu.grasscutter.data.GameData;

public class PacketGetInvestigationMonsterRsp extends BasePacket {

    public PacketGetInvestigationMonsterRsp(Player player, WorldDataSystem worldDataManager) {
        super(PacketOpcodes.GetInvestigationMonsterRsp);
        this.setData(GetInvestigationMonsterRspOuterClass.GetInvestigationMonsterRsp.newBuilder()
                .addAllMonsterList(worldDataManager.getWorldBosses(player)).build());
    }

    public PacketGetInvestigationMonsterRsp(
            Player player, WorldDataSystem worldDataManager, List<Integer> cityIdListList) {
        this(player, worldDataManager, cityIdListList, false);
    }

    public PacketGetInvestigationMonsterRsp(
            Player player, WorldDataSystem worldDataManager, List<Integer> cityIds, boolean forMark) {

        super(PacketOpcodes.GetInvestigationMonsterRsp);

        var resp = GetInvestigationMonsterRspOuterClass.GetInvestigationMonsterRsp.newBuilder().setIsForMark(forMark);

        var cities = cityIds.isEmpty() ? GameData.getInvestigationMonsterDataMap().values().stream()
                .map(emu.grasscutter.data.excels.InvestigationMonsterData::getCityId).distinct().sorted().toList()
                : cityIds.stream().distinct().toList();
        cities.forEach(
                id ->
                        resp.addAllMonsterList(worldDataManager.getInvestigationMonstersByCityId(player, id)));

        this.setData(resp.build());
    }
}
