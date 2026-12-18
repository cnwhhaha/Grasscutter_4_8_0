package emu.grasscutter.game.activity;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.integer;

import com.google.gson.Gson;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.dungeons.DungeonSystem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto48.Protocol48;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Entry lifecycle for the 4.8 Metropole Trials, separate from client-simulated games. */
public final class FairyTalesCombat48 {
    public static final int ACTIVITY = 2032, SCENE = 100, POINT = 25;
    private static final class Level { int levelId, dungeonId, openDay; }
    private static final class Difficulty { int id, monsterLevel; }
    private static final class Config { List<Level> levels; List<Difficulty> difficulties; }
    private static final Config CONFIG = load();
    public record Selection(int scheduleId, int levelId, int difficulty, int monsterLevel,
            List<Integer> firstTeam, List<Integer> secondTeam) {}

    private FairyTalesCombat48() {}

    private static Config load() {
        try (var input = FairyTalesCombat48.class.getResourceAsStream("/proto48/fairy-tales-combat.json")) {
            if (input == null) throw new IllegalStateException("Missing Metropole Trials configuration");
            return new Gson().fromJson(new InputStreamReader(input, StandardCharsets.UTF_8), Config.class);
        } catch (IOException error) { throw new ExceptionInInitializerError(error); }
    }

    private static List<Integer> team(UnknownFieldSet request, int tag) throws IOException {
        var values = new ArrayList<Long>(request.getField(tag).getVarintList());
        for (var packed : request.getField(tag).getLengthDelimitedList()) {
            var input = CodedInputStream.newInstance(packed.toByteArray());
            while (!input.isAtEnd()) {
                values.add(input.readUInt64());
                if (values.size() > 4) throw new IllegalArgumentException("Too many team members");
            }
        }
        if (values.isEmpty() || values.size() > 4 || new HashSet<>(values).size() != values.size()
                || values.stream().anyMatch(id -> id <= 0 || id > Integer.MAX_VALUE))
            throw new IllegalArgumentException("Invalid Metropole Trials team");
        return values.stream().map(Long::intValue).toList();
    }

    public static int enter(Player player, DungeonSystem dungeons, UnknownFieldSet request) throws IOException {
        int levelId = integer(request, 2), difficultyId = integer(request, 4);
        var level = CONFIG.levels.stream().filter(row -> row.levelId == levelId).findFirst().orElse(null);
        var difficulty = CONFIG.difficulties.stream().filter(row -> row.id == difficultyId).findFirst().orElse(null);
        var activities = player.getActivityManager();
        if (level == null || difficulty == null || activities == null
                || !activities.isActivityActive(ACTIVITY) || !activities.isActivityOpen(ACTIVITY)) return 13496;
        var info = activities.getInfoProtoByActivityId(ACTIVITY);
        if (info == null || info.getIsFinished()) return 13496;
        var wire = UnknownFieldSet.parseFrom(Protocol48.outbound("ActivityInfo", info.toByteArray()));
        boolean open = false;
        for (var detailBytes : wire.getField(1128).getLengthDelimitedList()) {
            for (var entryBytes : UnknownFieldSet.parseFrom(detailBytes).getField(10).getLengthDelimitedList()) {
                var entry = UnknownFieldSet.parseFrom(entryBytes);
                if (integer(entry, 13) == levelId && integer(entry, 6) == 1) open = true;
            }
        }
        if (!open) return 13496;
        var first = team(request, 7);
        var second = team(request, 3);
        if (player.getAvatars() == null || player.getTeamManager() == null || player.isInMultiplayer()) return -1;
        var teams = new ArrayList<List<Long>>();
        for (var ids : List.of(first, second)) {
            var guids = new ArrayList<Long>();
            for (int avatarId : ids) {
                var avatar = player.getAvatars().getAvatarById(avatarId);
                if (avatar == null) return -1;
                guids.add(avatar.getGuid());
            }
            teams.add(List.copyOf(guids));
        }
        var source = player.getScene();
        var data = GameData.getDungeonDataMap().get(level.dungeonId);
        var selection = new Selection(info.getScheduleId(), levelId, difficultyId,
                difficulty.monsterLevel, first, second);
        if (source != null && data != null && source.getId() == data.getSceneId()
                && source.getDungeonManager() != null
                && selection.equals(source.getDungeonManager().getFairyTalesCombat())) return 0;
        if (source == null || source.getId() != SCENE || dungeons == null || data == null
                || !GameData.getSceneDataMap().containsKey(data.getSceneId())
                || data.getPassCond() != 0 && !GameData.getDungeonPassConfigDataMap().containsKey(data.getPassCond())) return -1;
        // DungeonSystem historically returns true even if a teleport event rejects the transfer.
        // Verify the actual destination before installing teams or acknowledging success.
        if (!dungeons.enterDungeon(player, POINT, level.dungeonId, true)) return -1;
        var destination = player.getScene();
        if (destination == null || destination == source || destination.getId() != data.getSceneId()
                || destination.getDungeonManager() == null) return -1;
        destination.setPrevScene(SCENE);
        destination.setPrevScenePoint(POINT);
        player.getTeamManager().setupTemporaryTeam(teams);
        player.getTeamManager().useTemporaryTeam(0);
        destination.getDungeonManager().setFairyTalesCombat(selection);
        return 0;
    }
}
