package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

/** Supplies required 4.8 activity objects absent from the legacy Java schema. */
public final class ActivityDetails48 {
    // Internal carrier removed by Protocol48 before writing the native ActivityInfo.
    private static final int HAT_RECORD_CARRIER = 60000;
    private static final int TOY_WISH_CARRIER = 60003;
    private static final class Level { int levelId; int openDay; }
    private static final class Levels { List<Level> current; List<Level> hat; List<Level> combat; }
    private static final Levels LEVELS = loadLevels();

    private ActivityDetails48() {}

    private static Levels loadLevels() {
        try (var stream = ActivityDetails48.class.getResourceAsStream("/proto48/fairy-tales-levels.json")) {
            if (stream == null) throw new IllegalStateException("Missing Fairy Tales level data");
            return new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Levels.class);
        } catch (IOException exception) { throw new ExceptionInInitializerError(exception); }
    }

    private static long value(UnknownFieldSet fields, int tag) {
        var values = fields.getField(tag).getVarintList();
        return values.isEmpty() ? 0 : values.get(0);
    }

    private static UnknownFieldSet.Field integer(long value) {
        return UnknownFieldSet.Field.newBuilder().addVarint(value).build();
    }

    private static void addLevels(UnknownFieldSet.Builder detail, List<Level> levels,
            int listTag, int idTag, int openTag, long activityDay, boolean active) {
        var entries = UnknownFieldSet.Field.newBuilder();
        for (var level : levels) {
            var entry = UnknownFieldSet.newBuilder().addField(idTag, integer(level.levelId));
            if (active && activityDay >= level.openDay) entry.addField(openTag, integer(1));
            entries.addLengthDelimited(entry.build().toByteString());
        }
        detail.addField(listTag, entries.build());
    }

    public static void attachHatRecords(
            emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo.Builder info,
            emu.grasscutter.game.activity.PlayerActivityData data, int scheduleId) {
        var entries = UnknownFieldSet.Field.newBuilder();
        data.getFairyTalesHatRecords(scheduleId).entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey()).forEach(entry -> {
                    entries.addLengthDelimited(UnknownFieldSet.newBuilder()
                            .addField(15, integer(entry.getKey()))
                            .addField(7, integer(entry.getValue().getScore()))
                            .addField(13, integer(1)).build().toByteString());
                });
        info.mergeUnknownFields(UnknownFieldSet.newBuilder()
                .addField(HAT_RECORD_CARRIER, entries.build()).build());
    }

    public static void attachToyWishes(
            emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo.Builder info,
            emu.grasscutter.game.activity.PlayerActivityData data, int scheduleId) {
        var entries = UnknownFieldSet.Field.newBuilder();
        data.getFairyTalesToyWishes(scheduleId).entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey()).forEach(entry -> entries.addLengthDelimited(
                        UnknownFieldSet.newBuilder().addField(1, integer(entry.getKey()))
                                .addField(2, integer(entry.getValue())).build().toByteString()));
        info.mergeUnknownFields(UnknownFieldSet.newBuilder().addField(TOY_WISH_CARRIER, entries.build()).build());
    }

    static byte[] complete(byte[] payload, byte[] legacyPayload) throws IOException {
        payload = RechargeDiskDetails48.complete(payload);
        payload = BirdBallDetails48.complete(payload, legacyPayload);
        var currentPlay = UnknownFieldSet.parseFrom(legacyPayload).getField(60002).getLengthDelimitedList();
        if (!currentPlay.isEmpty()) {
            payload = UnknownFieldSet.parseFrom(payload).toBuilder().addField(480,
                    UnknownFieldSet.Field.newBuilder().addLengthDelimited(currentPlay.get(0)).build())
                    .build().toByteArray();
        }
        var info = UnknownFieldSet.parseFrom(payload);
        var types = info.getField(1).getVarintList();
        if (types.isEmpty() || types.get(0) != 4802L || info.hasField(1128)) {
            return payload;
        }

        var wishes = UnknownFieldSet.parseFrom(legacyPayload).getField(TOY_WISH_CARRIER);
        if (!wishes.getLengthDelimitedList().isEmpty()) {
            info = info.toBuilder().addField(123, wishes).build();
        }
        // The Fairy Tales UI requires this oneof even during scene initialization.
        var detail = UnknownFieldSet.newBuilder()
                .addField(9, UnknownFieldSet.Field.newBuilder()
                        .addLengthDelimited(ByteString.EMPTY).build());
        if (value(info, 10) == 2032 && !GAME_OPTIONS.questing.enabled) {
            // Sandbox servers cannot finish the story prerequisites. Supply each
            // configured level, using the schedule for day gates, without inventing
            // scores, completions or reward claims. Actual plays require scene scripts.
            long now = System.currentTimeMillis() / 1000;
            long begin = value(info, 1157);
            if (begin == 0) begin = value(info, 15);
            long day = Math.floorDiv(now - begin, 86400) + 1;
            boolean active = begin > 0 && value(info, 15) > 0 && now >= value(info, 15)
                    && now < value(info, 3)
                    && value(info, 13) == 0;
            // KNMDIBENAAE.MCOJAFEPMGL exits before initializing its schedule and
            // selectable toys if this native area list is absent. Do not mark toys owned.
            var toyAreas = UnknownFieldSet.Field.newBuilder();
            for (int area = 1; area <= 3; area++) {
                int openDay = area == 1 ? 1 : area == 2 ? 4 : 6;
                var state = UnknownFieldSet.newBuilder().addField(2, integer(area));
                if (active && day >= openDay) state.addField(13, integer(1));
                toyAreas.addLengthDelimited(state.build().toByteString());
            }
            detail.clearField(9).addField(9, UnknownFieldSet.Field.newBuilder().addLengthDelimited(
                    UnknownFieldSet.newBuilder().addField(14, toyAreas.build()).build().toByteString()).build());
            addLevels(detail, LEVELS.current, 1, 6, 5, day, active);
            addLevels(detail, LEVELS.combat, 10, 13, 6, day, active);
            addLevels(detail, LEVELS.hat, 13, 15, 5, day, active);
            var saved = UnknownFieldSet.parseFrom(legacyPayload)
                    .getField(HAT_RECORD_CARRIER).getLengthDelimitedList();
            if (!saved.isEmpty()) {
                var records = new java.util.HashMap<Long, UnknownFieldSet>();
                for (var record : saved) {
                    var fields = UnknownFieldSet.parseFrom(record);
                    records.put(value(fields, 15), fields);
                }
                var levels = UnknownFieldSet.Field.newBuilder();
                for (var bytes : detail.build().getField(13).getLengthDelimitedList()) {
                    var fields = UnknownFieldSet.parseFrom(bytes);
                    var record = records.get(value(fields, 15));
                    if (record != null) fields = fields.toBuilder()
                            .addField(7, integer(value(record, 7))).addField(13, integer(1)).build();
                    levels.addLengthDelimited(fields.toByteString());
                }
                detail.clearField(13).addField(13, levels.build());
            }
        }
        return info.toBuilder()
                .addField(1128, UnknownFieldSet.Field.newBuilder()
                        .addLengthDelimited(detail.build().toByteString()).build())
                .build().toByteArray();
    }
}
