package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.AbilityControlBlockOuterClass.AbilityControlBlock;
import emu.grasscutter.net.proto.AbilityEmbryoOuterClass.AbilityEmbryo;
import emu.grasscutter.net.proto.AvatarDataNotifyOuterClass.AvatarDataNotify;
import emu.grasscutter.net.proto.AvatarEnterSceneInfoOuterClass.AvatarEnterSceneInfo;
import emu.grasscutter.net.proto.AvatarInfoOuterClass.AvatarInfo;
import emu.grasscutter.net.proto.AvatarTeamOuterClass.AvatarTeam;
import emu.grasscutter.net.proto.EnterTypeOuterClass.EnterType;
import emu.grasscutter.net.proto.PingReqOuterClass.PingReq;
import emu.grasscutter.net.proto.PlayerDataNotifyOuterClass.PlayerDataNotify;
import emu.grasscutter.net.proto.PlayerEnterSceneInfoNotifyOuterClass.PlayerEnterSceneInfoNotify;
import emu.grasscutter.net.proto.PlayerEnterSceneNotifyOuterClass.PlayerEnterSceneNotify;
import emu.grasscutter.net.proto.PropValueOuterClass.PropValue;
import emu.grasscutter.net.proto.SceneAvatarInfoOuterClass.SceneAvatarInfo;
import emu.grasscutter.net.proto.SceneEntityAppearNotifyOuterClass.SceneEntityAppearNotify;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;
import emu.grasscutter.net.proto.SceneTeamAvatarOuterClass.SceneTeamAvatar;
import emu.grasscutter.net.proto.SceneTeamUpdateNotifyOuterClass.SceneTeamUpdateNotify;
import emu.grasscutter.net.proto.VectorOuterClass.Vector;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.proto48.SceneHandshake48;
import emu.grasscutter.server.packet.send.PacketPingRsp;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SceneProtocolTest {
    @Test
    void nativeTeamSnapshotMarksTheCurrentAvatarAsPresent() throws Exception {
        var avatar =
                SceneTeamAvatar.newBuilder()
                        .setEntityId(0x01000003)
                        .setSceneId(2001)
                        .setIsPlayerCurAvatar(true)
                        .setIsOnScene(true)
                        .build();
        var message =
                nativeMessage("AEHHBCPKHKD", Protocol48.outbound("SceneTeamAvatar", avatar.toByteArray()));
        assertEquals(true, field(message, 512));
        assertEquals(true, field(message, 5));
        var restored =
                SceneTeamAvatar.parseFrom(Protocol48.inbound("SceneTeamAvatar", message.toByteArray()));
        assertTrue(restored.getIsPlayerCurAvatar());
        assertTrue(restored.getIsOnScene());
    }

    private static final Descriptors.FileDescriptor NATIVE;

    static {
        try (var input = SceneProtocolTest.class.getResourceAsStream("/protocol48/scene-4.8.pb")) {
            NATIVE =
                    Descriptors.FileDescriptor.buildFrom(
                            DescriptorProtos.FileDescriptorProto.parseFrom(input),
                            new Descriptors.FileDescriptor[0]);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static DynamicMessage nativeMessage(String raw, byte[] bytes) throws Exception {
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), bytes);
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return message;
    }

    private static Object field(Message message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private static byte[] token(int tag, int value) {
        return UnknownFieldSet.newBuilder()
                .addField(tag, UnknownFieldSet.Field.newBuilder().addVarint(value).build())
                .build()
                .toByteArray();
    }

    @Test
    void playerDataPreservesPropertiesAndServerTime() throws Exception {
        var old =
                PlayerDataNotify.newBuilder()
                        .setNickName("local-test")
                        .setRegionId(1)
                        .setServerTime(1795019729000L)
                        .setIsFirstLoginToday(true)
                        .putPropMap(1001, PropValue.newBuilder().setType(1001).setIval(60).setVal(60).build())
                        .build();
        var message =
                nativeMessage("CGLHFBHGAGO", Protocol48.outbound("PlayerDataNotify", old.toByteArray()));
        assertEquals(26955, Protocol48.opcode("PlayerDataNotify"));
        assertEquals("local-test", field(message, 5));
        assertEquals(1795019729000L, field(message, 7));
        assertEquals(true, field(message, 8));
        var entry = (Message) ((List<?>) field(message, 2)).get(0);
        assertEquals(1001, field(entry, 1));
        assertEquals(60L, field((Message) field(entry, 2), 2));
    }

    @Test
    void avatarTeamKeepsFull64BitGuidsAndPackedLists() throws Exception {
        long guid = 0x1234567800000001L;
        var old =
                AvatarDataNotify.newBuilder()
                        .setChooseAvatarGuid(guid)
                        .setCurAvatarTeamId(1)
                        .addAvatarList(AvatarInfo.newBuilder().setAvatarId(10000007).setGuid(guid))
                        .putAvatarTeamMap(
                                1,
                                AvatarTeam.newBuilder()
                                        .setTeamName("local team")
                                        .addAvatarGuidList(guid)
                                        .addAvatarGuidList(guid + 1)
                                        .build())
                        .build();
        var message =
                nativeMessage("NJLKJBEGHMF", Protocol48.outbound("AvatarDataNotify", old.toByteArray()));
        assertEquals(5123, Protocol48.opcode("AvatarDataNotify"));
        assertEquals(guid, field(message, 6));
        var entry = (Message) ((List<?>) field(message, 14)).get(0);
        var team = (Message) field(entry, 2);
        assertEquals("local team", field(team, 7));
        assertEquals(List.of(guid, guid + 1), field(team, 13));
        var roundtrip =
                AvatarDataNotify.parseFrom(Protocol48.inbound("AvatarDataNotify", message.toByteArray()));
        assertEquals(old, roundtrip);
    }

    @Test
    void enterSceneCarriesPositionAndSameTokenAsPeer() throws Exception {
        var old =
                PlayerEnterSceneNotify.newBuilder()
                        .setSceneId(3)
                        .setTargetUid(3333)
                        .setType(EnterType.ENTER_TYPE_SELF)
                        .setEnterSceneToken(27255)
                        .addSceneTagIdList(102)
                        .addSceneTagIdList(113)
                        .setPos(Vector.newBuilder().setX(12.5f).setY(210).setZ(-100))
                        .setSceneTransaction("3-3333-12345-1")
                        .build();
        var message =
                nativeMessage(
                        "FMPEKNIDLOP", Protocol48.outbound("PlayerEnterSceneNotify", old.toByteArray()));
        assertEquals(4684, Protocol48.opcode("PlayerEnterSceneNotify"));
        assertEquals(3, field(message, 4));
        assertEquals(27255, field(message, 11));
        assertEquals(List.of(102, 113), field(message, 6));
        assertEquals(12.5f, field((Message) field(message, 15), 1));
        assertEquals("3-3333-12345-1", field(message, 1859));
    }

    @Test
    void enterInfoSeparatesAvatarAndWeaponEntities() throws Exception {
        long guid = 0x1234567800000001L;
        var old =
                PlayerEnterSceneInfoNotify.newBuilder()
                        .setCurAvatarEntityId(0x01000003)
                        .setEnterSceneToken(12345)
                        .addAvatarEnterInfo(
                                AvatarEnterSceneInfo.newBuilder()
                                        .setAvatarGuid(guid)
                                        .setAvatarEntityId(0x01000003)
                                        .setWeaponGuid(guid + 1)
                                        .setWeaponEntityId(0x06000004))
                        .build();
        var message =
                nativeMessage(
                        "ADALOEEGIPH", Protocol48.outbound("PlayerEnterSceneInfoNotify", old.toByteArray()));
        assertEquals(0x01000003, field(message, 6));
        var avatar = (Message) ((List<?>) field(message, 2)).get(0);
        assertEquals(0x01000003, field(avatar, 2));
        assertEquals(0x06000004, field(avatar, 8));
        assertEquals(guid, field(avatar, 7));
        assertEquals(guid + 1, field(avatar, 9));
    }

    @Test
    void entityAppearanceTranslatesEnvelopeAndAvatarOneof() throws Exception {
        var entity =
                SceneEntityInfo.newBuilder()
                        .setEntityId(0x01000003)
                        .setAvatar(SceneAvatarInfo.newBuilder().setAvatarId(10000007).setUid(3333))
                        .build();
        var old =
                SceneEntityAppearNotify.newBuilder()
                        .setAppearType(VisionType.VISION_TYPE_BORN)
                        .addEntityList(entity)
                        .build();
        var message =
                nativeMessage(
                        "LHNIPONJCPF", Protocol48.outbound("SceneEntityAppearNotify", old.toByteArray()));
        assertEquals(21014, Protocol48.opcode("SceneEntityAppearNotify"));
        var translated = (Message) ((List<?>) field(message, 8)).get(0);
        assertEquals(0x01000003, field(translated, 2));
        assertEquals(10000007, field((Message) field(translated, 10), 2));
    }

    @Test
    void sceneTeamKeepsAbilityResourceHashesAsFixed32() throws Exception {
        // The reference session's field 2 matches known ability-name hashes;
        // field 3 consistently equals abilityHash("Default"). These are resource
        // identifiers, and losing them leaves the client with an empty ability name.
        int abilityHash = emu.grasscutter.utils.Utils.abilityHash("Avatar_Component_Initializer");
        int overrideHash = emu.grasscutter.utils.Utils.abilityHash("Default");
        var block =
                AbilityControlBlock.newBuilder()
                        .addAbilityEmbryoList(
                                AbilityEmbryo.newBuilder()
                                        .setAbilityId(1)
                                        .setAbilityNameHash(abilityHash)
                                        .setAbilityOverrideNameHash(overrideHash))
                        .addAbilityEmbryoList(
                                AbilityEmbryo.newBuilder()
                                        .setAbilityId(2)
                                        .setAbilityNameHash(0xffffffff)
                                        .setAbilityOverrideNameHash(overrideHash));
        var old =
                SceneTeamUpdateNotify.newBuilder()
                        .addSceneTeamAvatarList(
                                SceneTeamAvatar.newBuilder().setEntityId(0x01000003).setAbilityControlBlock(block))
                        .build();
        var message =
                nativeMessage(
                        "LDJGKFHNINH", Protocol48.outbound("SceneTeamUpdateNotify", old.toByteArray()));
        var avatar = (Message) ((List<?>) field(message, 8)).get(0);
        var abilities = (List<?>) field((Message) field(avatar, 15), 1);
        assertEquals(2, abilities.size());
        assertEquals(abilityHash, field((Message) abilities.get(0), 2));
        assertEquals(overrideHash, field((Message) abilities.get(0), 3));
        assertEquals(0xffffffff, field((Message) abilities.get(1), 2));
        assertEquals(overrideHash, field((Message) abilities.get(1), 3));
        assertEquals(
                old,
                SceneTeamUpdateNotify.parseFrom(
                        Protocol48.inbound("SceneTeamUpdateNotify", message.toByteArray())));
    }

    @ParameterizedTest
    @CsvSource({
        "EnterSceneReadyRsp,FCHJHAHKMAM,3286,3,15",
        "SceneInitFinishRsp,NMFNJAELMMO,4049,10,11",
        "EnterSceneDoneRsp,MPJLAPPMPHG,8002,11,10",
        "PostEnterSceneRsp,EKIFBAAKOLG,2596,2,10"
    })
    void repliesUseNativeIdsAndTokens(String name, String raw, int id, int oldTag, int newTag)
            throws Exception {
        var message = nativeMessage(raw, Protocol48.outbound(name, token(oldTag, 27255)));
        assertEquals(id, Protocol48.opcode(name));
        assertEquals(27255, field(message, newTag));
    }

    @Test
    void sceneStagesRejectWrongTokensAndRememberDuplicates() throws Exception {
        var flow = new SceneHandshake48();
        assertNull(flow.stage(2166, token(11, 99), 12345));
        assertNull(flow.stage(3164, token(13, 12345), 12345));
        var ready = flow.stage(2166, token(11, 12345), 12345);
        assertEquals(SceneHandshake48.Stage.READY, ready);
        assertNull(flow.stage(22854, token(8, 12345), 12345));
        flow.complete(ready);
        assertEquals(ready, flow.stage(2166, token(11, 12345), 12345));
        var init = flow.stage(22854, token(8, 12345), 12345);
        assertEquals(SceneHandshake48.Stage.INIT, init);
        flow.complete(init);
        assertEquals(SceneHandshake48.Stage.DONE, flow.stage(3164, token(13, 12345), 12345));
        assertEquals(SceneHandshake48.Stage.READY, flow.stage(2166, token(11, 54321), 54321));
    }

    @Test
    void heartbeatUsesNativeClientTimeAndReplyIdWithoutMutatingSharedPacket() throws Exception {
        var ping = PingReq.parseFrom(Protocol48.inbound("PingReq", token(8, 1795019729)));
        assertEquals(1795019729, ping.getClientTime());
        var original = new PacketPingRsp(37, ping.getClientTime());
        byte[] originalData = original.getData().clone();
        var packet = Protocol48.outbound(original);
        assertNotSame(original, packet);
        assertArrayEquals(originalData, original.getData());
        assertEquals(26637, packet.getOpcode());
        var message = nativeMessage("GPPFDGBGHJI", packet.getData());
        assertEquals(1795019729, field(message, 7));
    }

    @Test
    void unsupportedPacketsCannotReuseAnOldOpcode() throws Exception {
        assertNull(Protocol48.outbound(new BasePacket(1)));
        assertEquals(0, Protocol48.opcode("UnresolvedMessage"));
    }

    @Test
    void worldPropertiesAndHostPeerUseNativeLayouts() throws Exception {
        var old =
                emu.grasscutter.net.proto.WorldDataNotifyOuterClass.WorldDataNotify.newBuilder()
                        .putWorldPropMap(1, PropValue.newBuilder().setType(1).setIval(8).setVal(8).build())
                        .build();
        var world =
                nativeMessage("IPMEAEOMINN", Protocol48.outbound("WorldDataNotify", old.toByteArray()));
        var entry = (Message) ((List<?>) field(world, 4)).get(0);
        assertEquals(8L, field((Message) field(entry, 2), 2));
        var hostOld =
                emu.grasscutter.net.proto.HostPlayerNotifyOuterClass.HostPlayerNotify.newBuilder()
                        .setHostUid(3333)
                        .setHostPeerId(1)
                        .build();
        var host =
                nativeMessage(
                        "DMAEDIGHNNJ", Protocol48.outbound("HostPlayerNotify", hostOld.toByteArray()));
        assertEquals(3333, field(host, 2));
        assertEquals(1, field(host, 7));
    }

    @Test
    void missingSceneBlockCanBeQueriedWithoutCrashingEveryTick() {
        // Load configuration directly before ScriptLoader accesses Configuration;
        // entering its static initializer first causes a circular language lookup.
        assertNotNull(emu.grasscutter.Grasscutter.getConfig());
        var block = new emu.grasscutter.scripts.data.SceneBlock();
        block.id = Integer.MAX_VALUE;
        assertSame(block, block.load(Integer.MAX_VALUE, new javax.script.SimpleBindings()));
        assertTrue(block.groups.isEmpty());
        assertTrue(
                emu.grasscutter.scripts.SceneIndexManager.queryNeighbors(
                                block.sceneGroupIndex, new double[] {0, 0, 0}, 100)
                        .isEmpty());
        assertSame(block, block.load(Integer.MAX_VALUE, new javax.script.SimpleBindings()));
    }
}
