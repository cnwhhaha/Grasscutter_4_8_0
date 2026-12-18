package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import emu.grasscutter.command.commands.UnlockAllCommand;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.data.common.PointData;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.proto.GetScenePointRspOuterClass.GetScenePointRsp;
import emu.grasscutter.net.proto.ScenePointUnlockNotifyOuterClass.ScenePointUnlockNotify;
import emu.grasscutter.net.proto.UnfreezeGroupLimitNotifyOuterClass.UnfreezeGroupLimitNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.util.*;
import org.junit.jupiter.api.*;

class UnlockAllMapV67Test {
    private final Gson json = new Gson();
    private Map<Integer, ScenePointEntry> oldEntries;
    private Map<Integer, List<Integer>> oldPoints;
    private List<Integer> oldIds;
    private OpenStateProtocolTest.TestPlayer player;

    private void point(int scene, int id, String type, boolean special) {
        var data =
                json.fromJson(
                        "{\"$type\":\""
                                + type
                                + "\",\"areaId\":"
                                + (scene == 100 ? 700 : 7)
                                + ",\"forbidSimpleUnlock\":"
                                + special
                                + ",\"groupLimit\":"
                                + special
                                + ",\"unlocked\":false}",
                        PointData.class);
        data.setId(id);
        GameData.getScenePointEntryMap().put((scene << 16) + id, new ScenePointEntry(scene, data));
        GameData.getScenePointsPerScene().computeIfAbsent(scene, ignored -> new ArrayList<>()).add(id);
        GameData.getScenePointIdList().add(id);
    }

    private OpenStateProtocolTest.TestPlayer player() throws Exception {
        var result = allocate(OpenStateProtocolTest.TestPlayer.class);
        result.states = new HashMap<>();
        result.packets = new ArrayList<>();
        result.progressData = new PlayerProgress();
        result.progress = new PlayerProgressManager(result);
        result.setUnlockedScenePoints(new HashMap<>());
        result.setUnlockedSceneAreas(new HashMap<>());
        return result;
    }

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(emu.grasscutter.Grasscutter.getConfig());
        oldEntries = new HashMap<>(GameData.getScenePointEntryMap());
        oldPoints = new HashMap<>(GameData.getScenePointsPerScene());
        oldIds = new ArrayList<>(GameData.getScenePointIdList());
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointsPerScene().clear();
        GameData.getScenePointIdList().clear();
        point(3, 6, "SceneTransPoint", false);
        point(3, 500, "DungeonEntry", true);
        point(3, 501, "OBFUSCATED_DUNGEON", true);
        point(100, 88, "ActivityPoint", true);
        point(48000, 2, "SceneBuildingPoint", true);
        // A point whose per-scene index is missing must still be included.
        point(11, 70, "SceneTransPoint", true);
        GameData.getScenePointsPerScene().remove(11);
        player = player();
    }

    @AfterEach
    void restore() {
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointEntryMap().putAll(oldEntries);
        GameData.getScenePointsPerScene().clear();
        GameData.getScenePointsPerScene().putAll(oldPoints);
        GameData.getScenePointIdList().clear();
        GameData.getScenePointIdList().addAll(oldIds);
    }

    private GetScenePointRsp map(Player target, int scene) throws Exception {
        return GetScenePointRsp.parseFrom(new PacketGetScenePointRsp(target, scene).getData());
    }

    @Test
    void commandUnlocksHiddenDomainsActivitiesAndBuildingsAcrossScenes() throws Exception {
        new UnlockAllCommand().execute(null, player, List.of());
        assertTrue(player.progressData.isAllScenePointsUnlocked());
        assertEquals(1, player.saves);
        for (var entry : ScenePointUnlocks.knownPoints().entrySet()) {
            assertTrue(player.getUnlockedScenePoints(entry.getKey()).containsAll(entry.getValue()));
            var snapshot = map(player, entry.getKey());
            assertTrue(snapshot.getUnlockedPointListList().containsAll(entry.getValue()));
            assertTrue(snapshot.getUnhidePointListList().containsAll(entry.getValue()));
        }
        assertTrue(player.getUnlockedScenePoints(100).containsAll(Set.of(25, 27, 88)));
        assertTrue(player.getUnlockedScenePoints(11).contains(70));
        assertFalse(player.getUnlockedScenePoints(100).contains(4801));
        assertFalse(player.getUnlockedScenePoints(100).contains(4802));
    }

    @Test
    void commandSendsImmediateUnlockAndUnhideInNativeProtocol() throws Exception {
        new UnlockAllCommand().execute(null, player, List.of());
        var packet =
                player.packets.stream()
                        .filter(PacketScenePointUnlockNotify.class::isInstance)
                        .filter(
                                p -> {
                                    try {
                                        return ScenePointUnlockNotify.parseFrom(p.getData()).getSceneId() == 3;
                                    } catch (Exception e) {
                                        throw new RuntimeException(e);
                                    }
                                })
                        .findFirst()
                        .orElseThrow();
        var nativePacket = Protocol48.outbound(packet);
        var nativeMessage = parse("waypoint-4.8.pb", "BMKBJCPMPCF", nativePacket.getData());
        assertEquals(3, field(nativeMessage, 9));
        assertTrue(((List<?>) field(nativeMessage, 15)).containsAll(List.of(6, 500, 501, 1344)));
        assertEquals(field(nativeMessage, 15), field(nativeMessage, 11));
    }

    @Test
    void reloginAndNewlyLoadedResourcePointsKeepTheFullUnlock() throws Exception {
        new UnlockAllCommand().execute(null, player, List.of());
        var restored = player();
        try (var client =
                com.mongodb.client.MongoClients.create(
                        "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100")) {
            var mapper = dev.morphia.Morphia.createDatastore(client, "unlockall_codec_test").getMapper();
            mapper.map(PlayerProgress.class);
            restored.progressData =
                    mapper.fromDocument(PlayerProgress.class, mapper.toDocument(player.progressData));
        }
        restored.setUnlockedScenePoints(
                json.fromJson(
                        json.toJson(player.getUnlockedScenePoints()),
                        new com.google.gson.reflect.TypeToken<Map<Integer, Set<Integer>>>() {}.getType()));
        point(100, 99, "ActivityPoint", true);
        assertTrue(map(restored, 100).getUnhidePointListList().containsAll(List.of(25, 27, 88, 99)));
        assertTrue(map(restored, 3).getUnlockedPointListList().contains(500));
    }

    @Test
    void commandIsIdempotentAndResendsVisibility() throws Exception {
        var command = new UnlockAllCommand();
        command.execute(null, player, List.of());
        var expected = new HashSet<>(player.getUnlockedScenePoints(3));
        player.packets.clear();
        command.execute(null, player, List.of());
        assertEquals(expected, player.getUnlockedScenePoints(3));
        assertEquals(2, player.saves);
        assertTrue(player.packets.stream().anyMatch(PacketGetScenePointRsp.class::isInstance));
    }

    @Test
    void unfreezeUsesCorrectSceneEvenForObfuscatedPointTypes() throws Exception {
        player.saved = new HashMap<>(player.states);
        player.getUnlockedScenePoints(3).addAll(Set.of(500, 501));
        player.getUnlockedScenePoints(100).add(88);
        player.unfreezeUnlockedScenePoints(3);
        var ids = new HashSet<Integer>();
        for (var packet : player.packets) {
            var data = UnfreezeGroupLimitNotify.parseFrom(packet.getData());
            assertEquals(3, data.getSceneId());
            ids.add(data.getPointId());
        }
        assertEquals(Set.of(500, 501), ids);
    }

    @Test
    void normalAccountDoesNotReceiveFullUnlockWithoutTheCommand() throws Exception {
        player.getUnlockedScenePoints(3).add(6);
        var snapshot = map(player, 3);
        assertEquals(List.of(6), snapshot.getUnlockedPointListList());
        assertFalse(snapshot.getUnhidePointListList().contains(500));
        assertFalse(map(player, 100).getUnhidePointListList().contains(25));
    }
}
