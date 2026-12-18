package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.data.excels.HomeWorldModuleData;
import emu.grasscutter.game.home.*;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;

class HomeInteractionsV57ProtocolTest {
    static final String SCHEMA = "home-interactions-4.8.pb";

    @Test
    void realModuleResourcesKeepTheirDistinctIdsAndBothSceneTypes() throws Exception {
        var modules =
                JsonUtils.loadToList(
                        Path.of("resources/ExcelBinOutput/HomeworldModuleExcelConfigData.json"),
                        HomeWorldModuleData.class);
        assertEquals(
                modules.size(), modules.stream().map(HomeWorldModuleData::getId).distinct().count());
        assertTrue(
                modules.stream()
                        .allMatch(
                                m ->
                                        m.getId() > 0
                                                && m.getWorldSceneId() > 2000
                                                && m.getDefaultRoomSceneId() >= 2200));
    }

    @Test
    void chooseAndSwitchUseActualNativeCommandsAndModuleTags() throws Exception {
        assertEquals(4848, Protocol48.opcode("HomeChooseModuleReq"));
        var choose =
                HomeChooseModuleReqOuterClass.HomeChooseModuleReq.parseFrom(
                        Protocol48.inbound(
                                "HomeChooseModuleReq",
                                message(SCHEMA, "EFPJMGMCNML", 11, 3).build().toByteArray()));
        assertEquals(3, choose.getModuleId());
        var reply =
                parse(
                        SCHEMA,
                        "IKDLPECAOGK",
                        Protocol48.outbound(
                                "HomeChooseModuleRsp",
                                HomeChooseModuleRspOuterClass.HomeChooseModuleRsp.newBuilder()
                                        .setModuleId(3)
                                        .setRetcode(9726)
                                        .build()
                                        .toByteArray()));
        assertEquals(3, field(reply, 1));
        assertEquals(9726, field(reply, 13));
        assertEquals(8401, Protocol48.opcode("HomeChangeModuleReq"));
        assertEquals(28537, Protocol48.opcode("HomeChooseModuleRsp"));
        assertEquals(21590, Protocol48.opcode("HomeChangeModuleRsp"));
        var change =
                HomeChangeModuleReqOuterClass.HomeChangeModuleReq.parseFrom(
                        Protocol48.inbound(
                                "HomeChangeModuleReq", message(SCHEMA, "NJOOHLHCBMD", 4, 2).build().toByteArray()));
        assertEquals(2, change.getTargetModuleId());
    }

    @Test
    void homeCompSyncContainsUnlocksSeenAndRewards() throws Exception {
        var model =
                PlayerHomeCompInfoOuterClass.PlayerHomeCompInfo.newBuilder()
                        .addAllUnlockedModuleIdList(List.of(1, 2, 3))
                        .addSeenModuleIdList(2)
                        .addLevelupRewardGotLevelList(5)
                        .build();
        var nativeInfo =
                parse(
                        SCHEMA, "LJDMFCDJOLL", Protocol48.outbound("PlayerHomeCompInfo", model.toByteArray()));
        assertEquals(List.of(1, 2, 3), field(nativeInfo, 6));
        assertEquals(List.of(2), field(nativeInfo, 5));
        assertEquals(List.of(5), field(nativeInfo, 3));
    }

    @Test
    void basicInfoIdentifiesOwnerModuleAndRoom() throws Exception {
        var model =
                HomeBasicInfoOuterClass.HomeBasicInfo.newBuilder()
                        .setHomeOwnerUid(12345)
                        .setCurModuleId(3)
                        .setCurRoomSceneId(2201)
                        .build();
        var nativeInfo =
                parse(SCHEMA, "IIEEINHDIHO", Protocol48.outbound("HomeBasicInfo", model.toByteArray()));
        assertEquals(12345, field(nativeInfo, 9));
        assertEquals(3, field(nativeInfo, 5));
        assertEquals(2201, field(nativeInfo, 13));
    }

    @Test
    void furnitureRotationAndBothListsSurviveNativeSaveAndReload() throws Exception {
        var furniture =
                HomeFurnitureDataOuterClass.HomeFurnitureData.newBuilder()
                        .setFurnitureId(373501)
                        .setGuid(71)
                        .setSpawnPos(new Position(1, 2, 3).toProto())
                        .setSpawnRot(new Position(0, 135, 0).toProto())
                        .build();
        var nativeFurniture =
                parse(
                        SCHEMA,
                        "EDJINGFJAMM",
                        Protocol48.outbound("HomeFurnitureData", furniture.toByteArray()));
        assertTrue(
                nativeFurniture.hasField(nativeFurniture.getDescriptorForType().findFieldByNumber(13)));
        var block =
                HomeBlockArrangementInfoOuterClass.HomeBlockArrangementInfo.newBuilder()
                        .setBlockId(1)
                        .setIsUnlocked(true)
                        .addDeployFurniureList(furniture)
                        .addPersistentFurnitureList(furniture.toBuilder().setGuid(72))
                        .build();
        var nativeBlock =
                parse(
                        SCHEMA,
                        "EDNPHDCLDMH",
                        Protocol48.outbound("HomeBlockArrangementInfo", block.toByteArray()));
        assertEquals(71, field((Message) ((List<?>) field(nativeBlock, 11)).get(0), 7));
        assertEquals(72, field((Message) ((List<?>) field(nativeBlock, 3)).get(0), 7));
        var decoded =
                HomeBlockArrangementInfoOuterClass.HomeBlockArrangementInfo.parseFrom(
                        Protocol48.inbound("HomeBlockArrangementInfo", nativeBlock.toByteArray()));
        var stored = HomeBlockItem.of().build();
        stored.update(decoded, null);
        assertEquals(135, stored.toProto().getDeployFurniureList(0).getSpawnRot().getY());
        assertEquals(72, stored.toProto().getPersistentFurnitureList(0).getGuid());
    }

    @Test
    void unmodeledNativeLayoutFeaturesRoundTripWhileEditableFieldsChange() throws Exception {
        var nativeLayout = message(SCHEMA, "LLPHFKAABIC", 8, 2001, 5, 7);
        var vectorDescriptor =
                nativeLayout.getDescriptorForType().findFieldByNumber(944).getMessageType();
        var vector =
                DynamicMessage.newBuilder(vectorDescriptor)
                        .setField(vectorDescriptor.findFieldByNumber(1), 12f)
                        .build();
        nativeLayout.setField(nativeLayout.getDescriptorForType().findFieldByNumber(944), vector);
        var model =
                HomeSceneArrangementInfoOuterClass.HomeSceneArrangementInfo.parseFrom(
                        Protocol48.inbound("HomeSceneArrangementInfo", nativeLayout.build().toByteArray()));
        var stored =
                HomeSceneItem.of()
                        .sceneId(2001)
                        .blockItems(new HashMap<>())
                        .bornPos(new Position(5, 6, 7))
                        .bornRot(new Position(0, 90, 0))
                        .djinnPos(new Position(8, 9, 10))
                        .build();
        stored.update(model, null);
        assertEquals(5, stored.getBornPos().getX()); // Absent position must not reset to zero.
        var output =
                parse(
                        SCHEMA,
                        "LLPHFKAABIC",
                        Protocol48.outbound("HomeSceneArrangementInfo", stored.toProto().toByteArray()));
        assertEquals(7, field(output, 5));
        assertEquals(vector, field(output, 944));
        assertFalse(output.getUnknownFields().hasField(60001));
    }

    @Test
    void electrogranaBuffCarriesItsUidIdAndTeamType() throws Exception {
        var model =
                ServerBuffOuterClass.ServerBuff.newBuilder()
                        .setServerBuffUid(8)
                        .setServerBuffId(500301)
                        .setServerBuffType(2)
                        .build();
        var nativeBuff =
                parse(SCHEMA, "EHIENGBKMOH", Protocol48.outbound("ServerBuff", model.toByteArray()));
        assertEquals(8, field(nativeBuff, 1));
        assertEquals(500301, field(nativeBuff, 2));
        assertEquals(2, field(nativeBuff, 3));
    }
}
