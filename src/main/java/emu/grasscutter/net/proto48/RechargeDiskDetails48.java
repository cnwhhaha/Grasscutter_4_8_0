package emu.grasscutter.net.proto48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import com.google.gson.Gson;
import com.google.protobuf.UnknownFieldSet;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.data.common.PointData;
import emu.grasscutter.data.binout.ScenePointEntry;

/** Initial, unplayed level records required for the 4.8 Recharge Disk challenge selection. */
public final class RechargeDiskDetails48 {
    private static final class Level { int levelId; int openDay; int dungeonId; }
    private static final class Config { List<Level> levels; }
    private static final Config CONFIG = load();
    private static final class Entry { int sceneId; int pointId; PointData point; }
    private static final Entry ENTRY = loadEntry();
    private RechargeDiskDetails48() {}
    private static Entry loadEntry() {
        try (var input = RechargeDiskDetails48.class.getResourceAsStream("/proto48/recharge-disk-entry.json")) {
            if (input == null) throw new IllegalStateException("Missing 4.8 Recharge Disk entrance");
            var entry = new Gson().fromJson(new InputStreamReader(input, StandardCharsets.UTF_8), Entry.class);
            entry.point.setId(entry.pointId);
            return entry;
        } catch (IOException exception) { throw new ExceptionInInitializerError(exception); }
    }
    /** Restore the timed 4.8 entrance omitted from later base scene point exports. */
    public static void registerEntryPoint() {
        int key = (ENTRY.sceneId << 16) + ENTRY.pointId;
        GameData.getScenePointEntryMap().putIfAbsent(key, new ScenePointEntry(ENTRY.sceneId, ENTRY.point));
        if (!GameData.getScenePointIdList().contains(ENTRY.pointId)) GameData.getScenePointIdList().add(ENTRY.pointId);
        var scenePoints = GameData.getScenePointsPerScene().computeIfAbsent(ENTRY.sceneId, ignored -> new java.util.ArrayList<>());
        if (!scenePoints.contains(ENTRY.pointId)) scenePoints.add(ENTRY.pointId);
    }
    /** The 4.8 client has entry 1344, even when the server's older point table lacks it. */
    public static List<Integer> dungeonsForEntry(Player player, int sceneId, int pointId) {
        if (sceneId != 3 || pointId != 1344 || player.getActivityManager() == null
                || !player.getActivityManager().isActivityOpen(5202) || GAME_OPTIONS.questing.enabled) return List.of();
        var activity = player.getActivityManager().getActivityConfigs().stream()
                .filter(c -> c.getActivityId() == 5202).findFirst().orElse(null);
        if (activity == null || activity.getBeginTime() == null) return List.of();
        long day = Math.floorDiv(System.currentTimeMillis() - activity.getBeginTime().getTime(), 86400000L) + 1;
        return CONFIG.levels.stream().filter(l -> day >= l.openDay)
                .map(l -> l.dungeonId).filter(GameData.getDungeonDataMap()::containsKey).toList();
    }
    private static Config load() {
        try (var input = RechargeDiskDetails48.class.getResourceAsStream("/proto48/recharge-disk-levels.json")) {
            if (input == null) throw new IllegalStateException("Missing Recharge Disk level data");
            return new Gson().fromJson(new InputStreamReader(input, StandardCharsets.UTF_8), Config.class);
        } catch (IOException exception) { throw new ExceptionInInitializerError(exception); }
    }
    private static long number(UnknownFieldSet fields, int tag) {
        var values = fields.getField(tag).getVarintList(); return values.isEmpty() ? 0 : values.get(0);
    }
    private static UnknownFieldSet.Field integer(long n) { return UnknownFieldSet.Field.newBuilder().addVarint(n).build(); }
    static byte[] complete(byte[] payload) throws IOException {
        var info = UnknownFieldSet.parseFrom(payload);
        if (number(info, 1) != 4803 || number(info, 10) != 5202 || info.hasField(2025)) return payload;
        long now = System.currentTimeMillis() / 1000;
        long begin = number(info, 1157); if (begin == 0) begin = number(info, 15);
        long day = Math.floorDiv(now - begin, 86400) + 1;
        boolean active = begin > 0 && now >= number(info, 15) && now < number(info, 3) && number(info, 13) == 0;
        var levels = UnknownFieldSet.Field.newBuilder();
        for (var level : CONFIG.levels) {
            var entry = UnknownFieldSet.newBuilder().addField(1, integer(level.levelId));
            if (active && day >= level.openDay && !GAME_OPTIONS.questing.enabled) entry.addField(4, integer(1));
            levels.addLengthDelimited(entry.build().toByteString());
        }
        var detail = UnknownFieldSet.newBuilder().addField(6, levels.build()).build();
        return info.toBuilder().addField(2025, UnknownFieldSet.Field.newBuilder()
                .addLengthDelimited(detail.toByteString()).build()).build().toByteArray();
    }
}
