package emu.grasscutter.net.proto48;

import com.google.protobuf.*;
import emu.grasscutter.game.expedition.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.utils.Utils;
import java.io.IOException;
import java.util.*;

/** 4.8 dispatch batches and reward groups have no equivalent in the legacy Java protos. */
public final class ExpeditionMessages53 {
    private ExpeditionMessages53() {}
    public static boolean nativeRequest(String name) {
        return name.equals("AvatarExpeditionStartReq") || name.equals("AvatarExpeditionGetRewardReq");
    }
    public static final class ExpeditionPacket extends BasePacket {
        private ExpeditionPacket(int opcode,UnknownFieldSet data){super(opcode);setData(data.toByteArray());}
    }
    private record Dispatch(long guid,int point,int hours) {}
    private static long number(UnknownFieldSet p,int tag) {
        var values=p.getField(tag).getVarintList();return values.isEmpty()?0:values.get(0);
    }
    private static UnknownFieldSet.Field integer(long n){return UnknownFieldSet.Field.newBuilder().addVarint(n).build();}
    private static UnknownFieldSet.Field message(UnknownFieldSet p){
        return UnknownFieldSet.Field.newBuilder().addLengthDelimited(p.toByteString()).build();
    }
    public static List<Integer> points(ExpeditionSystem system) {
        return system.getExpeditionRewardDataList().entrySet().stream()
                .filter(e->e.getKey()>=100 && e.getKey()<600 && e.getValue()!=null
                    && e.getValue().stream().anyMatch(r->r.getHourTime()>0
                        && r.getExpeditionRewardData()!=null && !r.getExpeditionRewardData().isEmpty()))
                .map(Map.Entry::getKey).sorted().toList();
    }
    private static UnknownFieldSet parameter(Dispatch d) {
        return UnknownFieldSet.newBuilder().addField(4,integer(d.point()))
                .addField(13,integer(d.hours())).addField(15,integer(d.guid())).build();
    }
    private static UnknownFieldSet.Field state(Player player)throws IOException {
        var entries=UnknownFieldSet.Field.newBuilder();
        for(var e:player.getExpeditionInfo().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            byte[] info=Protocol48.outbound("AvatarExpeditionInfo",e.getValue().toProto().toByteArray());
            entries.addLengthDelimited(UnknownFieldSet.newBuilder().addField(1,integer(e.getKey()))
                    .addField(2,UnknownFieldSet.Field.newBuilder().addLengthDelimited(ByteString.copyFrom(info)).build())
                    .build().toByteString());
        }
        return entries.build();
    }
    private static void startReply(Player player,Retcode result,List<Dispatch> started)throws IOException {
        var params=UnknownFieldSet.Field.newBuilder();started.forEach(d->params.addLengthDelimited(parameter(d).toByteString()));
        player.sendPacket(new ExpeditionPacket(21791,UnknownFieldSet.newBuilder().addField(10,integer(result.getNumber()))
                .addField(6,state(player)).addField(1,params.build()).build()));
    }
    public static void start(Player player,ExpeditionSystem system,byte[] payload)throws IOException {
        var request=UnknownFieldSet.parseFrom(payload);var selected=new ArrayList<Dispatch>();
        for(var bytes:request.getField(13).getLengthDelimitedList()) {
            var p=UnknownFieldSet.parseFrom(bytes);
            selected.add(new Dispatch(number(p,15),(int)number(p,4),(int)number(p,13)));
        }
        synchronized(player) {
            var guids=new HashSet<Long>();var usedPoints=new HashSet<Integer>();
            player.getExpeditionInfo().values().forEach(e->usedPoints.add(e.getExpId()));
            boolean valid=!selected.isEmpty() && selected.size()+player.getExpeditionInfo().size()<=player.getExpeditionLimit();
            var available=points(system);
            for(var d:selected) {
                var rewards=system.getExpeditionRewardDataList().get(d.point());
                valid &= d.guid()!=0 && guids.add(d.guid()) && !player.getExpeditionInfo().containsKey(d.guid())
                        && player.getAvatars().getAvatarByGuid(d.guid())!=null && usedPoints.add(d.point())
                        && available.contains(d.point()) && rewards!=null
                        && rewards.stream().anyMatch(r->r.getHourTime()==d.hours() && d.hours()>0
                            && r.getExpeditionRewardData()!=null && !r.getExpeditionRewardData().isEmpty());
            }
            if(!valid){startReply(player,Retcode.RET_FAIL,List.of());return;}
            int now=Utils.getCurrentSeconds();
            selected.forEach(d->player.addExpeditionInfo(d.guid(),d.point(),d.hours(),now));
            player.save();startReply(player,Retcode.RET_SUCC,selected);
        }
    }
    private static void claimReply(Player player,Retcode result,UnknownFieldSet.Field groups)throws IOException {
        player.sendPacket(new ExpeditionPacket(27470,UnknownFieldSet.newBuilder().addField(4,integer(result.getNumber()))
                .addField(15,state(player)).addField(1,groups).build()));
    }
    private static UnknownFieldSet.Field empty(){return UnknownFieldSet.Field.newBuilder().build();}
    public static void claim(Player player,ExpeditionSystem system,byte[] payload)throws IOException {
        var request=UnknownFieldSet.parseFrom(payload);long guid=number(request,10);
        // Both native request modes carry the selected GUID; the mode flag is not an ownership key.
        synchronized(player) {
            int now=Utils.getCurrentSeconds();var selected=new LinkedHashMap<Long,ExpeditionInfo>();
            for(var entry:player.getExpeditionInfo().entrySet()) {
                var e=entry.getValue();
                boolean finished=e.getHourTime()>0 && (long)e.getStartTime()+e.getHourTime()*3600L<=now;
                if(finished && entry.getKey()==guid)selected.put(entry.getKey(),e);
            }
            if(selected.isEmpty()){claimReply(player,Retcode.RET_FAIL,empty());return;}
            var groups=UnknownFieldSet.Field.newBuilder();var allItems=new ArrayList<GameItem>();
            for(var entry:selected.entrySet()) {
                var e=entry.getValue();var table=system.getExpeditionRewardDataList().get(e.getExpId());
                var reward=table==null?null:table.stream().filter(r->r.getHourTime()==e.getHourTime()).findFirst().orElse(null);
                if(reward==null){claimReply(player,Retcode.RET_SVR_ERROR,empty());return;}
                var items=reward.getRewards();
                if(items.isEmpty() || items.stream().anyMatch(i->i.getItemData()==null || i.getCount()<=0)) {
                    claimReply(player,Retcode.RET_SVR_ERROR,empty());return;
                }
                var outputs=UnknownFieldSet.Field.newBuilder();
                for(var item:items)outputs.addLengthDelimited(ByteString.copyFrom(Protocol48.outbound("ItemParam",item.toItemParam().toByteArray())));
                groups.addLengthDelimited(UnknownFieldSet.newBuilder().addField(6,outputs.build())
                        .addField(12,message(parameter(new Dispatch(entry.getKey(),e.getExpId(),e.getHourTime())))).build().toByteString());
                allItems.addAll(items);
            }
            synchronized(player.getInventory()) {
                if(!InventoryCapacity50.canReceive(player.getInventory(),allItems)) {
                    claimReply(player,Retcode.RET_ITEM_EXCEED_LIMIT,empty());return;
                }
                player.getInventory().addItems(allItems,ActionReason.ExpeditionReward);
                for(var entry:selected.entrySet()) {
                    player.removeExpeditionInfo(entry.getKey());
                    InvestigationProgress50.record(player,"TRIGGER_AVATAR_EXPEDITION",entry.getValue().getExpId(),1);
                }
                player.save();
            }
            claimReply(player,Retcode.RET_SUCC,groups.build());
        }
    }
}
