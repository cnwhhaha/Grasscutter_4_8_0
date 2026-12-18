package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.battlepass.BattlePassManager;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.managers.forging.ActiveForgeData;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.InvestigationTargetOuterClass.InvestigationTarget;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Original 4.8 descriptors, real resource conditions, and isolated inventory/packet boundaries. */
class RewardsHandbookV50ProtocolTest {
    static final Gson JSON=new Gson();
    static final Unsafe MEMORY;
    static final Descriptors.FileDescriptor NATIVE;
    static Map<Integer,InvestigationData> oldChapters;
    static Map<Integer,InvestigationTargetData> oldTargets;
    static Map<Integer,PlayerLevelData> oldLevels;
    static Map<Integer,RewardData> oldRewards;
    static Map<Integer,ItemData> oldItems;
    static Map<Integer,ForgeData> oldForge;
    static {
        try(var in=RewardsHandbookV50ProtocolTest.class.getResourceAsStream("/protocol48/forge-rank-handbook-v50-4.8.pb")) {
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(in),new Descriptors.FileDescriptor[0]);
            var f=Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);MEMORY=(Unsafe)f.get(null);
        }catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
    public static class TestPlayer extends Player {
        final List<BasePacket> packets=new ArrayList<>();
        final TestInventory inventory=new TestInventory(this);
        final BattlePassManager bp=new BattlePassManager(this) {
            @Override public void triggerMission(WatcherTriggerType type,int key,int count) {
                InvestigationProgress50.record(TestPlayer.this,type.name(),key,count);
            }
        };
        int saves;
        @Override public Inventory getInventory(){return inventory==null?super.getInventory():inventory;}
        @Override public BattlePassManager getBattlePassManager(){return bp;}
        @Override public void sendPacket(BasePacket p){packets.add(p);}
        @Override public void save(){saves++;}
    }
    public static class TestInventory extends Inventory {
        final Map<Integer,Integer> grants=new HashMap<>();
        TestInventory(Player player){super(player);}
        @Override public boolean addItem(GameItem item) {
            grants.merge(item.getItemId(),item.getCount(),Integer::sum);
            if(item.getItemType()!=ItemType.ITEM_VIRTUAL) {
                var old=getItemById(item.getItemId());
                if(old!=null&&item.getItemType()==ItemType.ITEM_MATERIAL)old.setCount(old.getCount()+item.getCount());
                else {item.setOwner(getPlayer());getItems().put(item.getGuid(),item);getInventoryTab(item.getItemType()).onAddItem(item);}
            }
            return true;
        }
        @Override public void addItems(Collection<GameItem> items,ActionReason reason){items.forEach(this::addItem);}
    }
    public static class TestSession extends GameSession {
        TestPlayer p;TestSession(){super(null);}
        @Override public Player getPlayer(){return p;}
        @Override public SessionState getState(){return SessionState.ACTIVE;}
        @Override public void send(BasePacket p){this.p.sendPacket(p);}
    }
    TestPlayer player;TestSession session;GameServerPacketHandler router;
    static JsonArray rows(String name)throws Exception {
        return JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput",name+".json"))).getAsJsonArray();
    }
    @BeforeAll static void load()throws Exception {
        // Match server startup order; loading Configuration first creates a static-init cycle.
        assertNotNull(emu.grasscutter.Grasscutter.getConfig());
        oldChapters=new HashMap<>(GameData.getInvestigationDataMap());oldTargets=new HashMap<>(GameData.getInvestigationTargetDataMap());
        oldLevels=new HashMap<>(GameData.getPlayerLevelDataMap());oldRewards=new HashMap<>(GameData.getRewardDataMap());
        oldItems=new HashMap<>(GameData.getItemDataMap());oldForge=new HashMap<>(GameData.getForgeDataMap());
        GameData.getInvestigationDataMap().clear();GameData.getInvestigationTargetDataMap().clear();
        for(var row:rows("InvestigationConfigData")){var d=JSON.fromJson(row,InvestigationData.class);GameData.getInvestigationDataMap().put(d.getId(),d);}
        for(var row:rows("InvestigationTargetConfigData")){var d=JSON.fromJson(row,InvestigationTargetData.class);GameData.getInvestigationTargetDataMap().put(d.getId(),d);}
        for(var row:rows("PlayerLevelExcelConfigData")){var d=JSON.fromJson(row,PlayerLevelData.class);GameData.getPlayerLevelDataMap().put(d.getId(),d);}
        for(var row:rows("RewardExcelConfigData")){var d=JSON.fromJson(row,RewardData.class);d.onLoad();GameData.getRewardDataMap().put(d.getId(),d);}
        for(var name:List.of("MaterialExcelConfigData","WeaponExcelConfigData","ReliquaryExcelConfigData"))
            for(var row:rows(name)){var d=JSON.fromJson(row,ItemData.class);GameData.getItemDataMap().put(d.getId(),d);}
        for(var row:rows("ForgeExcelConfigData")){var d=JSON.fromJson(row,ForgeData.class);GameData.getForgeDataMap().put(d.getId(),d);}
    }
    @AfterAll static void restore() {
        GameData.getInvestigationDataMap().clear();GameData.getInvestigationDataMap().putAll(oldChapters);
        GameData.getInvestigationTargetDataMap().clear();GameData.getInvestigationTargetDataMap().putAll(oldTargets);
        GameData.getPlayerLevelDataMap().clear();GameData.getPlayerLevelDataMap().putAll(oldLevels);
        GameData.getRewardDataMap().clear();GameData.getRewardDataMap().putAll(oldRewards);
        GameData.getItemDataMap().clear();GameData.getItemDataMap().putAll(oldItems);
        GameData.getForgeDataMap().clear();GameData.getForgeDataMap().putAll(oldForge);
    }
    static void set(Object o,Class<?> type,String name,Object value)throws Exception {
        var f=type.getDeclaredField(name);f.setAccessible(true);f.set(o,value);
    }
    @BeforeEach void setup()throws Exception {
        player=new TestPlayer();player.setUid(3333);player.setProperty(PlayerProperty.PROP_PLAYER_LEVEL,60,false);
        session=(TestSession)MEMORY.allocateInstance(TestSession.class);session.p=player;
        router=(GameServerPacketHandler)MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router,GameServerPacketHandler.class,"handlers",new Int2ObjectOpenHashMap<PacketHandler>());
        for(var type:List.of(HandlerForgeQueueManipulateAllReq.class,HandlerTakePlayerLevelRewardReq.class,
                HandlerTakeInvestigationTargetRewardReq.class,HandlerTakeInvestigationRewardReq.class))router.registerPacketHandler(type);
    }
    static Object field(Message m,int tag){return m.getField(m.getDescriptorForType().findFieldByNumber(tag));}
    void request(int opcode,String raw,int tag,int value) {
        var d=NATIVE.findMessageTypeByName(raw);var b=DynamicMessage.newBuilder(d);
        if(tag!=0)b.setField(d.findFieldByNumber(tag),value);
        router.handle(session,opcode,new byte[0],b.build().toByteArray());
    }
    Message reply(Class<?> type,int opcode,String raw)throws Exception {
        var p=player.packets.stream().filter(type::isInstance).reduce((a,b)->b).orElseThrow();
        var wire=Protocol48.outbound(p);assertNotNull(wire);assertEquals(opcode,wire.getOpcode());
        var result=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw),wire.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());return result;
    }
    InvestigationTarget target(int id) {
        return InvestigationProgress50.snapshot(player).getInvestigationTargetListList().stream().filter(t->t.getQuestId()==id).findFirst().orElseThrow();
    }
    static GameItem item(int id,int level,int promote) {
        var item=new GameItem();item.setItemId(id);item.setCount(1);item.setItemData(GameData.getItemDataMap().get(id));
        item.setLevel(level);item.setPromoteLevel(promote);return item;
    }
    void forge(int id,int count,int elapsed) {
        var data=GameData.getForgeDataMap().get(id);assertNotNull(data);
        var q=new ActiveForgeData();q.setForgeId(id);q.setCount(count);q.setForgeTime(600);
        q.setStartTime(Utils.getCurrentSeconds()-elapsed);q.setAvatarId(10000016);player.getActiveForges().add(q);
    }
    @Test void emptyNativeForgeAllRequestClaimsEveryFinishedQueueAndKeepsTheOthers()throws Exception {
        int id=GameData.getForgeDataMap().values().stream().filter(d->d.getResultItemId()==104011&&d.getForgeTime()>0).findFirst().orElseThrow().getId();
        var d=GameData.getForgeDataMap().get(id);int time=600;
        forge(id,2,time*2+1);forge(id,3,time+1);forge(id,1,0);forge(id,1,time+1);
        request(22644,"MBOEMDDLKHO",0,0);
        var rsp=reply(PacketForgeQueueManipulateAllRsp.class,23197,"JODACPIDDCI");assertEquals(0,field(rsp,7));
        int sum=0;for(var obj:(List<?>)field(rsp,3)) {
            var output=(Message)obj;assertEquals(104011,field(output,2));sum+=(Integer)field(output,1);
        }
        assertEquals(4*d.getResultItemCount(),sum);assertEquals(sum,player.inventory.grants.get(104011));
        assertEquals(2,player.getActiveForges().size());assertEquals(2,player.getActiveForges().get(0).getCount());
        assertTrue(player.packets.stream().noneMatch(PacketForgeQueueManipulateRsp.class::isInstance));
        request(22644,"MBOEMDDLKHO",0,0);assertEquals(sum,player.inventory.grants.get(104011));
        assertEquals(Retcode.RET_FAIL.getNumber(),field(reply(PacketForgeQueueManipulateAllRsp.class,23197,"JODACPIDDCI"),7));
    }
    @Test void forgeAllFullBagDoesNotConsumeAnyQueue()throws Exception {
        int id=GameData.getForgeDataMap().values().stream().filter(d->d.getResultItemId()==104011&&d.getForgeTime()>0).findFirst().orElseThrow().getId();
        forge(id,1,100000);forge(id,1,100000);player.inventory.createInventoryTab(ItemType.ITEM_MATERIAL,new MaterialInventoryTab(0));
        request(22644,"MBOEMDDLKHO",0,0);
        assertEquals(Retcode.RET_ITEM_EXCEED_LIMIT.getNumber(),field(reply(PacketForgeQueueManipulateAllRsp.class,23197,"JODACPIDDCI"),7));
        assertEquals(2,player.getActiveForges().size());assertEquals(0,player.saves);assertTrue(player.inventory.grants.isEmpty());
    }
    @Test void nativeRankClaimIncludesRewardIdAndCannotBeClaimedTwice()throws Exception {
        request(20384,"CPCIAFBIKJD",10,20);
        var rsp=reply(PacketTakePlayerLevelRewardRsp.class,22954,"NNJPOOJLBHE");
        assertEquals(0,field(rsp,5));assertEquals(20,field(rsp,11));
        assertEquals(GameData.getPlayerLevelDataMap().get(20).getRewardId(),field(rsp,7));
        assertTrue(player.getRewardedLevels().contains(20));
        var update=reply(PacketPlayerLevelRewardUpdateNotify.class,4113,"MKNJFIJBGBE");assertEquals(List.of(20),field(update,8));
        var before=new HashMap<>(player.inventory.grants);request(20384,"CPCIAFBIKJD",10,20);
        assertNotEquals(0,field(reply(PacketTakePlayerLevelRewardRsp.class,22954,"NNJPOOJLBHE"),5));assertEquals(before,player.inventory.grants);
    }
    @ParameterizedTest @ValueSource(ints={0,-1,61,1000000})
    void invalidRankCannotGiveItems(int level)throws Exception {
        request(20384,"CPCIAFBIKJD",10,level);assertNotEquals(0,field(reply(PacketTakePlayerLevelRewardRsp.class,22954,"NNJPOOJLBHE"),5));
        assertTrue(player.inventory.grants.isEmpty());assertTrue(player.getRewardedLevels().isEmpty());
    }
    @Test void underRankAndFullBagCanRetryWithoutLosingTheReward()throws Exception {
        player.setProperty(PlayerProperty.PROP_PLAYER_LEVEL,19,false);request(20384,"CPCIAFBIKJD",10,20);
        assertNotEquals(0,field(reply(PacketTakePlayerLevelRewardRsp.class,22954,"NNJPOOJLBHE"),5));
        player.setProperty(PlayerProperty.PROP_PLAYER_LEVEL,20,false);
        player.inventory.createInventoryTab(ItemType.ITEM_MATERIAL,new MaterialInventoryTab(0));request(20384,"CPCIAFBIKJD",10,20);
        assertEquals(Retcode.RET_ITEM_EXCEED_LIMIT.getNumber(),field(reply(PacketTakePlayerLevelRewardRsp.class,22954,"NNJPOOJLBHE"),5));
        assertFalse(player.getRewardedLevels().contains(20));assertTrue(player.inventory.grants.isEmpty());
        player.inventory.createInventoryTab(ItemType.ITEM_MATERIAL,new MaterialInventoryTab(2000));request(20384,"CPCIAFBIKJD",10,20);
        assertEquals(0,field(reply(PacketTakePlayerLevelRewardRsp.class,22954,"NNJPOOJLBHE"),5));
    }
    @Test void currentWeaponAndAvatarProgressPersistsAfterEquipmentIsRemoved()throws Exception {
        var weapon=item(11101,80,5);player.inventory.getItems().put(1,weapon);
        var avatar=new Avatar();avatar.setLevel(80);avatar.setPromoteLevel(5);player.getAvatars().getAvatars().put(10000016,avatar);
        var config=InvestigationProgress50.targets().stream().filter(t->"TRIGGER_WEAPON_UPGRADE".equals(t.getTriggerConfig().getTriggerType())).findFirst().orElseThrow();
        assertEquals(2,target(config.getId()).getStateValue());int saves=player.saves;assertTrue(saves>0);
        player.inventory.getItems().clear();assertEquals(2,target(config.getId()).getStateValue());assertEquals(saves,player.saves);
    }
    @Test void exactRelicRankAndTwoSimultaneousSetsAreEvaluatedCorrectly()throws Exception {
        int five=GameData.getItemDataMap().values().stream().filter(d->d.getItemType()==ItemType.ITEM_RELIQUARY&&d.getRankLevel()==5&&d.getSetId()>0).findFirst().orElseThrow().getId();
        int four=GameData.getItemDataMap().values().stream().filter(d->d.getItemType()==ItemType.ITEM_RELIQUARY&&d.getRankLevel()==4&&d.getSetId()>0).findFirst().orElseThrow().getId();
        var a=new Avatar();var b=new Avatar();player.getAvatars().getAvatars().put(1,a);player.getAvatars().getAvatars().put(2,b);
        for(int i=0;i<4;i++){var r=item(five,9,0);a.getEquips().put(i,r);player.inventory.getItems().put(i+1,r);}
        assertEquals(1,target(60083).getProgress());assertEquals(0,target(62037).getProgress());
        for(int i=0;i<4;i++){var r=item(four,9,0);b.getEquips().put(i,r);player.inventory.getItems().put(i+5,r);}
        assertEquals(4,target(62037).getProgress());assertEquals(2,target(60070).getProgress());assertEquals(1,target(60083).getProgress());
        b.getEquips().clear();for(int i=0;i<4;i++)b.getEquips().put(i,item(five,9,0));assertEquals(2,target(60083).getProgress());
    }
    @Test void countersUseActualEventsAndNeverInferCookingOrForgingFromOwnedItems() {
        var forgeTarget=InvestigationProgress50.targets().stream().filter(t->"TRIGGER_DO_FORGE".equals(t.getTriggerConfig().getTriggerType())).findFirst().orElseThrow();
        player.inventory.getItems().put(1,new GameItem(104011,100));assertEquals(0,target(forgeTarget.getId()).getProgress());
        InvestigationProgress50.record(player,"TRIGGER_DO_FORGE",0,1);assertEquals(1,target(forgeTarget.getId()).getProgress());
        InvestigationProgress50.record(player,"TRIGGER_OPEN_BLOSSOM_CHEST",99999,20);assertEquals(0,target(60023).getProgress());
        InvestigationProgress50.record(player,"TRIGGER_OPEN_BLOSSOM_CHEST",1,20);assertEquals(3,target(60023).getProgress());
        InvestigationProgress50.record(player,"TRIGGER_DO_FORGE",0,-1);assertEquals(1,target(forgeTarget.getId()).getProgress());
    }
    @Test void completedTargetsAndChapterClaimThroughNativeRequestsOnlyOnce()throws Exception {
        int chapter=10001;
        var objectives=InvestigationProgress50.targets().stream().filter(t->t.getInvestigationId()==chapter).toList();assertFalse(objectives.isEmpty());
        for(var t:objectives)player.getPlayerProgress().getInvestigationProgress().put(t.getId(),t.getProgress());
        int id=objectives.get(0).getId();request(27072,"JBHEJGCAGND",13,id);
        assertEquals(0,field(reply(PacketTakeInvestigationTargetRewardRsp.class,8479,"NDOLEILPBLL"),4));assertEquals(3,target(id).getStateValue());
        var targetUpdate=player.packets.stream().filter(PacketPlayerInvestigationTargetNotify.class::isInstance)
                .reduce((a,b)->b).orElseThrow();
        var targets=emu.grasscutter.net.proto.PlayerInvestigationTargetNotifyOuterClass.PlayerInvestigationTargetNotify.parseFrom(targetUpdate.getData());
        assertEquals(3,targets.getInvestigationTargetListList().stream().filter(t->t.getQuestId()==id).findFirst().orElseThrow().getStateValue());
        assertEquals(25503,Protocol48.outbound(targetUpdate).getOpcode());
        assertTrue(player.packets.stream().noneMatch(PacketPlayerInvestigationAllInfoNotify.class::isInstance));
        var before=new HashMap<>(player.inventory.grants);request(27072,"JBHEJGCAGND",13,id);
        assertNotEquals(0,field(reply(PacketTakeInvestigationTargetRewardRsp.class,8479,"NDOLEILPBLL"),4));assertEquals(before,player.inventory.grants);
        request(3307,"BBHEOPHOCCN",8,chapter);
        assertEquals(0,field(reply(PacketTakeInvestigationRewardRsp.class,7610,"EGAANBHOEFF"),10));
        assertTrue(player.getPlayerProgress().getInvestigationChapterRewards().contains(chapter));
        var chapterUpdate=player.packets.stream().filter(PacketPlayerInvestigationNotify.class::isInstance)
                .reduce((a,b)->b).orElseThrow();
        var chapters=emu.grasscutter.net.proto.PlayerInvestigationNotifyOuterClass.PlayerInvestigationNotify.parseFrom(chapterUpdate.getData());
        assertEquals(3,chapters.getInvestigationListList().stream().filter(c->c.getId()==chapter).findFirst().orElseThrow().getStateValue());
        assertEquals(22715,Protocol48.outbound(chapterUpdate).getOpcode());
        before=new HashMap<>(player.inventory.grants);request(3307,"BBHEOPHOCCN",8,chapter);
        assertNotEquals(0,field(reply(PacketTakeInvestigationRewardRsp.class,7610,"EGAANBHOEFF"),10));assertEquals(before,player.inventory.grants);
    }
    @Test void incompleteAndRankLockedHandbookRewardsDoNotGrantAnything()throws Exception {
        request(27072,"JBHEJGCAGND",13,60001);assertNotEquals(0,field(reply(PacketTakeInvestigationTargetRewardRsp.class,8479,"NDOLEILPBLL"),4));
        var t=InvestigationProgress50.targets().stream().filter(x->x.getInvestigationId()==30004).findFirst().orElseThrow();
        player.getPlayerProgress().getInvestigationProgress().put(t.getId(),t.getProgress());player.setProperty(PlayerProperty.PROP_PLAYER_LEVEL,1,false);
        request(27072,"JBHEJGCAGND",13,t.getId());assertNotEquals(0,field(reply(PacketTakeInvestigationTargetRewardRsp.class,8479,"NDOLEILPBLL"),4));
        assertTrue(player.inventory.grants.isEmpty());
    }
    @Test void oldSaveCollectionsInitializeAndPersistWithoutInventingProgress() {
        var codec=new GsonBuilder().setExclusionStrategies(new ExclusionStrategy() {
            @Override public boolean shouldSkipField(FieldAttributes f){return f.getAnnotation(dev.morphia.annotations.Transient.class)!=null;}
            @Override public boolean shouldSkipClass(Class<?> type){return false;}
        }).create();
        var old=codec.fromJson("{}",PlayerProgress.class);assertTrue(old.getInvestigationProgress().isEmpty());
        old.getInvestigationProgress().put(60023,3);old.getInvestigationTargetRewards().add(60023);old.getInvestigationChapterRewards().add(10001);
        old.getInvestigationWorldEvents().add("chest:3:1:2");
        var restored=codec.fromJson(codec.toJson(old),PlayerProgress.class);
        assertEquals(old.getInvestigationProgress(),restored.getInvestigationProgress());assertEquals(old.getInvestigationTargetRewards(),restored.getInvestigationTargetRewards());
        assertEquals(old.getInvestigationChapterRewards(),restored.getInvestigationChapterRewards());assertEquals(old.getInvestigationWorldEvents(),restored.getInvestigationWorldEvents());
    }
    @Test void combinedDuplicateStacksCannotOverflowAndLoseForgeOutputs() {
        var data=GameData.getItemDataMap().get(104011);int cap=data.getInventoryStackLimit();assertTrue(cap>0);
        assertFalse(InventoryCapacity50.canReceive(player.inventory,List.of(new GameItem(104011,cap),new GameItem(104011,1))));
        assertTrue(InventoryCapacity50.canReceive(player.inventory,List.of(new GameItem(104011,cap-1),new GameItem(104011,1))));
    }
    @Test void savedProgressAndClaimFlagsSurviveTheActualBsonMapper() {
        try(var client=com.mongodb.client.MongoClients.create("mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100")) {
            var mapper=dev.morphia.Morphia.createDatastore(client,"handbook_v50_codec_test",
                    dev.morphia.mapping.MapperOptions.builder().storeEmpties(true).storeNulls(false).build()).getMapper();
            mapper.map(PlayerProgress.class);
            var progress=player.getPlayerProgress();progress.getInvestigationProgress().put(60023,3);
              progress.setDailyTaskCitiesUnlocked(true);progress.setDailyTaskFilterCity(5);
            progress.getInvestigationTargetRewards().add(60023);progress.getInvestigationChapterRewards().add(10001);
            progress.getInvestigationWorldEvents().add("gate:3:133001328:328001");
            var restored=mapper.fromDocument(PlayerProgress.class,mapper.toDocument(progress));
              assertTrue(restored.isDailyTaskCitiesUnlocked());assertEquals(5,restored.getDailyTaskFilterCity());
            assertEquals(progress.getInvestigationProgress(),restored.getInvestigationProgress());
            assertEquals(progress.getInvestigationTargetRewards(),restored.getInvestigationTargetRewards());
            assertEquals(progress.getInvestigationChapterRewards(),restored.getInvestigationChapterRewards());
            assertEquals(progress.getInvestigationWorldEvents(),restored.getInvestigationWorldEvents());
        }
    }
    @Test void liveRefreshOnlyPublishesChangedProgress()throws Exception {
        player.getProgressManager().sendInvestigationInfo();player.packets.clear();
        set(player.getProgressManager(),PlayerProgressManager.class,"nextInvestigationRefresh",0L);
        player.getProgressManager().refreshInvestigation();assertTrue(player.packets.isEmpty());
        InvestigationProgress50.record(player,"TRIGGER_DO_COOK",0,1);
        set(player.getProgressManager(),PlayerProgressManager.class,"nextInvestigationRefresh",0L);
        player.getProgressManager().refreshInvestigation();
        assertEquals(1,player.packets.stream().filter(PacketPlayerInvestigationTargetNotify.class::isInstance).count());
        assertEquals(1,player.packets.stream().filter(PacketPlayerInvestigationNotify.class::isInstance).count());
        assertTrue(player.packets.stream().noneMatch(PacketPlayerInvestigationAllInfoNotify.class::isInstance));
    }
    @Test void anActiveUnfinishedExpeditionDoesNotCountAsCompleted() {
        player.addExpeditionInfo(1L,1,20,Utils.getCurrentSeconds());assertEquals(0,target(60024).getProgress());
        InvestigationProgress50.record(player,"TRIGGER_AVATAR_EXPEDITION",1,1);assertEquals(2,target(60024).getStateValue());
    }
}
