package emu.grasscutter.game.player;

import com.google.gson.JsonParser;
import emu.grasscutter.net.proto.WidgetSlotTagOuterClass.WidgetSlotTag;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Native 4.8 companion materials use ATTACH_AVATAR when equip requests omit tag_list. */
public final class WidgetSlots48 {
    private static final Map<Integer, List<WidgetSlotTag>> TAGS = load();
    private WidgetSlots48() {}

    private static Map<Integer, List<WidgetSlotTag>> load() {
        var result = new HashMap<Integer, List<WidgetSlotTag>>();
        try (var input = WidgetSlots48.class.getResourceAsStream("/proto48/widget-slot-tags.json")) {
            if (input == null) throw new IllegalStateException("Missing widget slot defaults");
            var rows = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonArray();
            for (var row : rows) {
                var object = row.getAsJsonObject();
                var tags = new ArrayList<WidgetSlotTag>();
                for (var tag : object.getAsJsonArray("tagList")) {
                    var value = WidgetSlotTag.forNumber(tag.getAsInt());
                    if (value == null) throw new IllegalStateException("Unknown widget slot");
                    tags.add(value);
                }
                result.put(object.get("materialID").getAsInt(), List.copyOf(tags));
            }
            return Map.copyOf(result);
        } catch (java.io.IOException exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static List<WidgetSlotTag> defaults(int materialId) {
        return TAGS.getOrDefault(materialId, List.of(WidgetSlotTag.WIDGET_SLOT_TAG_QUICK_USE));
    }

    public static boolean isCompanion(int materialId) {
        return TAGS.containsKey(materialId);
    }
}
