package io.grasscutter.protocol48;

import com.google.protobuf.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.proto48.SceneHandshake48;
import emu.grasscutter.net.proto.GetScenePointReqOuterClass.GetScenePointReq;
import emu.grasscutter.net.proto.GetScenePointRspOuterClass.GetScenePointRsp;
import emu.grasscutter.net.proto.ScenePointUnlockNotifyOuterClass.ScenePointUnlockNotify;
import emu.grasscutter.net.proto.SceneTransToPointReqOuterClass.SceneTransToPointReq;
import emu.grasscutter.net.proto.SceneTransToPointRspOuterClass.SceneTransToPointRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.PacketSceneTransToPointRsp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.io.ByteArrayOutputStream;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class WaypointProtocolTest {
    private static final Descriptors.FileDescriptor NATIVE;
    static {
        try (var input = WaypointProtocolTest.class.getResourceAsStream("/protocol48/waypoint-4.8.pb")) {
            // Extracted from the client's original descriptor, independently of runtime overrides.
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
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

    @Test void capturedBeachClickReachesTheExistingWaypointRequest() throws Exception {
        // Local client click: cmd 26871, scene 3, point 6 (Starfell Valley beach).
        byte[] click = {0x38, 0x03, 0x78, 0x06};
        var nativeRequest = nativeMessage("NOFGEMKOEAL", click);
        assertEquals(3, field(nativeRequest, 7));
        assertEquals(6, field(nativeRequest, 15));
        assertEquals(26871, Protocol48.opcode("SceneTransToPointReq"));
        var request = SceneTransToPointReq.parseFrom(Protocol48.inbound("SceneTransToPointReq", click));
        assertEquals(3, request.getSceneId());
        assertEquals(6, request.getPointId());
    }

    @ParameterizedTest
    @CsvSource({"3,8", "3,1199", "100,17"})
    void sceneAndPointStayDistinctForOtherWaypoints(int scene, int point) throws Exception {
        var descriptor = NATIVE.findMessageTypeByName("NOFGEMKOEAL");
        var nativeRequest = DynamicMessage.newBuilder(descriptor)
                .setField(descriptor.findFieldByNumber(7), scene)
                .setField(descriptor.findFieldByNumber(15), point).build();
        var request = SceneTransToPointReq.parseFrom(
                Protocol48.inbound("SceneTransToPointReq", nativeRequest.toByteArray()));
        assertEquals(scene, request.getSceneId());
        assertEquals(point, request.getPointId());
    }

    @Test void successAndFailureRepliesUseTheClientOpcodeAndErrorField() throws Exception {
        var success = Protocol48.outbound(new PacketSceneTransToPointRsp(null, 6, 3));
        assertNotNull(success);
        assertEquals(27181, success.getOpcode());
        var message = nativeMessage("GFLGFGNNFKI", success.getData());
        assertEquals(3, field(message, 12));
        assertEquals(6, field(message, 14));
        assertEquals(0, field(message, 13));

        var failure = Protocol48.outbound(new PacketSceneTransToPointRsp());
        assertNotNull(failure);
        assertEquals(27181, failure.getOpcode());
        var error = nativeMessage("GFLGFGNNFKI", failure.getData());
        assertEquals(Retcode.RET_ENTER_SCENE_FAIL_VALUE, field(error, 13));
        assertEquals(Retcode.RET_ENTER_SCENE_FAIL_VALUE, SceneTransToPointRsp.parseFrom(
                Protocol48.inbound("SceneTransToPointRsp", failure.getData())).getRetcode());
    }

    @Test void mapReplyKeepsUnlockedVisibleAndAreaLists() throws Exception {
        var old = GetScenePointRsp.newBuilder().setSceneId(3).setBelongUid(12345)
                .addAllUnlockedPointList(List.of(6, 8, 1199))
                .addAllUnhidePointList(List.of(6, 8))
                .addAllUnlockAreaList(List.of(1, 2, 8)).build();
        var message = nativeMessage("OBCEMDEACJO", Protocol48.outbound("GetScenePointRsp", old.toByteArray()));
        assertEquals(8529, Protocol48.opcode("GetScenePointRsp"));
        assertEquals(3, field(message, 12));
        assertEquals(12345, field(message, 7));
        assertEquals(List.of(6, 8, 1199), field(message, 4));
        assertEquals(List.of(6, 8), field(message, 1));
        assertEquals(List.of(1, 2, 8), field(message, 9));
        assertEquals(old, GetScenePointRsp.parseFrom(Protocol48.inbound("GetScenePointRsp", message.toByteArray())));
    }

    @Test void mapReplyAlsoAcceptsUnpackedNativePointLists() throws Exception {
        var bytes = new ByteArrayOutputStream();
        var output = CodedOutputStream.newInstance(bytes);
        output.writeUInt32(12, 3);
        output.writeUInt32(4, 6);
        output.writeUInt32(4, 1199);
        output.writeUInt32(1, 6);
        output.writeUInt32(9, 1);
        output.flush();
        var old = GetScenePointRsp.parseFrom(Protocol48.inbound("GetScenePointRsp", bytes.toByteArray()));
        assertEquals(List.of(6, 1199), old.getUnlockedPointListList());
        assertEquals(List.of(6), old.getUnhidePointListList());
        assertEquals(List.of(1), old.getUnlockAreaListList());
    }

    @Test void mapQueryPreservesTheWorldOwner() throws Exception {
        var descriptor = NATIVE.findMessageTypeByName("CBBBBAHFDBE");
        var message = DynamicMessage.newBuilder(descriptor)
                .setField(descriptor.findFieldByNumber(12), 3)
                .setField(descriptor.findFieldByNumber(10), 12345).build();
        var request = GetScenePointReq.parseFrom(Protocol48.inbound("GetScenePointReq", message.toByteArray()));
        assertEquals(3, request.getSceneId());
        assertEquals(12345, request.getBelongUid());
    }

    @Test void unlockingAWaypointKeepsItsVisibilityNotification() throws Exception {
        var old = ScenePointUnlockNotify.newBuilder().setSceneId(3)
                .addPointList(6).addUnhidePointList(6).build();
        var message = nativeMessage("BMKBJCPMPCF", Protocol48.outbound("ScenePointUnlockNotify", old.toByteArray()));
        assertEquals(3, field(message, 9));
        assertEquals(List.of(6), field(message, 15));
        assertEquals(List.of(6), field(message, 11));
    }

    @Test void consecutiveWaypointsCompleteSeparateSceneHandshakes() throws Exception {
        var flow = new SceneHandshake48();
        int[] commands = {2166, 22854, 3164};
        int[] tags = {11, 8, 13};
        for (int token : new int[]{12345, 54321}) {
            assertNull(flow.stage(22854, token(tags[1], token), token));
            for (int i = 0; i < commands.length; i++) {
                assertNull(flow.stage(commands[i], token(tags[i], token - 1), token));
                var stage = flow.stage(commands[i], token(tags[i], token), token);
                assertEquals(SceneHandshake48.Stage.values()[i], stage);
                flow.complete(stage);
            }
        }
    }

    private static byte[] token(int tag, int value) {
        return UnknownFieldSet.newBuilder().addField(tag,
                UnknownFieldSet.Field.newBuilder().addVarint(value).build()).build().toByteArray();
    }
}
