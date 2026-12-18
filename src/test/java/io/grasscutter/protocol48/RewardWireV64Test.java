package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** These tests also run unchanged against the preserved v63 JAR. */
class RewardWireV64Test {
    static final String SCHEMA = "rewards-widgets-4.8.pb";

    @Test
    void foodTargetGuidSurvivesNativeRequest() throws Exception {
        var req = message(SCHEMA, "NBJFGDJFHDA", 7, 1);
        req.setField(req.getDescriptorForType().findFieldByNumber(3), 0x1234567800000059L);
        req.setField(req.getDescriptorForType().findFieldByNumber(4), 0x2345678900000010L);
        var result =
                UseItemReqOuterClass.UseItemReq.parseFrom(
                        Protocol48.inbound("UseItemReq", req.build().toByteArray()));
        assertEquals(0x1234567800000059L, result.getTargetGuid());
        assertEquals(0x2345678900000010L, result.getGuid());
    }

    @Test
    void anchorIdSurvivesNativeNotification() throws Exception {
        var model =
                AnchorPointDataOuterClass.AnchorPointData.newBuilder()
                        .setAnchorPointId(93)
                        .setSceneId(3)
                        .setEndTime(12345)
                        .build();
        var result =
                parse(SCHEMA, "HMJFNDLCDEN", Protocol48.outbound("AnchorPointData", model.toByteArray()));
        assertEquals(93, field(result, 13));
    }

    @Test
    void battlepassRewardAndSelectionSurviveNativeRequest() throws Exception {
        var tag = message(SCHEMA, "DHBNPNGLODL", 2, 10, 4, 12345);
        var option = message(SCHEMA, "MBIMONMFEDI", 6, 2);
        option.setField(option.getDescriptorForType().findFieldByNumber(7), tag.build());
        var result =
                BattlePassRewardTakeOptionOuterClass.BattlePassRewardTakeOption.parseFrom(
                        Protocol48.inbound("BattlePassRewardTakeOption", option.build().toByteArray()));
        assertEquals(12345, result.getTag().getRewardId());
        assertEquals(2, result.getOptionIdx());
    }

    @ParameterizedTest
    @CsvSource({
        "AvatarFetterLevelRewardReq,4341",
        "AvatarFetterLevelRewardRsp,8799",
        "TakeAchievementRewardReq,24434",
        "TakeAchievementRewardRsp,4570",
        "TakeAchievementGoalRewardReq,23289",
        "TakeAchievementGoalRewardRsp,20203",
        "GetMailItemReq,25045",
        "GetHomeLevelUpRewardReq,2118",
        "GetHomeLevelUpRewardRsp,9074",
        "AnchorPointOpReq,7589",
        "AnchorPointOpRsp,7455",
        "ReceivedTrialAvatarActivityRewardReq,29904",
        "ReceivedTrialAvatarActivityRewardRsp,28619"
    })
    void rewardButtonsHaveNativeCommands(String name, int id) {
        assertEquals(id, Protocol48.opcode(name));
    }

    @Test
    void trialRewardFlagsAreIndependentAndVisible() throws Exception {
        var model =
                TrialAvatarActivityRewardDetailInfoOuterClass.TrialAvatarActivityRewardDetailInfo
                        .newBuilder()
                        .setTrialAvatarIndexId(55)
                        .setRewardId(123)
                        .setPassedDungeon(true)
                        .setReceivedReward(false)
                        .build();
        var result =
                parse(
                        SCHEMA,
                        "HMPPHJDNEMD",
                        Protocol48.outbound("TrialAvatarActivityRewardDetailInfo", model.toByteArray()));
        assertEquals(true, field(result, 6));
        assertEquals(false, field(result, 2));
        assertEquals(55, field(result, 8));
        assertEquals(123, field(result, 7));
    }
}
