package emu.grasscutter.game.player;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.InvestigationTargetData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.net.proto.InvestigationOuterClass.Investigation;
import emu.grasscutter.net.proto.InvestigationTargetOuterClass.InvestigationTarget;
import emu.grasscutter.net.proto.PlayerInvestigationAllInfoNotifyOuterClass.PlayerInvestigationAllInfoNotify;
import java.util.*;

/** Reconcile owned state, retain completed objectives, and record real historical actions. */
public final class InvestigationProgress50 {
    private InvestigationProgress50() {}
    public static List<InvestigationTargetData> targets() {
        return GameData.getInvestigationTargetDataMap().values().stream().filter(target -> {
            var chapter=GameData.getInvestigationDataMap().get(target.getInvestigationId());
            return chapter!=null&&chapter.isRankChapter();
        }).sorted(Comparator.comparingInt(InvestigationTargetData::getId)).toList();
    }
    private static int param(InvestigationTargetData target,int index,int fallback) {
        var config=target.getTriggerConfig();
        if(config==null||config.getParamList()==null||index>=config.getParamList().size())return fallback;
        try{return Integer.parseInt(config.getParamList().get(index));}catch(NumberFormatException ignored){return fallback;}
    }
    private static boolean contains(InvestigationTargetData target,int index,int id) {
        var config=target.getTriggerConfig();
        if(config==null||config.getParamList()==null||index>=config.getParamList().size())return false;
        return Arrays.stream(config.getParamList().get(index).split("[;,]"))
                .anyMatch(value -> value.equals(Integer.toString(id)));
    }
    private static boolean relic(GameItem item){return item.getItemType()==ItemType.ITEM_RELIQUARY;}
    private static boolean weapon(GameItem item){return item.getItemType()==ItemType.ITEM_WEAPON;}
    private static boolean fourPieceSet(Avatar avatar,int rank) {
        if(avatar.getEquips()==null)return false;
        var sets=new HashMap<Integer,Integer>();
        for(var item:avatar.getEquips().values()) {
            if(!relic(item)||item.getItemData()==null||item.getItemData().getRankLevel()<rank)continue;
            sets.merge(item.getItemData().getSetId(),1,Integer::sum);
        }
        return sets.entrySet().stream().anyMatch(entry -> entry.getKey()>0&&entry.getValue()>=4);
    }
    private static int current(Player player,InvestigationTargetData target,List<GameItem> items,List<Avatar> avatars) {
        if(target.getQuestId()!=0&&player.getQuestManager()!=null) {
            var quest=player.getQuestManager().getQuestById(target.getQuestId());
            if(quest!=null&&quest.getState()==QuestState.QUEST_STATE_FINISHED)return target.getProgress();
        }
        var config=target.getTriggerConfig();if(config==null||config.getTriggerType()==null)return 0;
        int a=param(target,0,0),b=param(target,1,0);
        long count=switch(config.getTriggerType()) {
            case "TRIGGER_UNLOCK_AREA" -> player.getUnlockedSceneAreas()!=null&&player.getUnlockedSceneAreas().values().stream().anyMatch(areas -> areas.contains(a))?1:0;
            case "TRIGGER_UNLOCK_TRANS_POINT" -> player.getUnlockedScenePoints()==null?0:player.getUnlockedScenePoints().values().stream().mapToInt(Set::size).sum();
            case "TRIGGER_CITY_LEVEL_UP" -> player.getCityInfoData()!=null&&player.getCityInfoData().containsKey(a)&&player.getCityInfoData().get(a).getLevel()>=b?1:0;
            case "TRIGGER_WEAPON_UPGRADE" -> items.stream().filter(item -> weapon(item)&&item.getLevel()>=a).count();
            case "TRIGGER_WEAPON_PROMOTE" -> items.stream().filter(item -> weapon(item)&&item.getPromoteLevel()>=a).count();
            case "TRIGGER_SPECIFIED_WEAPON_UPGRADE" -> items.stream().filter(item -> weapon(item)&&item.getItemId()==a&&item.getLevel()>=b).count();
            case "TRIGGER_AVATAR_UPGRADE" -> avatars.stream().filter(avatar -> avatar.getLevel()>=a).count();
            case "TRIGGER_AVATAR_PROMOTE" -> avatars.stream().filter(avatar -> avatar.getPromoteLevel()>=a).count();
            case "TRIGGER_AVATAR_PROMOTE_EXCLUDING_PLAYER" -> avatars.stream().filter(avatar -> avatar.getAvatarId()!=10000005&&avatar.getAvatarId()!=10000007&&avatar.getPromoteLevel()>=a&&avatar.getSkillDepot()!=null&&avatar.getSkillDepot().getElementType().getValue()==b).count();
            case "TRIGGER_WEAR_RELIQUARY" -> avatars.stream().filter(avatar -> avatar.getEquips()!=null&&avatar.getEquips().values().stream().filter(InvestigationProgress50::relic).count()>=a).count();
            case "TRIGGER_RELIQUARY_UPGRADE" -> items.stream().filter(item -> relic(item)&&item.getLevel()>=a&&item.getItemData()!=null&&item.getItemData().getRankLevel()>=Math.max(1,b)).count();
            case "TRIGGER_RELIQUARY_UPGRADE_EQUAL_RANK_LEVEL" -> items.stream().filter(item -> relic(item)&&item.getLevel()>=a&&item.getItemData()!=null&&item.getItemData().getRankLevel()==b).count();
            case "TRIGGER_RELIQUARY_SET_NUM" -> avatars.stream().filter(avatar -> fourPieceSet(avatar,a)).count();
            case "TRIGGER_UNLOCK_RECIPE" -> player.getUnlockedRecipies()==null?0:player.getUnlockedRecipies().size();
            case "TRIGGER_UPGRADE_TALENT" -> avatars.stream().filter(avatar -> avatar.getSkillDepot()!=null&&avatar.getSkillLevelMap()!=null).flatMap(avatar -> avatar.getSkillLevelMap().values().stream()).mapToInt(level -> Math.max(0,level-1)).sum();
            // Starting or cancelling an expedition is not a completed expedition.
            case "TRIGGER_AVATAR_EXPEDITION" -> 0;
            case "TRIGGER_TAKE_DUNGEON_FIRST_PASS_REWARD" -> player.getPlayerProgress()==null?0:player.getPlayerProgress().getCompletedDungeons().intStream().filter(id -> contains(target,0,id)).count();
            case "TRIGGER_FINISH_DUNGEON" -> player.getPlayerProgress()==null?0:player.getPlayerProgress().getCompletedDungeons().intStream().filter(id -> contains(target,0,id)).count();
            case "TRIGGER_FINISH_TOWER_LEVEL" -> tower(player,a,b);
            case "TRIGGER_OBTAIN_RELIQUARY_HISTORY_COUNT" -> relicHistory(player,a,items);
            default -> 0;
        };
        return (int)Math.min(Integer.MAX_VALUE,count);
    }
    private static int tower(Player player,int floor,int chamber) {
        if(player.getTowerManager()==null||player.getTowerData()==null)return 0;
        return player.getTowerManager().getRecordMap().values().stream().anyMatch(record ->
                record.getFloorId()==1000+floor&&record.getPassedLevelMap()!=null&&record.getPassedLevelMap().size()>=chamber)?1:0;
    }
    private static int relicHistory(Player player,int rank,List<GameItem> items) {
        long total=0;
        if(player.getPlayerProgress()!=null&&player.getPlayerProgress().getItemHistory()!=null)
            for(var entry:player.getPlayerProgress().getItemHistory().values()) {
                var data=GameData.getItemDataMap().get(entry.getItemId());
                if(data!=null&&data.getItemType()==ItemType.ITEM_RELIQUARY&&data.getRankLevel()==rank)total+=entry.getObtainedCount();
            }
        long owned=items.stream().filter(item -> relic(item)&&item.getItemData()!=null&&item.getItemData().getRankLevel()==rank).count();
        return (int)Math.min(Integer.MAX_VALUE,Math.max(total,owned));
    }
    public static PlayerInvestigationAllInfoNotify snapshot(Player player) {
        var lock=player.getPlayerProgress();
        synchronized(lock==null?player:lock) {return buildSnapshot(player);}
    }
    private static PlayerInvestigationAllInfoNotify buildSnapshot(Player player) {
        var result=PlayerInvestigationAllInfoNotify.newBuilder();var progress=player.getPlayerProgress();
        var saved=progress==null?new HashMap<Integer,Integer>():progress.getInvestigationProgress();
        var takenTargets=progress==null?Set.<Integer>of():progress.getInvestigationTargetRewards();
        var takenChapters=progress==null?Set.<Integer>of():progress.getInvestigationChapterRewards();
        var items=player.getInventory()==null?List.<GameItem>of():List.copyOf(player.getInventory().getItems().values());
        var avatars=player.getAvatars()==null?List.<Avatar>of():List.copyOf(player.getAvatars().getAvatars().values());
        var targets=targets();boolean changed=false;
        for(var chapter:GameData.getInvestigationDataMap().values().stream().filter(value -> value.isRankChapter()&&player.getLevel()>=value.getUnlockLevel()).sorted(Comparator.comparingInt(value -> value.getId())).toList()) {
            var objectives=targets.stream().filter(target -> target.getInvestigationId()==chapter.getId()).toList();int complete=0;
            for(var target:objectives) {
                int previous=saved.getOrDefault(target.getId(),0);
                int value=Math.min(target.getProgress(),Math.max(previous,current(player,target,items,avatars)));
                if(value>previous){saved.put(target.getId(),value);changed=true;}
                boolean done=target.getProgress()>0&&value>=target.getProgress();if(done)complete++;
                result.addInvestigationTargetList(InvestigationTarget.newBuilder().setQuestId(target.getId()).setInvestigationId(chapter.getId()).setProgress(value).setTotalProgress(target.getProgress()).setStateValue(takenTargets.contains(target.getId())?3:done?2:1));
            }
            result.addInvestigationList(Investigation.newBuilder().setId(chapter.getId()).setProgress(complete).setTotalProgress(objectives.size()).setStateValue(takenChapters.contains(chapter.getId())?3:!objectives.isEmpty()&&complete==objectives.size()?2:1));
        }
        if(changed&&progress!=null)player.save();return result.build();
    }
    public static void recordChest(Player player,emu.grasscutter.game.entity.EntityGadget gadget) {
        recordWorldEvent(player,"TRIGGER_OPEN_CHEST_WITH_GADGET_ID",gadget);
    }
    public static void recordWorldEvent(Player player,String type,emu.grasscutter.game.entity.EntityGadget gadget) {
        if(player==null||player.getPlayerProgress()==null||gadget.getGroupId()==0||gadget.getConfigId()==0)return;
        if(targets().stream().noneMatch(t -> t.getTriggerConfig()!=null&&type.equals(t.getTriggerConfig().getTriggerType())&&contains(t,0,gadget.getGadgetId())))return;
        var progress=player.getPlayerProgress();
        synchronized(progress) {
            String key=type+":"+gadget.getScene().getId()+":"+gadget.getGroupId()+":"+gadget.getConfigId();
            if(!progress.getInvestigationWorldEvents().add(key))return;
            record(player,type,gadget.getGadgetId(),1);
            player.save();
        }
    }
    public static void record(Player player,String type,int key,int amount) {
        if(player==null||amount<=0||player.getPlayerProgress()==null)return;
        boolean changed=false;var progress=player.getPlayerProgress();
        synchronized(progress) {
            for(var target:targets()) {
                var config=target.getTriggerConfig();if(config==null||!type.equals(config.getTriggerType()))continue;
                boolean matches=switch(type) {
                    case "TRIGGER_MONSTER_DIE","TRIGGER_OPEN_CHEST_WITH_GADGET_ID","TRIGGER_FINISH_DUNGEON","TRIGGER_BUY_SHOP_GOODS","TRIGGER_OPEN_BLOSSOM_CHEST","TRIGGER_COST_MATERIAL","TRIGGER_UNLOCK_GATE_TEMPLE" -> contains(target,0,key);
                    case "TRIGGER_FORGE_WEAPON" -> key>=param(target,0,0);
                    default -> true;
                };
                if(!matches)continue;
                int previous=progress.getInvestigationProgress().getOrDefault(target.getId(),0);
                int value=(int)Math.min(target.getProgress(),(long)previous+amount);
                if(value>previous){progress.getInvestigationProgress().put(target.getId(),value);changed=true;}
            }
        }
        if(changed)player.save();
    }
}
