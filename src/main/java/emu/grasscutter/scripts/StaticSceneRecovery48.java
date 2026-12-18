package emu.grasscutter.scripts;

import com.google.gson.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.utils.FileUtils;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Reconnect verified static definitions already shipped in resources, without replacing groups. */
public final class StaticSceneRecovery48 {
    private record Definition(
            int sceneId,
            int blockId,
            int groupId,
            Position pos,
            String sha256,
            String path,
            int entities) {}

    private static final Map<Integer, List<Definition>> BLOCKS = load();

    private StaticSceneRecovery48() {}

    private static Map<Integer, List<Definition>> load() {
        try (var stream =
                StaticSceneRecovery48.class.getResourceAsStream("/proto48/static-scene-groups-v76.json")) {
            if (stream == null) return Map.of();
            var gson = new Gson();
            var root =
                    JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                            .getAsJsonObject();
            var result = new HashMap<Integer, List<Definition>>();
            for (var element : root.getAsJsonArray("groups")) {
                var data = element.getAsJsonObject();
                var row =
                        new Definition(
                                data.get("sceneId").getAsInt(),
                                data.get("blockId").getAsInt(),
                                data.get("groupId").getAsInt(),
                                gson.fromJson(data.get("pos"), Position.class),
                                data.get("sha256").getAsString(),
                                data.get("path").getAsString(),
                                data.get("entities").getAsInt());
                result.computeIfAbsent(row.blockId(), ignored -> new ArrayList<>()).add(row);
            }
            return result;
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static boolean hasScene(int sceneId) {
        return BLOCKS.values().stream()
                .flatMap(Collection::stream)
                .anyMatch(d -> d.sceneId() == sceneId);
    }

    public static int addMissingGroups(SceneBlock block) {
        int added = 0;
        for (var row : BLOCKS.getOrDefault(block.id, List.of())) {
            if (row.sceneId() != block.sceneId || block.groups.containsKey(row.groupId())) continue;
            try {
                var path = FileUtils.getScriptPath(row.path());
                if (!Files.isRegularFile(path)) continue;
                var hash =
                        HexFormat.of()
                                .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
                if (!hash.equals(row.sha256())) {
                    Grasscutter.getLogger()
                            .warn("[SceneRecovery] Changed group definition, leaving {} unlinked", row.groupId());
                    continue;
                }
                var group = SceneGroup.of(row.groupId());
                group.pos = row.pos().clone();
                group.block_id = row.blockId();
                block.groups.put(group.id, group);
                added++;
            } catch (Exception e) {
                Grasscutter.getLogger().warn("[SceneRecovery] Unable to link group {}", row.groupId(), e);
            }
        }
        return added;
    }
}
