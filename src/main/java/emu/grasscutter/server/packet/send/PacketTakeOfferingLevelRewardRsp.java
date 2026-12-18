package emu.grasscutter.server.packet.send;

import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.game.player.FountainOffering48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TakeOfferingLevelRewardRspOuterClass.TakeOfferingLevelRewardRsp;
import java.util.List;

public final class PacketTakeOfferingLevelRewardRsp extends BasePacket {
    public PacketTakeOfferingLevelRewardRsp(
            int offering, int level, int error, List<ItemParamData> rewards) {
        super(PacketOpcodes.TakeOfferingLevelRewardRsp);
        setData(
                TakeOfferingLevelRewardRsp.newBuilder()
                        .setOfferingId(offering)
                        .setTakeLevel(level)
                        .setRetcode(error)
                        .addAllItemList(rewards.stream().map(FountainOffering48::item).toList()));
    }
}
