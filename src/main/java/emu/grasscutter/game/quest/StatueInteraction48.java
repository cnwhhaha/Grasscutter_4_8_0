package emu.grasscutter.game.quest;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import com.google.gson.JsonParser;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.net.proto.QuestOuterClass.Quest;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Client menu consistency for already-unlocked statues when story questing is disabled. */
public final class StatueInteraction48 {
    public record Rule(int questId, int parentQuestId, int sceneId, int pointId, int areaId, int talkId) {}
    private static final List<Rule> RULES = load();
    private StatueInteraction48() {}
    private static List<Rule> load() {
        try (var input = StatueInteraction48.class.getResourceAsStream("/proto48/statue-interaction-quests.json")) {
            if (input == null) throw new IOException("Missing statue interaction conditions");
            var result = new ArrayList<Rule>();
            for (var element : JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("rules")) {
                var rule = element.getAsJsonObject();
                result.add(new Rule(rule.get("questId").getAsInt(), rule.get("parentQuestId").getAsInt(),
                        rule.get("sceneId").getAsInt(), rule.get("pointId").getAsInt(),
                        rule.get("areaId").getAsInt(), rule.get("talkId").getAsInt()));
            }
            return List.copyOf(result);
        } catch (IOException error) { throw new ExceptionInInitializerError(error); }
    }
    public static List<Rule> rules() { return RULES; }
    public static Map<Integer, Quest> unlockedQuestStates(Player player) {
        var result = new LinkedHashMap<Integer, Quest>();
        if (GAME_OPTIONS.questing.enabled) return result;
        for (var rule : RULES) {
            if (player.getUnlockedScenePoints(rule.sceneId()).contains(rule.pointId())
                    && player.getUnlockedSceneAreas(rule.sceneId()).contains(rule.areaId())) {
                result.put(rule.questId(), Quest.newBuilder().setQuestId(rule.questId())
                        .setParentQuestId(rule.parentQuestId())
                        .setState(QuestState.QUEST_STATE_FINISHED.getValue()).build());
            }
        }
        return result;
    }
    public static Quest snapshot(GameQuest quest) {
        var actual = quest.toProto();
        if (GAME_OPTIONS.questing.enabled
                || RULES.stream().noneMatch(rule -> rule.questId() == actual.getQuestId())) return actual;
        return snapshot(quest.getOwner(), actual);
    }
    public static Quest snapshot(Player player, Quest actual) {
        if (GAME_OPTIONS.questing.enabled || player == null) return actual;
        var state = unlockedQuestStates(player).get(actual.getQuestId());
        return state == null ? actual : actual.toBuilder().setState(state.getState()).build();
    }
}
