package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.RewardsHandbookV50ProtocolTest.set;
import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.command.commands.UnlockAllCommand;
import emu.grasscutter.data.*;
import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.managers.cooking.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.game.world.Scene;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;
import emu.grasscutter.net.proto.TakeCompoundOutputRspOuterClass.TakeCompoundOutputRsp;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;

/** Wire fixtures are copied from raw 4.8 descriptors, independently of the bridge. */
class UiStateV52ProtocolTest {
    static final Gson JSON=new Gson();
    static final Descriptors.FileDescriptor NATIVE;
    static final List<Runnable> restore=new ArrayList<>();
    static {
        try(var in=UiStateV52ProtocolTest.class.getResourceAsStream("/protocol48/ui-state-v52-4.8.pb")) {
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(in),
                    new Descriptors.FileDescriptor[0]);
        } catch(Exception e) {throw new ExceptionInInitializerError(e);}
    }
    static <T extends GameResource> void load(String file,Map<Integer,T> map,Class<T> type)throws Exception {
        var before=new HashMap<>(map);restore.add(()->{map.clear();map.putAll(before);});map.clear();
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput",file+".json"))).getAsJsonArray()) {
            T data=JSON.fromJson(row,type);map.put(data.getId(),data);
        }
    }
    @BeforeAll static void data()throws Exception {
        assertNotNull(emu.grasscutter.Grasscutter.getConfig());
        load("MaterialExcelConfigData",GameData.getItemDataMap(),ItemData.class);
        load("CookRecipeExcelConfigData",GameData.getCookRecipeDataMap(),CookRecipeData.class);
        load("CompoundExcelConfigData",GameData.getCompoundDataMap(),CompoundData.class);
        load("CityConfigData",GameData.getCityDataMap(),CityData.class);
        var states=new ArrayList<>(GameData.getOpenStateList());
        restore.add(()->{GameData.getOpenStateList().clear();GameData.getOpenStateList().addAll(states);});
        GameData.getOpenStateList().clear();
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/OpenStateConfigData.json"))).getAsJsonArray())
            GameData.getOpenStateList().add(JSON.fromJson(row,OpenStateData.class));
        CookingManager.initialize();CookingCompoundManager.initialize();
    }
    @AfterAll static void cleanup(){restore.forEach(Runnable::run);CookingManager.initialize();CookingCompoundManager.initialize();}
    static class TestInventory extends RewardsHandbookV50ProtocolTest.TestInventory {
        boolean funds=true;int payments;
        TestInventory(Player p){super(p);}
        @Override public boolean payItems(Iterable<ItemParamData> items,int count,ActionReason reason) {
            payments++;return funds && count>0;
        }
    }
    static class TestPlayer extends RewardsHandbookV50ProtocolTest.TestPlayer {
        final TestInventory inv=new TestInventory(this);
        @Override public Inventory getInventory(){return inv==null?super.getInventory():inv;}
    }
    TestPlayer player;RewardsHandbookV50ProtocolTest.TestSession session;GameServerPacketHandler router;
    @BeforeEach void setup()throws Exception {
        player=new TestPlayer();player.setUid(3333);set(player,Player.class,"nickname","V52 Test");
        session=(RewardsHandbookV50ProtocolTest.TestSession)RewardsHandbookV50ProtocolTest.MEMORY
                .allocateInstance(RewardsHandbookV50ProtocolTest.TestSession.class);session.p=player;
        router=(GameServerPacketHandler)RewardsHandbookV50ProtocolTest.MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router,GameServerPacketHandler.class,"handlers",new Int2ObjectOpenHashMap<PacketHandler>());
        for(var type:List.of(HandlerPlayerCookReq.class,HandlerPlayerCookArgsReq.class,HandlerGetCompoundDataReq.class,
                HandlerPlayerCompoundMaterialReq.class,HandlerTakeCompoundOutputReq.class,HandlerDailyTaskFilterCityReq.class))
            router.registerPacketHandler(type);
    }
    static Object field(Message m,int tag){return m.getField(m.getDescriptorForType().findFieldByNumber(tag));}
    void request(int opcode,String raw,int... pairs) {
        var d=NATIVE.findMessageTypeByName(raw);var b=DynamicMessage.newBuilder(d);
        for(int i=0;i<pairs.length;i+=2)b.setField(d.findFieldByNumber(pairs[i]),pairs[i+1]);
        router.handle(session,opcode,new byte[0],b.build().toByteArray());
    }
    Message reply(Class<?> type,int opcode,String raw)throws Exception {
        var packet=player.packets.stream().filter(type::isInstance).reduce((a,b)->b).orElseThrow();
        var wire=Protocol48.outbound(packet);assertNotNull(wire);assertEquals(opcode,wire.getOpcode());
        var result=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw),wire.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());return result;
    }
    @Test void loginRecipesContainRealIdsAndExistingProficiency()throws Exception {
        player.getUnlockedRecipies().put(1001,2);player.getCookingManager().sendCookDataNotify();
        var data=reply(PacketCookDataNotify.class,7937,"EGDIBOLPIEL");
        var recipes=(List<?>)field(data,2);assertTrue(recipes.size()>3);
        Message first=(Message)recipes.stream().filter(x->field((Message)x,11).equals(1001)).findFirst().orElseThrow();
        assertEquals(2,field(first,5));assertTrue(recipes.stream().allMatch(x->(Integer)field((Message)x,11)>0));
    }
    @Test void nativeCookRequestProducesTheRecipeResultAndUpdatesProficiency()throws Exception {
        request(28587,"DCCIKDKBHLP",13,1001,6,3,11,1,10,0);
        var rsp=reply(PacketPlayerCookRsp.class,3852,"JDJFABLGEJF");
        assertEquals(0,field(rsp,3));assertEquals(1,field(rsp,1));assertEquals(3,field(rsp,14));
        assertEquals(1001,field((Message)field(rsp,6),11));
        assertEquals(1,player.getUnlockedRecipies().get(1001));
        assertEquals(1,player.inv.grants.get(108013));assertEquals(1,player.inv.payments);
    }
    @Test void cookingPaymentFailureDoesNotGrantFoodOrProficiency()throws Exception {
        player.inv.funds=false;request(28587,"DCCIKDKBHLP",13,1001,6,3,11,1);
        assertNotEquals(0,field(reply(PacketPlayerCookRsp.class,3852,"JDJFABLGEJF"),3));
        assertTrue(player.inv.grants.isEmpty());assertTrue(player.getUnlockedRecipies().isEmpty());
    }
    @Test void invalidOrLockedCookingCannotConsumeMaterials()throws Exception {
        int locked=GameData.getCookRecipeDataMap().values().stream().filter(x->!x.isDefaultUnlocked()).findFirst().orElseThrow().getId();
        for(int[] args:List.of(new int[]{1001,0,3},new int[]{1001,-1,3},new int[]{1001,1,4},new int[]{locked,1,3}))
            request(28587,"DCCIKDKBHLP",13,args[0],11,args[1],6,args[2]);
        assertEquals(0,player.inv.payments);assertTrue(player.inv.grants.isEmpty());
    }
    @Test void nativeCookingArgumentsReturnANeutralQteMultiplier()throws Exception {
        request(22334,"LNIMEJIIDCE",3,1001,14,0);
        var rsp=reply(PacketPlayerCookArgsRsp.class,29778,"BODLFOBNDBA");assertEquals(0,field(rsp,14));assertEquals(1.0f,field(rsp,12));
    }
    @Test void emptyNativeCompoundQueryReturnsUnlockedOptionsAndRealQueueFields()throws Exception {
        int now=Utils.getCurrentSeconds();player.getActiveCookCompounds().put(1001,new ActiveCookCompoundData(1001,60,5,now-125));
        request(1784,"BHDKMPIBPBC");var rsp=reply(PacketGetCompoundDataRsp.class,26048,"OKCMENLIHPJ");
        assertTrue(((List<?>)field(rsp,15)).contains(1001));var queue=(Message)((List<?>)field(rsp,2)).get(0);
        assertEquals(1001,field(queue,9));assertEquals(2,field(queue,10));assertEquals(3,field(queue,5));
        assertTrue((Integer)field(queue,12)>now);
    }
    @Test void nativeCompoundMaterialRequestStartsAQueue()throws Exception {
        request(1196,"IKPBACNIDDH",9,1001,6,3);
        var rsp=reply(PacketPlayerCompoundMaterialRsp.class,25685,"AOFELBIBEFP");assertEquals(0,field(rsp,15));
        assertEquals(1001,field((Message)field(rsp,10),9));assertEquals(3,player.getActiveCookCompounds().get(1001).getTotalCount());
    }
    @Test void invalidProcessingDoesNotChargeOrCreateQueues()throws Exception {
        request(1196,"IKPBACNIDDH",9,1001,6,0);request(1196,"IKPBACNIDDH",9,1001,6,100);
        request(1196,"IKPBACNIDDH",9,999999,6,1);
        assertEquals(0,player.inv.payments);assertTrue(player.getActiveCookCompounds().isEmpty());
    }
    @Test void singleCompoundClaimReturnsOnlyNewOutputsAndCannotRepeat()throws Exception {
        int now=Utils.getCurrentSeconds();player.inv.addItem(new GameItem(110001,70));
        player.getActiveCookCompounds().put(1001,new ActiveCookCompoundData(1001,60,5,now-125));
        player.getActiveCookCompounds().put(1003,new ActiveCookCompoundData(1003,300,1,now-400));
        request(24510,"EMOKBMIBJDN",11,1001);
        var raw=reply(PacketTakeCompoundOutputRsp.class,20907,"BDLMFHOKHEC");assertEquals(0,field(raw,5));
        var packet=player.packets.stream().filter(PacketTakeCompoundOutputRsp.class::isInstance).reduce((a,b)->b).orElseThrow();
        var rsp=TakeCompoundOutputRsp.parseFrom(packet.getData());assertEquals(2,rsp.getItemList(0).getCount());
        assertEquals(72,player.inv.grants.get(110001));assertEquals(3,player.getActiveCookCompounds().get(1001).getTotalCount());
        assertTrue(player.getActiveCookCompounds().containsKey(1003));
        request(24510,"EMOKBMIBJDN",11,1001);assertEquals(72,player.inv.grants.get(110001));
        assertNotEquals(0,field(reply(PacketTakeCompoundOutputRsp.class,20907,"BDLMFHOKHEC"),5));
    }
    @Test void processingFullBagLeavesFinishedQueueUntouched()throws Exception {
        player.inv.createInventoryTab(ItemType.ITEM_MATERIAL,new MaterialInventoryTab(0));
        player.getActiveCookCompounds().put(1001,new ActiveCookCompoundData(1001,60,1,Utils.getCurrentSeconds()-65));
        request(24510,"EMOKBMIBJDN",11,1001);
        assertNotEquals(0,field(reply(PacketTakeCompoundOutputRsp.class,20907,"BDLMFHOKHEC"),5));
        assertEquals(1,player.getActiveCookCompounds().get(1001).getTotalCount());assertTrue(player.inv.grants.isEmpty());
    }
    @Test void unlockAllPublishesOnlyTheFiveSupportedCommissionRegions()throws Exception {
        new UnlockAllCommand().execute(null,player,List.of());
        assertTrue(player.getPlayerProgress().isDailyTaskCitiesUnlocked());
        assertEquals(List.of(1,2,3,4,5),field(reply(PacketDailyTaskUnlockedCitiesNotify.class,529,"IEKHOKIAKOP"),15));
        player.packets.clear();DailyTaskUnlock52.send(player);
        assertEquals(List.of(1,2,3,4,5),field(reply(PacketDailyTaskUnlockedCitiesNotify.class,529,"IEKHOKIAKOP"),15));
    }
    @Test void commissionRegionSelectionPersistsAndRejectsUnsupportedCities()throws Exception {
        request(24769,"JKIPHOGECBM",6,2);assertNotEquals(0,field(reply(PacketDailyTaskFilterCityRsp.class,3931,"JBLEEKEGIJF"),8));
        player.getPlayerProgress().setDailyTaskCitiesUnlocked(true);
        request(24769,"JKIPHOGECBM",6,5);assertEquals(5,player.getPlayerProgress().getDailyTaskFilterCity());
        request(24769,"JKIPHOGECBM",6,6);assertNotEquals(0,field(reply(PacketDailyTaskFilterCityRsp.class,3931,"JBLEEKEGIJF"),8));
        assertEquals(5,player.getPlayerProgress().getDailyTaskFilterCity());
        var codec=new GsonBuilder().setExclusionStrategies(new ExclusionStrategy() {
            @Override public boolean shouldSkipField(FieldAttributes f) {
                return f.getAnnotation(dev.morphia.annotations.Transient.class)!=null;
            }
            @Override public boolean shouldSkipClass(Class<?> type){return false;}
        }).create();
        var old=codec.fromJson("{}",PlayerProgress.class);assertFalse(old.isDailyTaskCitiesUnlocked());
        var data=codec.fromJson(codec.toJson(player.getPlayerProgress()),PlayerProgress.class);
        assertTrue(data.isDailyTaskCitiesUnlocked());assertEquals(5,data.getDailyTaskFilterCity());
        request(24769,"JKIPHOGECBM",6,0);assertEquals(0,player.getPlayerProgress().getDailyTaskFilterCity());
    }
    static class TestScene extends Scene {
        int kills,removed;VisionType reason;
        TestScene(){super(null,null);}
        @Override public void killEntity(GameEntity e){kills++;}
        @Override public void removeEntity(GameEntity e,VisionType r){removed++;reason=r;}
    }
    static class TestGadget extends EntityGadget {
        TestScene scene;GadgetContent content;int deaths;
        TestGadget(){super(null,0,new Position());}
        @Override public Scene getScene(){return scene;}
        @Override public GadgetContent getContent(){return content;}
        @Override public void onDeath(int attacker){deaths++;}
    }
    @Test void oculusUsesPickupRemovalWithoutLifeDeadAndKeepsPersistenceCallback()throws Exception {
        var g=(TestGadget)RewardsHandbookV50ProtocolTest.MEMORY.allocateInstance(TestGadget.class);
        g.scene=(TestScene)RewardsHandbookV50ProtocolTest.MEMORY.allocateInstance(TestScene.class);
        set(g,EntityGadget.class,"interactEnabled",true);
        set(g,GameEntity.class,"id",0x04000001);
        g.content=new GadgetContent(g) {
            @Override public int getItemId(){return 107001;}
            @Override public boolean onInteract(Player p,GadgetInteractReq r){return true;}
            @Override public void onBuildProto(SceneGadgetInfo.Builder b){}
        };
        g.onInteract(player,GadgetInteractReq.getDefaultInstance());
        assertEquals(0,g.scene.kills);assertEquals(1,g.scene.removed);assertEquals(VisionType.VISION_TYPE_PICKUP,g.scene.reason);assertEquals(1,g.deaths);
        var wire=Protocol48.outbound(new PacketSceneEntityDisappearNotify(g,g.scene.reason));
        assertEquals(8439,wire.getOpcode());
        var nativePacket=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("FKHEBPGKCOH"),wire.getData());
        assertEquals(13,((Descriptors.EnumValueDescriptor)field(nativePacket,11)).getNumber());
        assertEquals(List.of(0x04000001),field(nativePacket,6));
    }
}
