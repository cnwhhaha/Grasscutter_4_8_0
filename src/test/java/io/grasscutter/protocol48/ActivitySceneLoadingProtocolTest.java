package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo;
import emu.grasscutter.net.proto.GetActivityInfoRspOuterClass.GetActivityInfoRsp;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketActivityInfoNotify;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Reproduce the client UI's required Fairy Tales oneof at scene initialization. */
class ActivitySceneLoadingProtocolTest {
    private boolean questing;

    @BeforeEach void rememberQuesting() {
        assertNotNull(Grasscutter.getConfig());
        questing = GAME_OPTIONS.questing.enabled;
    }
    @AfterEach void restoreQuesting() { GAME_OPTIONS.questing.enabled = questing; }
    private static final Descriptors.FileDescriptor NATIVE;
    static {
        try (var input = ActivitySceneLoadingProtocolTest.class.getResourceAsStream(
                "/protocol48/activity-scene-loading-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }

    private static Message parse(String type, byte[] data) throws Exception {
        var result = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(type), data);
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    private static ActivityInfo info() {
        // Match the server's default handler used by the newly configured event.
        var config = new ActivityConfigItem();
        config.setActivityId(2032);
        config.setActivityType(4802);
        config.setScheduleId(2032001);
        config.setBeginTime(new Date(1546272000L * 1000));
        config.setEndTime(new Date(4132483199L * 1000));
        config.setMeetCondList(List.of(2032001));
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(config);
        return handler.toProto(null, new ActivityConditionExecutor() {
            @Override public List<Integer> getMeetActivitiesConditions(List<Integer> ids) { return List.of(); }
            @Override public boolean meetsCondition(int id) { return false; }
        });
    }

    private static void assertClientCanReadTheDetail(Message info) {
        var detailField = info.getDescriptorForType().findFieldByNumber(1128);
        assertTrue(info.hasField(detailField),
                "CJPHKGDGAAK.GCGGOHPAJPM requires the Fairy Tales detail during UIInit 0.94");
        assertEquals(detailField, info.getOneofFieldDescriptor(detailField.getContainingOneof()));
        var detail = (Message) info.getField(detailField);
        assertNotNull(detail);
        assertEquals(false, field(detail, 15), "Do not invent unlocked or completed activity progress");
        assertTrue(detail.hasField(detail.getDescriptorForType().findFieldByNumber(9)));
        assertTrue(((List<?>) field(detail, 12)).isEmpty());
        for (int tag : new int[]{1, 10, 13}) {
            assertEquals(GAME_OPTIONS.questing.enabled ? 0 : tag == 10 ? 4 : 3,
                    ((List<?>) field(detail, tag)).size());
        }
    }

    @Test void activityQueryContainsTheRequiredFairyTalesDetail() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        var reply = GetActivityInfoRsp.newBuilder().addActivityInfoList(info()).build();
        var raw = parse("PDNIDNPLGAO", Protocol48.outbound("GetActivityInfoRsp", reply.toByteArray()));
        var entry = (Message) ((List<?>) field(raw, 1)).get(0);
        assertClientCanReadTheDetail(entry);
        assertEquals(4802, field(entry, 1));
        assertEquals(2032, field(entry, 10));
        assertEquals(2032001, field(entry, 8));
        assertEquals(List.of(2032001), field(entry, 14));
    }

    @Test void activityNotificationAlsoContainsTheRequiredFairyTalesDetail() throws Exception {
        var packet = Protocol48.outbound(new PacketActivityInfoNotify(info()));
        assertNotNull(packet);
        assertEquals(29870, packet.getOpcode());
        var raw = parse("LDJDKKKOOAB", packet.getData());
        assertClientCanReadTheDetail((Message) field(raw, 11));
    }

    @Test void repeatedQueriesPreserveTheActivityHeaderAndStableProgress() throws Exception {
        byte[] original = info().toByteArray();
        var first = Protocol48.outbound("ActivityInfo", original);
        var second = Protocol48.outbound("ActivityInfo", original);
        assertArrayEquals(first, second);
        var parsed = parse("PPEILGPDKBG", first);
        assertClientCanReadTheDetail(parsed);
        assertEquals((int) 4132483199L, field(parsed, 3));
        assertEquals(1546272000, field(parsed, 15));
    }

    @ParameterizedTest @ValueSource(ints = {0, 8, 2202, 2603, 4801, 4803, 4804})
    void otherActivityTypesDoNotGainFairyTalesData(int type) throws Exception {
        var original = info().toBuilder().setActivityType(type).build();
        var raw = parse("PPEILGPDKBG", Protocol48.outbound("ActivityInfo", original.toByteArray()));
        assertFalse(raw.hasField(raw.getDescriptorForType().findFieldByNumber(1128)));
        assertEquals(type, field(raw, 1));
    }

    @Test void aMixedQueryRetainsEveryConfiguredActivity() throws Exception {
        var reply = GetActivityInfoRsp.newBuilder();
        for (int type : new int[]{4801, 2603, 4803, 4804, 8, 4802}) {
            reply.addActivityInfoList(info().toBuilder().setActivityType(type));
        }
        var raw = parse("PDNIDNPLGAO", Protocol48.outbound("GetActivityInfoRsp", reply.build().toByteArray()));
        var entries = (List<?>) field(raw, 1);
        assertEquals(6, entries.size());
        assertClientCanReadTheDetail((Message) entries.get(5));
    }

    private static Message detail(ActivityInfo info) throws Exception {
        return (Message) field(parse("PPEILGPDKBG", Protocol48.outbound("ActivityInfo", info.toByteArray())), 1128);
    }

    @Test void sandboxActivityContainsEveryLevelWithoutAwardingProgress() throws Exception {
        GAME_OPTIONS.questing.enabled = false;
        var detail = detail(info());
        for (int listTag : new int[]{1, 10, 13}) {
            var entries = (List<?>) field(detail, listTag);
            assertEquals(listTag == 10 ? 4 : 3, entries.size());
            for (int i = 0; i < entries.size(); i++) {
                var level = (Message) entries.get(i);
                assertEquals(i + 1, field(level, listTag == 1 ? 6 : listTag == 10 ? 13 : 15));
                assertEquals(true, field(level, listTag == 10 ? 6 : 5));
                assertEquals(false, field(level, listTag == 1 ? 2 : listTag == 10 ? 4 : 13));
                assertEquals(0, field(level, listTag == 10 ? 1 : 7));
            }
        }
    }

    @Test void dayOneOpensOnlyTheFirstCurrentLevel() throws Exception {
        GAME_OPTIONS.questing.enabled = false;
        int now = (int) (System.currentTimeMillis() / 1000);
        var detail = detail(info().toBuilder().setBeginTime(now - 30)
                .setFirstDayStartTime(now - 30).build());
        for (int listTag : new int[]{1, 10, 13}) {
            var entries = (List<?>) field(detail, listTag);
            for (int i = 0; i < entries.size(); i++) {
                assertEquals(listTag == 1 && i == 0, field((Message) entries.get(i), listTag == 10 ? 6 : 5));
            }
        }
    }

    @Test void closedAndFutureSchedulesKeepLevelsLocked() throws Exception {
        GAME_OPTIONS.questing.enabled = false;
        int now = (int) (System.currentTimeMillis() / 1000);
        for (var info : List.of(info().toBuilder().setEndTime(now - 1).build(),
                info().toBuilder().setBeginTime(now + 3600).setFirstDayStartTime(now + 3600).build(),
                info().toBuilder().setIsFinished(true).build())) {
            var detail = detail(info);
            for (int listTag : new int[]{1, 10, 13}) {
                for (Object entry : (List<?>) field(detail, listTag)) {
                    assertEquals(false, field((Message) entry, listTag == 10 ? 6 : 5));
                }
            }
        }
    }

    @Test void questEnabledServersDoNotBypassStoryOrPreviousLevelPrerequisites() throws Exception {
        GAME_OPTIONS.questing.enabled = true;
        assertClientCanReadTheDetail(parse("PPEILGPDKBG", Protocol48.outbound("ActivityInfo", info().toByteArray())));
    }

    @Test void unknownActivityWithTheSameTypeDoesNotGainTheseLevels() throws Exception {
        GAME_OPTIONS.questing.enabled = false;
        var detail = detail(info().toBuilder().setActivityId(9999).build());
        for (int tag : new int[]{1, 10, 13}) assertTrue(((List<?>) field(detail, tag)).isEmpty());
    }
}
