package io.grasscutter.database;

import static org.junit.jupiter.api.Assertions.*;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import dev.morphia.Morphia;
import dev.morphia.annotations.Entity;
import dev.morphia.mapping.Mapper;
import emu.grasscutter.game.managers.mapmark.MapMark;
import emu.grasscutter.net.proto.MapMarkFromTypeOuterClass.MapMarkFromType;
import emu.grasscutter.net.proto.MapMarkPointOuterClass.MapMarkPoint;
import emu.grasscutter.net.proto.MapMarkPointTypeOuterClass.MapMarkPointType;
import java.util.HashMap;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class MapMarkCompatibilityTest {
    private static MongoClient client;
    private static Mapper mapper;

    @BeforeAll
    static void setUp() {
        // Only exercise BSON mapping; no database requests or server startup are needed.
        client = MongoClients.create("mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100");
        mapper = Morphia.createDatastore(client, "mapmark_compatibility_test").getMapper();
        mapper.map(MapMark.class, MapMarksFixture.class);
    }

    @AfterAll
    static void tearDown() {
        client.close();
    }

    private static Document mark(String pointType, String fromType) {
        return new Document("sceneId", 3)
                .append("name", "saved landmark")
                .append("position", new Document("x", 10.5).append("y", 20.0).append("z", 30.5))
                .append("mapMarkPointType", pointType)
                .append("monsterId", 21010101)
                .append("mapMarkFromType", fromType)
                .append("questId", 123);
    }

    @ParameterizedTest
    @EnumSource(value = MapMarkPointType.class, names = "UNRECOGNIZED", mode = EnumSource.Mode.EXCLUDE)
    void readsEveryLegacyPointTypeInsidePlayerMap(MapMarkPointType expected) {
        var legacy = "MapMarkPointType_" + expected.name().substring("MAP_MARK_POINT_TYPE_".length());
        var document = new Document("mapMarks", new Document("x10z30", mark(legacy, "MapMarkFromType_NONE")));
        var player = mapper.fromDocument(MapMarksFixture.class, document);
        var restored = player.mapMarks.get("x10z30");
        assertEquals(expected, restored.getMapMarkPointType());
        assertEquals(MapMarkFromType.MAP_MARK_FROM_TYPE_NONE, restored.getMapMarkFromType());
        assertEquals(3, restored.getSceneId());
        assertEquals("saved landmark", restored.getName());
        assertEquals(10.5f, restored.getPosition().getX());
        assertEquals(20f, restored.getPosition().getY());
        assertEquals(30.5f, restored.getPosition().getZ());
        assertEquals(21010101, restored.getMonsterId());
        assertEquals(123, restored.getQuestId());

        var saved = mapper.toDocument(restored);
        assertEquals(expected.name(), saved.getString("mapMarkPointType"));
        assertEquals("MAP_MARK_FROM_TYPE_NONE", saved.getString("mapMarkFromType"));
    }

    @ParameterizedTest
    @EnumSource(value = MapMarkFromType.class, names = "UNRECOGNIZED", mode = EnumSource.Mode.EXCLUDE)
    void readsEveryLegacySourceType(MapMarkFromType expected) {
        var legacy = "MapMarkFromType_" + expected.name().substring("MAP_MARK_FROM_TYPE_".length());
        var restored = mapper.fromDocument(MapMark.class, mark("MAP_MARK_POINT_TYPE_NPC", legacy));
        assertEquals(MapMarkPointType.MAP_MARK_POINT_TYPE_NPC, restored.getMapMarkPointType());
        assertEquals(expected, restored.getMapMarkFromType());
    }

    @ParameterizedTest
    @EnumSource(value = MapMarkPointType.class, names = "UNRECOGNIZED", mode = EnumSource.Mode.EXCLUDE)
    void roundTripsCurrentMarks(MapMarkPointType pointType) {
        var original = new MapMark(MapMarkPoint.newBuilder()
                .setSceneId(3).setName("new landmark").setPointType(pointType)
                .setFromType(MapMarkFromType.MAP_MARK_FROM_TYPE_QUEST).setQuestId(321).build());
        var restored = mapper.fromDocument(MapMark.class, mapper.toDocument(original));
        assertEquals(pointType, restored.getMapMarkPointType());
        assertEquals(MapMarkFromType.MAP_MARK_FROM_TYPE_QUEST, restored.getMapMarkFromType());
        assertEquals(321, restored.getQuestId());
    }

    @Test
    void rejectsUnknownNamesRatherThanChangingTheirMeaning() {
        assertThrows(RuntimeException.class, () -> mapper.fromDocument(MapMark.class,
                mark("MapMarkPointType_UNKNOWN", "MapMarkFromType_NONE")));
    }

    @Entity(useDiscriminator = false)
    public static class MapMarksFixture {
        private HashMap<String, MapMark> mapMarks;
    }
}
