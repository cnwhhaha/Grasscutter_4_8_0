package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.MainQuestData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.game.quest.GameMainQuest;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.InvestigationOuterClass.Investigation;
import emu.grasscutter.net.proto.InvestigationTargetOuterClass.InvestigationTarget;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketPlayerInvestigationAllInfoNotify;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Native 4.8 chapter/target data, using real handbook resource tables and real rank updates. */
class InvestigationProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Map<Integer, Integer> RANKS = Map.ofEntries(
            Map.entry(10001, 1), Map.entry(10002, 8), Map.entry(10003, 10),
            Map.entry(10004, 15), Map.entry(10005, 20), Map.entry(10006, 30),
            Map.entry(10007, 35), Map.entry(10008, 40), Map.entry(10009, 45),
            Map.entry(30001, 16), Map.entry(30002, 25), Map.entry(30003, 30), Map.entry(30004, 35));
    private static final Descriptors.FileDescriptor NATIVE;
    private static Map<Integer, InvestigationData> oldChapters;
    private static Map<Integer, InvestigationTargetData> oldTargets;
    static {
        try (var input = InvestigationProtocolTest.class.getResourceAsStream("/protocol48/investigation-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }
    public static class TestPlayer extends Player {
        final List<BasePacket> packets = new ArrayList<>();
        GameSession testSession;
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public GameSession getSession() { return testSession; }
        @Override public void save() { fail("A handbook unlock must never write the live player database"); }
    }
    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }
    @BeforeAll static void loadResources() throws Exception {
        oldChapters = new HashMap<>(GameData.getInvestigationDataMap());
        oldTargets = new HashMap<>(GameData.getInvestigationTargetDataMap());
        GameData.getInvestigationDataMap().clear(); GameData.getInvestigationTargetDataMap().clear();
        for (var row : rows("InvestigationConfigData")) {
            var chapter = JSON.fromJson(row, InvestigationData.class);
            GameData.getInvestigationDataMap().put(chapter.getId(), chapter);
        }
        for (var row : rows("InvestigationTargetConfigData")) {
            var target = JSON.fromJson(row, InvestigationTargetData.class);
            GameData.getInvestigationTargetDataMap().put(target.getId(), target);
        }
    }
    private static JsonArray rows(String name) throws Exception {
        return JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput", name + ".json"))).getAsJsonArray();
    }
    @AfterAll static void restoreResources() {
        GameData.getInvestigationDataMap().clear(); GameData.getInvestigationDataMap().putAll(oldChapters);
        GameData.getInvestigationTargetDataMap().clear(); GameData.getInvestigationTargetDataMap().putAll(oldTargets);
    }
    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }
    private static int state(Message message, int tag) { return ((Descriptors.EnumValueDescriptor) field(message, tag)).getNumber(); }
    private static Message snapshot(TestPlayer player) throws Exception {
        var wire = Protocol48.outbound(new PacketPlayerInvestigationAllInfoNotify(player));
        assertNotNull(wire); assertEquals(6081, wire.getOpcode());
        var parsed = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("LKKICIOHDLB"), wire.getData());
        assertTrue(parsed.getUnknownFields().asMap().isEmpty()); return parsed;
    }
    private static Set<Integer> chapterIds(Message snapshot) {
        var result = new HashSet<Integer>();
        for (var item : (List<?>) field(snapshot, 14)) result.add((Integer) field((Message) item, 9));
        return result;
    }
    private static TestPlayer player(int rank) {
        var player = new TestPlayer();
        assertTrue(player.setProperty(PlayerProperty.PROP_PLAYER_LEVEL, rank, false)); return player;
    }
    @ParameterizedTest @ValueSource(ints = {1, 7, 8, 9, 10, 14, 15, 16, 19, 20, 24, 25, 29, 30, 34, 35, 39, 40, 44, 45, 60})
    void chapterPresenceMatchesEveryRealRankThreshold(int rank) throws Exception {
        var expected = new HashSet<Integer>();
        RANKS.forEach((id, required) -> { if (rank >= required) expected.add(id); });
        assertEquals(expected, chapterIds(snapshot(player(rank))));
    }
    @Test void ar60ReceivesAllExperienceAndPreparationTargetsInNativeLayout() throws Exception {
        var player = player(60); var snapshot = snapshot(player);
        assertEquals(RANKS.keySet(), chapterIds(snapshot));
        var ids = new HashSet<Integer>();
        for (var item : (List<?>) field(snapshot, 6)) {
            var target = (Message) item; assertTrue(target.getUnknownFields().asMap().isEmpty());
            int id = (Integer) field(target, 14); assertTrue(ids.add(id));
            var config = GameData.getInvestigationTargetDataMap().get(id); assertNotNull(config);
            assertEquals(config.getInvestigationId(), field(target, 13));
            assertEquals(config.getProgress(), field(target, 10));
            assertEquals(1, state(target, 3)); assertEquals(0, field(target, 5));
        }
        assertEquals(132, ids.size());
        assertTrue(ids.contains(60001)); assertTrue(ids.contains(62000));
        for (var item : (List<?>) field(snapshot, 14)) {
            var chapter = (Message) item; assertTrue(chapter.getUnknownFields().asMap().isEmpty());
            int id = (Integer) field(chapter, 9);
            long count = GameData.getInvestigationTargetDataMap().values().stream()
                    .filter(target -> target.getInvestigationId() == id).count();
            assertEquals((int) count, field(chapter, 8));
            assertEquals(1, state(chapter, 2)); assertEquals(0, field(chapter, 12));
        }
        assertEquals(0, player.getPrimogems()); assertEquals(0, player.getMora());
        assertTrue(player.packets.isEmpty());
    }
    @Test void aRankChangeImmediatelyRefreshesHandbookEligibility() throws Exception {
        var player = player(15);
        assertFalse(chapterIds(snapshot(player)).contains(30001));
        assertTrue(player.setProperty(PlayerProperty.PROP_PLAYER_LEVEL, 16));
        var packet = player.packets.stream().filter(PacketPlayerInvestigationAllInfoNotify.class::isInstance).findFirst().orElseThrow();
        var wire = Protocol48.outbound(packet); assertEquals(6081, wire.getOpcode());
        var parsed = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("LKKICIOHDLB"), wire.getData());
        assertTrue(chapterIds(parsed).contains(30001));
        assertFalse(chapterIds(parsed).contains(30002));
        player.packets.clear(); player.setProperty(PlayerProperty.PROP_PLAYER_HCOIN, 10);
        assertTrue(player.packets.stream().noneMatch(PacketPlayerInvestigationAllInfoNotify.class::isInstance));
    }
    @Test void loginSendsExistingAr60EligibilityWithoutModifyingPlayerProgress() throws Exception {
        var player = player(60);
        var original = GameData.getMainQuestDataMap().get(303);
        var originalStates = new ArrayList<>(GameData.getOpenStateList());
        boolean questing = GAME_OPTIONS.questing.enabled;
        try {
            GAME_OPTIONS.questing.enabled = true; GameData.getOpenStateList().clear();
            var main = new MainQuestData(); main.onLoad(); GameData.getMainQuestDataMap().put(303, main);
            player.getQuestManager().getMainQuests().put(303, new GameMainQuest(player, 303));
            var f = Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
            var session = (TestSession) ((Unsafe) f.get(null)).allocateInstance(TestSession.class);
            session.player = player; player.testSession = session;
            player.getProgressManager().onPlayerLogin();
            var packet = player.packets.stream().filter(PacketPlayerInvestigationAllInfoNotify.class::isInstance).findFirst().orElseThrow();
            var wire = Protocol48.outbound(packet); assertEquals(6081, wire.getOpcode());
            var parsed = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("LKKICIOHDLB"), wire.getData());
            assertEquals(RANKS.keySet(), chapterIds(parsed)); assertEquals(60, player.getLevel());
        } finally {
            GAME_OPTIONS.questing.enabled = questing; GameData.getOpenStateList().clear(); GameData.getOpenStateList().addAll(originalStates);
            if (original == null) GameData.getMainQuestDataMap().remove(303); else GameData.getMainQuestDataMap().put(303, original);
        }
    }
    @Test void stateEnumsRetainAllFourNativeValues() throws Exception {
        for (int value = 0; value <= 3; value++) {
            var chapter = Investigation.newBuilder().setId(10001).setStateValue(value).setProgress(2).setTotalProgress(4).build();
            var chapterWire = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("DLEEILLODKA"),
                    Protocol48.outbound("Investigation", chapter.toByteArray()));
            assertEquals(value, state(chapterWire, 2)); assertEquals(2, field(chapterWire, 12)); assertEquals(4, field(chapterWire, 8));
            var target = InvestigationTarget.newBuilder().setQuestId(60001).setInvestigationId(10001)
                    .setStateValue(value).setProgress(2).setTotalProgress(3).build();
            var targetWire = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("NDPFPNFHEHO"),
                    Protocol48.outbound("InvestigationTarget", target.toByteArray()));
            assertEquals(value, state(targetWire, 3)); assertEquals(10001, field(targetWire, 13));
            assertEquals(2, field(targetWire, 5)); assertEquals(3, field(targetWire, 10)); assertEquals(60001, field(targetWire, 14));
        }
        assertSame(GameData.getInvestigationDataMap(), GameData.getMapByResourceDef(InvestigationData.class));
        assertSame(GameData.getInvestigationTargetDataMap(), GameData.getMapByResourceDef(InvestigationTargetData.class));
    }
}
