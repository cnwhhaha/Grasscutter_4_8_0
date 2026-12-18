package emu.grasscutter.server.packet.send;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityShopSheetInfoOuterClass.ActivityShopSheetInfo;
import emu.grasscutter.net.proto.GetActivityShopSheetInfoRspOuterClass.GetActivityShopSheetInfoRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass;
import emu.grasscutter.utils.helpers.DateHelper;
import java.util.*;

public class PacketGetActivityShopSheetInfoRsp extends BasePacket {

    public PacketGetActivityShopSheetInfoRsp(int shopType) {
        super(PacketOpcodes.GetActivityShopSheetInfoRsp);

        var sheetInfo = GameData.getActivityShopDataMap().get(shopType);
        ActivityConfigItem activityConfigItem = null;

        if (sheetInfo != null) {
            activityConfigItem =
                    ActivityManager.getScheduleActivityConfigMap().get(sheetInfo.getScheduleId());
        }

        if (sheetInfo == null || activityConfigItem == null) {
            setData(
                    GetActivityShopSheetInfoRsp.newBuilder()
                            .setShopType(shopType)
                            .setRetcode(RetcodeOuterClass.Retcode.RET_SHOP_NOT_OPEN_VALUE)
                            .build());
            return;
        }

        List<ActivityShopSheetInfo> sheetInfos = new ArrayList<>(sheetInfo.getSheetList().size());
        for (int id : sheetInfo.getSheetList()) {
            sheetInfos.add(
                    ActivityShopSheetInfo.newBuilder()
                            .setSheetId(id)
                            .setBeginTime(DateHelper.getUnixTime(activityConfigItem.getBeginTime()))
                            .setEndTime(DateHelper.getUnixTime(activityConfigItem.getEndTime()))
                            .build());
        }

        setData(
                GetActivityShopSheetInfoRsp.newBuilder()
                        .setShopType(shopType)
                        .addAllSheetInfoList(sheetInfos)
                        .build());
    }
}
