package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.scene.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.MapLayerInfoOuterClass.MapLayerInfo;
import emu.grasscutter.net.proto.PlayerWorldSceneInfoOuterClass.PlayerWorldSceneInfo;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketPlayerWorldSceneInfoListNotify;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import sun.misc.Unsafe;

class MapLayerProtocolTest {
    private static final Descriptors.FileDescriptor NATIVE;
    private static final JsonObject RESOURCE_IDS;
    private static final Unsafe MEMORY;
    private final Map<Integer, SceneData> scenes = new HashMap<>();
    private final Map<Integer, MapLayerData> layers = new HashMap<>();
    private final Map<Integer, MapLayerFloorData> floors = new HashMap<>();
    private final Map<Integer, MapLayerGroupData> groups = new HashMap<>();

    static {
        try (var input = MapLayerProtocolTest.class.getResourceAsStream("/protocol48/map-layer-4.8.pb");
                var ids = MapLayerProtocolTest.class.getResourceAsStream("/protocol48/map-layer-resource-ids-4.8.json")) {
            // Extracted client descriptors and resource IDs are independent of runtime.json.
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            RESOURCE_IDS = JsonParser.parseString(new String(ids.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    @BeforeEach void loadIds() {
        scenes.putAll(GameData.getSceneDataMap());
        layers.putAll(GameData.getMapLayerDataMap());
        floors.putAll(GameData.getMapLayerFloorDataMap());
        groups.putAll(GameData.getMapLayerGroupDataMap());
        GameData.getSceneDataMap().clear();
        GameData.getMapLayerDataMap().clear();
        GameData.getMapLayerFloorDataMap().clear();
        GameData.getMapLayerGroupDataMap().clear();
        var gson = new Gson();
        for (int id : new int[]{3, 6, 11, 100})
            GameData.getSceneDataMap().put(id, gson.fromJson("{\"id\":" + id + "}", SceneData.class));
        for (int id : ids("MapLayer"))
            GameData.getMapLayerDataMap().put(id, gson.fromJson("{\"id\":" + id + "}", MapLayerData.class));
        for (int id : ids("MapLayerFloor"))
            GameData.getMapLayerFloorDataMap().put(id, gson.fromJson("{\"id\":" + id + "}", MapLayerFloorData.class));
        for (int id : ids("MapLayerGroup"))
            GameData.getMapLayerGroupDataMap().put(id, gson.fromJson("{\"id\":" + id + "}", MapLayerGroupData.class));
    }

    @AfterEach void restoreIds() {
        GameData.getSceneDataMap().clear();
        GameData.getSceneDataMap().putAll(scenes);
        GameData.getMapLayerDataMap().clear();
        GameData.getMapLayerDataMap().putAll(layers);
        GameData.getMapLayerFloorDataMap().clear();
        GameData.getMapLayerFloorDataMap().putAll(floors);
        GameData.getMapLayerGroupDataMap().clear();
        GameData.getMapLayerGroupDataMap().putAll(groups);
    }

    public static class LayerPlayer extends Player {
        Map<Integer, Set<Integer>> tags;
        @Override public Map<Integer, Set<Integer>> getSceneTags() { return tags; }
    }

    private static LayerPlayer player() throws Exception {
        var player = (LayerPlayer) MEMORY.allocateInstance(LayerPlayer.class);
        player.setUnlockedSceneAreas(new HashMap<>());
        player.setUnlockedScenePoints(new HashMap<>());
        player.tags = new HashMap<>();
        player.tags.put(3, Set.of(102, 113));
        player.tags.put(6, Set.of(1051));
        player.tags.put(100, Set.of(1251, 1252));
        return player;
    }

    private static Set<Integer> ids(String name) {
        var result = new HashSet<Integer>();
        RESOURCE_IDS.getAsJsonArray(name).forEach(id -> result.add(id.getAsInt()));
        return result;
    }

    private static Object field(Message message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private static DynamicMessage nativeMessage(String raw, byte[] bytes) throws Exception {
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), bytes);
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return message;
    }

    private static List<Message> snapshot(Player player) throws Exception {
        var packet = Protocol48.outbound(new PacketPlayerWorldSceneInfoListNotify(player));
        assertNotNull(packet);
        assertEquals(3616, packet.getOpcode());
        var message = nativeMessage("LOLFDMIDOIC", packet.getData());
        return ((List<?>) field(message, 14)).stream().map(Message.class::cast).toList();
    }

    private static Message scene(List<Message> snapshot, int sceneId) {
        return snapshot.stream().filter(info -> field(info, 7).equals(sceneId)).findFirst().orElseThrow();
    }

    @ParameterizedTest
    @CsvSource({"MapLayerGroup,4,105", "MapLayer,6,238", "MapLayerFloor,14,171"})
    void sceneInitializationDeliversAllConfiguredIdsInTheirOwnLists(String resource, int tag, int count) throws Exception {
        var mainWorld = scene(snapshot(player()), 3);
        assertTrue(mainWorld.hasField(mainWorld.getDescriptorForType().findFieldByNumber(15)),
                "The old bridge silently dropped the map_layer_info child message");
        var layerInfo = (Message) field(mainWorld, 15);
        assertTrue(layerInfo.getUnknownFields().asMap().isEmpty());
        var actual = (List<?>) field(layerInfo, tag);
        assertEquals(count, actual.size());
        assertEquals(ids(resource), new HashSet<>(actual));
    }

    @Test void threeSimilarListsAreNotInterchangedWhenTheirIdsDiffer() throws Exception {
        var old = MapLayerInfo.newBuilder().addUnlockedMapLayerGroupIdList(31101)
                .addUnlockedMapLayerIdList(3110102).addUnlockedMapLayerFloorIdList(3110101).build();
        var message = nativeMessage("DLBFMIIAPGG", Protocol48.outbound("MapLayerInfo", old.toByteArray()));
        assertEquals(List.of(31101), field(message, 4));
        assertEquals(List.of(3110102), field(message, 6));
        assertEquals(List.of(3110101), field(message, 14));
    }

    @Test void reloginResendsTheFullLayerSnapshotWithoutChangingResourcesOrSavedTags() throws Exception {
        var player = player();
        var before = new HashMap<>(player.tags);
        assertEquals(snapshot(player), snapshot(player));
        assertEquals(before, player.tags);
        assertEquals(ids("MapLayer"), GameData.getMapLayerDataMap().keySet());
        assertEquals(ids("MapLayerFloor"), GameData.getMapLayerFloorDataMap().keySet());
        assertEquals(ids("MapLayerGroup"), GameData.getMapLayerGroupDataMap().keySet());
    }

    @Test void layerFixPreservesSceneIdsTagsAndOtherMaps() throws Exception {
        var snapshot = snapshot(player());
        assertEquals(Set.of(1, 3, 6, 11, 100), new HashSet<>(snapshot.stream().map(info -> field(info, 7)).toList()));
        for (int id : new int[]{3, 6, 11, 100}) {
            var info = scene(snapshot, id);
            assertEquals(false, field(info, 5));
            assertEquals(id != 6, info.hasField(info.getDescriptorForType().findFieldByNumber(15)));
        }
        assertEquals(Set.of(102, 113), new HashSet<>((List<?>) field(scene(snapshot, 3), 6)));
        assertEquals(List.of(1051), field(scene(snapshot, 6), 6));
        assertEquals(Set.of(1251, 1252), new HashSet<>((List<?>) field(scene(snapshot, 100), 6)));
    }

    @ParameterizedTest
    @CsvSource({"3,31101,3110102,3110101", "11,1160000,116000001,116000001", "100,10070101,1007010102,1007010103"})
    void eachMultilayerWorldReceivesItsOwnUsableLayerUnlocks(int sceneId, int group, int layer, int floor) throws Exception {
        var scene = scene(snapshot(player()), sceneId);
        assertTrue(scene.hasField(scene.getDescriptorForType().findFieldByNumber(15)));
        var info = (Message) field(scene, 15);
        assertTrue(((List<?>) field(info, 4)).contains(group));
        assertTrue(((List<?>) field(info, 6)).contains(layer));
        assertTrue(((List<?>) field(info, 14)).contains(floor));
    }

    @Test void simulankaReceivesAllThreeFloorsOnEveryLogin() throws Exception {
        for (int login = 0; login < 2; login++) {
            var info = (Message) field(scene(snapshot(player()), 100), 15);
            assertEquals(Set.of(10070101), ((List<?>) field(info, 4)).stream()
                    .map(Integer.class::cast).filter(id -> id >= 10000000).collect(java.util.stream.Collectors.toSet()));
            var expected = Set.of(1007010101, 1007010102, 1007010103);
            assertEquals(expected, ((List<?>) field(info, 14)).stream()
                    .map(Integer.class::cast).filter(id -> id >= 1000000000).collect(java.util.stream.Collectors.toSet()));
            assertTrue(((List<?>) field(info, 6)).containsAll(expected));
        }
    }

    @Test void emptyLayerResourcesStillProduceAValidSceneSnapshot() throws Exception {
        GameData.getMapLayerDataMap().clear();
        GameData.getMapLayerFloorDataMap().clear();
        GameData.getMapLayerGroupDataMap().clear();
        var layers = (Message) field(scene(snapshot(player()), 3), 15);
        for (int tag : new int[]{4, 6, 14}) assertEquals(List.of(), field(layers, tag));
    }

    @Test void packedNativeLayerDataRoundTripsThroughTheSceneWrapper() throws Exception {
        var descriptor = NATIVE.findMessageTypeByName("DLBFMIIAPGG");
        var layer = DynamicMessage.newBuilder(descriptor)
                .addRepeatedField(descriptor.findFieldByNumber(4), 31101)
                .addRepeatedField(descriptor.findFieldByNumber(6), 3110102)
                .addRepeatedField(descriptor.findFieldByNumber(14), 3110101).build();
        var sceneDescriptor = NATIVE.findMessageTypeByName("JFEOKKIJCDE");
        var nativeScene = DynamicMessage.newBuilder(sceneDescriptor)
                .setField(sceneDescriptor.findFieldByNumber(7), 3)
                .setField(sceneDescriptor.findFieldByNumber(15), layer).build();
        var old = PlayerWorldSceneInfo.parseFrom(Protocol48.inbound("PlayerWorldSceneInfo", nativeScene.toByteArray()));
        assertEquals(List.of(31101), old.getMapLayerInfo().getUnlockedMapLayerGroupIdListList());
        assertEquals(List.of(3110102), old.getMapLayerInfo().getUnlockedMapLayerIdListList());
        assertEquals(List.of(3110101), old.getMapLayerInfo().getUnlockedMapLayerFloorIdListList());
        assertEquals(nativeScene, nativeMessage("JFEOKKIJCDE", Protocol48.outbound("PlayerWorldSceneInfo", old.toByteArray())));
    }

    @Test void unpackedNativeListsAreAccepted() throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = CodedOutputStream.newInstance(bytes);
        out.writeUInt32(4, 31101);
        out.writeUInt32(6, 3110102);
        out.writeUInt32(6, 3110103);
        out.writeUInt32(14, 3110101);
        out.flush();
        var old = MapLayerInfo.parseFrom(Protocol48.inbound("MapLayerInfo", bytes.toByteArray()));
        assertEquals(List.of(31101), old.getUnlockedMapLayerGroupIdListList());
        assertEquals(List.of(3110102, 3110103), old.getUnlockedMapLayerIdListList());
        assertEquals(List.of(3110101), old.getUnlockedMapLayerFloorIdListList());
    }

    @Test void largeResourceIdsAndFullUint32ValuesArePreserved() throws Exception {
        var old = MapLayerInfo.newBuilder().addUnlockedMapLayerGroupIdList(10070101)
                .addUnlockedMapLayerFloorIdList(1007010103).addUnlockedMapLayerIdList(-1).build();
        var message = nativeMessage("DLBFMIIAPGG", Protocol48.outbound("MapLayerInfo", old.toByteArray()));
        assertEquals(List.of(10070101), field(message, 4));
        assertEquals(List.of(1007010103), field(message, 14));
        assertEquals(List.of(-1), field(message, 6));
    }
}
