package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.commands.SetPropCommand;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.ScenePointEntry;
import emu.grasscutter.data.common.PointData;
import emu.grasscutter.data.excels.CityData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.TeyvatMapRegions;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.PlayerWorldSceneInfoListNotifyOuterClass.PlayerWorldSceneInfoListNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class MapCountryProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Descriptors.FileDescriptor NATIVE;
    private static final JsonObject RESOURCES;
    private static final Unsafe MEMORY;
    private static final List<Integer> ALL_COUNTRIES = List.of(4, 5, 6, 11, 14);
    private final Map<Integer, CityData> cities = new HashMap<>();
    private final Map<Integer, ScenePointEntry> points = new HashMap<>();
    private final Map<Integer, List<Integer>> scenePoints = new HashMap<>();
    private final Map<Integer, SceneData> scenes = new HashMap<>();

    static {
        try (var descriptor = MapCountryProtocolTest.class.getResourceAsStream("/protocol48/map-country-4.8.pb");
                var resources = MapCountryProtocolTest.class.getResourceAsStream("/protocol48/map-country-resources.json")) {
            // Original raw client descriptors, independent of the server's runtime rules.
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(descriptor), new Descriptors.FileDescriptor[0]);
            RESOURCES = JsonParser.parseString(new String(resources.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    @BeforeAll static void initializeApplication() { assertNotNull(Grasscutter.getConfig()); }

    @BeforeEach void loadResources() {
        cities.putAll(GameData.getCityDataMap());
        points.putAll(GameData.getScenePointEntryMap());
        scenePoints.putAll(GameData.getScenePointsPerScene());
        scenes.putAll(GameData.getSceneDataMap());
        GameData.getCityDataMap().clear();
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointsPerScene().clear();
        GameData.getSceneDataMap().clear();
        for (var row : RESOURCES.getAsJsonArray("cities")) {
            var city = JSON.fromJson(row, CityData.class);
            GameData.getCityDataMap().put(city.getId(), city);
        }
        for (var row : RESOURCES.getAsJsonArray("points")) {
            var point = JSON.fromJson(row, PointData.class);
            GameData.getScenePointEntryMap().put((3 << 16) + point.getId(), new ScenePointEntry(3, point));
        }
        GameData.getScenePointsPerScene().put(3, List.of(10, 128, 242, 482, 905));
        for (int scene : new int[]{3, 6, 100}) {
            GameData.getSceneDataMap().put(scene, JSON.fromJson("{\"id\":" + scene + "}", SceneData.class));
        }
    }

    @AfterEach void restoreResources() {
        GameData.getCityDataMap().clear();
        GameData.getCityDataMap().putAll(cities);
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointEntryMap().putAll(points);
        GameData.getScenePointsPerScene().clear();
        GameData.getScenePointsPerScene().putAll(scenePoints);
        GameData.getSceneDataMap().clear();
        GameData.getSceneDataMap().putAll(scenes);
    }

    public static class MapPlayer extends Player {
        List<BasePacket> packets;
        Map<Integer, Set<Integer>> tags;
        @Override public Map<Integer, Set<Integer>> getSceneTags() { return tags; }
        @Override public int getSceneId() { return 3; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() { fail("Map synchronization must not write the player database"); }
    }

    private static MapPlayer player() throws Exception {
        var player = (MapPlayer) MEMORY.allocateInstance(MapPlayer.class);
        player.setUnlockedSceneAreas(new HashMap<>());
        player.setUnlockedScenePoints(new HashMap<>());
        player.tags = new HashMap<>();
        player.packets = new ArrayList<>();
        return player;
    }

    private static List<Integer> tags(BasePacket packet) throws Exception {
        var outbound = Protocol48.outbound(packet);
        assertNotNull(outbound);
        assertEquals(3616, outbound.getOpcode());
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("LOLFDMIDOIC"), outbound.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        // This is a top-level MapTag list, separate from per-scene info (tag 14).
        return ((List<?>) message.getField(message.getDescriptorForType().findFieldByNumber(1066)))
                .stream().map(Integer.class::cast).toList();
    }

    private static List<Integer> snapshot(Player player) throws Exception {
        return tags(new PacketPlayerWorldSceneInfoListNotify(player));
    }

    @ParameterizedTest
    @CsvSource({"1,1,4", "2,7,5", "3,11,6", "4,24,11", "5,35,14"})
    void anUnlockedStatueAreaOpensItsCountryEntry(int cityId, int area, int tag) throws Exception {
        assertTrue(GameData.getCityDataMap().get(cityId).getAreaIdVec().contains(area));
        var player = player();
        player.getUnlockedSceneAreas(3).add(area);
        assertEquals(new TreeSet<>(Arrays.asList(4, tag)), new TreeSet<>(snapshot(player)));
    }

    @ParameterizedTest
    @CsvSource({"10,4", "128,5", "242,6", "482,11", "905,14"})
    void anExistingWaypointUnlockAlsoOpensItsCountryEntry(int point, int tag) throws Exception {
        var player = player();
        player.getUnlockedScenePoints(3).add(point);
        assertEquals(new TreeSet<>(Arrays.asList(4, tag)), new TreeSet<>(snapshot(player)));
        assertTrue(player.getUnlockedSceneAreas().isEmpty(), "Do not invent statue unlocks from a waypoint");
    }

    @Test void aNewAccountKeepsTheDefaultCountryWithoutOpeningTheOtherFour() throws Exception {
        var player = player();
        assertEquals(List.of(4), snapshot(player));
        assertTrue(player.getUnlockedSceneAreas().isEmpty());
        assertTrue(player.getUnlockedScenePoints().isEmpty());
    }

    @Test void existingFullUnlockProgressSurvivesRepeatedLoginsWithoutAnotherCommand() throws Exception {
        var player = player();
        var saved = new HashSet<>(IntStream.range(1, 1000).boxed().toList());
        player.setUnlockedSceneAreas(Map.of(3, Collections.unmodifiableSet(saved)));
        assertEquals(ALL_COUNTRIES, snapshot(player));
        assertEquals(ALL_COUNTRIES, snapshot(player));
        assertEquals(Map.of(3, saved), player.getUnlockedSceneAreas());
        assertTrue(player.getUnlockedScenePoints().isEmpty());
    }

    @Test void specialScenesAndUnknownIdsCannotUnlockTeyvatCountries() throws Exception {
        var player = player();
        player.getUnlockedSceneAreas(6).addAll(IntStream.range(1, 1000).boxed().toList());
        player.getUnlockedScenePoints(100).addAll(Set.of(128, 242, 482, 905));
        player.getUnlockedSceneAreas(3).add(99999);
        player.getUnlockedScenePoints(3).add(99999);
        assertEquals(List.of(4), snapshot(player));
    }

    @Test void newerResourceCountriesDoNotAddEntriesAbsentFromThe48Client() throws Exception {
        GameData.getCityDataMap().put(6, JSON.fromJson("{\"cityId\":6,\"areaIdVec\":[43,44,45,46]}", CityData.class));
        var player = player();
        player.getUnlockedSceneAreas(3).addAll(Set.of(43, 44, 45, 46));
        assertEquals(List.of(4), snapshot(player));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, -2})
    void unlockMapCommandImmediatelySendsTheCountryList(int mode) throws Exception {
        var player = player();
        var unlock = SetPropCommand.class.getDeclaredMethod("unlockMap", Player.class, int.class);
        unlock.setAccessible(true);
        assertEquals(true, unlock.invoke(new SetPropCommand(), player, mode));
        assertEquals(3, player.packets.size());
        assertInstanceOf(PacketScenePointUnlockNotify.class, player.packets.get(0));
        assertInstanceOf(PacketSceneAreaUnlockNotify.class, player.packets.get(1));
        assertEquals(ALL_COUNTRIES, tags(player.packets.get(2)));
        assertEquals(ALL_COUNTRIES, snapshot(player));
    }

    @Test void unlockingANewCountrySendsAnUpdateAndRepeatingItDoesNotSendAnotherSnapshot() throws Exception {
        var player = player();
        var progress = new PlayerProgressManager(player);
        progress.unlockSceneArea(3, 7);
        assertEquals(2, player.packets.size());
        assertInstanceOf(PacketSceneAreaUnlockNotify.class, player.packets.get(0));
        assertEquals(List.of(4, 5), tags(player.packets.get(1)));
        progress.unlockSceneArea(3, 7);
        progress.unlockSceneArea(3, 8); // Another area in the same country.
        progress.unlockSceneArea(6, 24); // An unrelated scene.
        assertEquals(1, player.packets.stream().filter(PacketPlayerWorldSceneInfoListNotify.class::isInstance).count());
        assertEquals(List.of(4, 5), snapshot(player));
    }

    @Test void countryListUsesMapTagIdsWhilePreservingTheSceneSnapshot() throws Exception {
        var player = player();
        player.getUnlockedSceneAreas(3).addAll(Set.of(1, 7, 11, 24, 35));
        player.getSceneTags().put(100, Set.of(1251, 1252));
        var packet = new PacketPlayerWorldSceneInfoListNotify(player);
        var old = PlayerWorldSceneInfoListNotify.parseFrom(packet.getData());
        assertEquals(ALL_COUNTRIES, old.getUnlockedAreaIdListList());
        assertEquals(Set.of(1, 3, 6, 100), new HashSet<>(old.getInfoListList().stream().map(i -> i.getSceneId()).toList()));
        assertEquals(Set.of(1251, 1252), new HashSet<>(old.getInfoListList().stream()
                .filter(i -> i.getSceneId() == 100).findFirst().orElseThrow().getSceneTagIdListList()));
        assertEquals(ALL_COUNTRIES, tags(packet));
        assertEquals(old, PlayerWorldSceneInfoListNotify.parseFrom(
                Protocol48.inbound("PlayerWorldSceneInfoListNotify", Protocol48.outbound(packet).getData())));
    }
}
