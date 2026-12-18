package emu.grasscutter.game.quest;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.PersonalLineData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.enums.*;
import emu.grasscutter.net.proto.LockedPersonallineDataOuterClass.LockedPersonallineData;

/** Read the player's actual story progress without starting or completing quests on menu open. */
public final class PersonalLineProgress {
    private PersonalLineProgress() {}

    public static boolean isStarted(Player player, PersonalLineData line) {
        var quest = player.getQuestManager().getQuestById(line.getStartQuestId());
        return player.getPersonalLineList().contains(line.getId())
                || quest != null && quest.getState() != QuestState.QUEST_STATE_UNSTARTED;
    }

    public static boolean isFinished(Player player, PersonalLineData line) {
        var chapter = GameData.getChapterDataMap().get(line.getChapterId());
        if (chapter != null && chapter.getEndQuestId() > 0) {
            var end = player.getQuestManager().getQuestById(chapter.getEndQuestId());
            return end != null && end.getState() == QuestState.QUEST_STATE_FINISHED;
        }
        var config = GameData.getQuestDataMap().get(line.getStartQuestId());
        var main = config == null ? null : player.getQuestManager().getMainQuestById(config.getMainId());
        return main != null && main.isFinished();
    }

    public static LockedPersonallineData lock(Player player, PersonalLineData line) {
        var chapter = GameData.getChapterDataMap().get(line.getChapterId());
        if (chapter != null && player.getLevel() < chapter.getNeedPlayerLevel()) {
            return LockedPersonallineData.newBuilder().setPersonalLineId(line.getId())
                    .setLockReasonValue(0).setLevel(chapter.getNeedPlayerLevel()).build();
        }
        var start = GameData.getQuestDataMap().get(line.getStartQuestId());
        if (start != null && start.getAcceptCond() != null) {
            for (var condition : start.getAcceptCond()) {
                if (condition.getType() == QuestCond.QUEST_COND_PLAYER_LEVEL_EQUAL_GREATER
                        && condition.getParam() != null && condition.getParam().length > 0
                        && player.getLevel() < condition.getParam()[0]) {
                    return LockedPersonallineData.newBuilder().setPersonalLineId(line.getId())
                            .setLockReasonValue(0).setLevel(condition.getParam()[0]).build();
                }
            }
        }
        if (GAME_OPTIONS.questing.enabled && line.getPreQuestId() != null) {
            for (int id : line.getPreQuestId()) {
                var quest = player.getQuestManager().getQuestById(id);
                if (quest == null || quest.getState() != QuestState.QUEST_STATE_FINISHED) {
                    return LockedPersonallineData.newBuilder().setPersonalLineId(line.getId())
                            .setLockReasonValue(1).setQuestParam(LockedPersonallineData.QuestParam.newBuilder()
                                    .setQuestId(id)).build();
                }
            }
        }
        return null;
    }
}
