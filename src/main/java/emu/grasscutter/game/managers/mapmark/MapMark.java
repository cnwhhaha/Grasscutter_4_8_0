package emu.grasscutter.game.managers.mapmark;

import dev.morphia.annotations.Entity;
import dev.morphia.annotations.PreLoad;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.proto.MapMarkFromTypeOuterClass.MapMarkFromType;
import emu.grasscutter.net.proto.MapMarkPointOuterClass.MapMarkPoint;
import emu.grasscutter.net.proto.MapMarkPointTypeOuterClass.MapMarkPointType;
import org.bson.Document;

@Entity
public class MapMark {
    private int sceneId;
    private String name;
    private Position position;
    private MapMarkPointType mapMarkPointType;
    private int monsterId;
    private MapMarkFromType mapMarkFromType;
    private int questId;
    private int mapLayerId;

    @PreLoad
    private void readLegacyEnumNames(Document document) {
        // Older servers persisted the proto enum's former Java name in player saves.
        normalizeEnumName(document, "mapMarkPointType", "MapMarkPointType_", "MAP_MARK_POINT_TYPE_");
        normalizeEnumName(document, "mapMarkFromType", "MapMarkFromType_", "MAP_MARK_FROM_TYPE_");
    }

    private static void normalizeEnumName(
            Document document, String field, String legacyPrefix, String currentPrefix) {
        if (document.get(field) instanceof String name && name.startsWith(legacyPrefix)) {
            document.put(field, currentPrefix + name.substring(legacyPrefix.length()));
        }
    }

    @Deprecated // Morhpia
    public MapMark() {
        this.mapMarkPointType = MapMarkPointType.MAP_MARK_POINT_TYPE_MONSTER;
        this.mapMarkFromType = MapMarkFromType.MAP_MARK_FROM_TYPE_MONSTER;
    }

    public MapMark(MapMarkPoint mapMarkPoint) {
        this.sceneId = mapMarkPoint.getSceneId();
        this.name = mapMarkPoint.getName();
        this.position = new Position(mapMarkPoint.getPos());
        this.mapMarkPointType = mapMarkPoint.getPointType();
        this.monsterId = mapMarkPoint.getMonsterId();
        this.mapMarkFromType = mapMarkPoint.getFromType();
        this.questId = mapMarkPoint.getQuestId();
        this.mapLayerId = mapMarkPoint.getPCINBMGKKDJ();
    }

    public int getSceneId() {
        return this.sceneId;
    }

    public String getName() {
        return this.name;
    }

    public Position getPosition() {
        return this.position;
    }

    public MapMarkPointType getMapMarkPointType() {
        return this.mapMarkPointType;
    }

    public int getMonsterId() {
        return this.monsterId;
    }

    public MapMarkFromType getMapMarkFromType() {
        return this.mapMarkFromType;
    }

    public int getQuestId() {
        return this.questId;
    }

    public int getMapLayerId() {
        return this.mapLayerId;
    }
}
