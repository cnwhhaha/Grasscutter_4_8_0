package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.GadgetData;
import emu.grasscutter.data.binout.config.ConfigEntityGadget;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.player.TeamManager;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.managers.stamina.StaminaManager;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.CreateVehicleReqOuterClass.CreateVehicleReq;
import emu.grasscutter.net.proto.VehicleMemberOuterClass.VehicleMember;
import emu.grasscutter.net.proto.VehicleInteractTypeOuterClass.VehicleInteractType;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerCreateVehicleReq;
import emu.grasscutter.server.packet.recv.HandlerVehicleInteractReq;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.*;

class WaveriderProtocolTest {
    static final String SCHEMA = "waverider-4.8.pb";
    static final int BOAT = 45001001;
    public static class TestPlayer extends Player {
        TestScene scene;
        @Override public Scene getScene() { return scene; }
        @Override public int getSceneId() { return 3; }
        @Override public int getPeerId() { return 1; }
    }
    public static class TestScene extends Scene {
        World world; Int2ObjectMap<GameEntity> entities; List<BasePacket> sent;
        TestScene() { super(null, null); }
        @Override public World getWorld() { return world; }
        @Override public Int2ObjectMap<GameEntity> getEntities() { return entities; }
        @Override public GameEntity getEntityById(int id) { return entities.get(id); }
        @Override public void broadcastPacket(BasePacket packet) { sent.add(packet); }
        @Override public void killEntity(GameEntity entity, int killer) { entities.remove(entity.getId()); }
    }
    public static class TestSession extends GameSession {
        TestPlayer player; List<BasePacket> sent;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { sent.add(packet); }
    }
    TestPlayer player; TestScene scene; TestSession session; GameServerPacketHandler router;
    Map<Integer,GadgetData> prior;
    ConfigEntityGadget priorSkiffConfig;
    @BeforeEach void setup() throws Exception {
        prior = new HashMap<>(GameData.getGadgetDataMap());
        GameData.getGadgetDataMap().put(BOAT, new Gson().fromJson(
                "{\"id\":45001001,\"type\":\"Vehicle\",\"jsonName\":\"test-skiff\"}", GadgetData.class));
        priorSkiffConfig = GameData.getGadgetConfigData().get("test-skiff");
        GameData.getGadgetConfigData().put("test-skiff",new Gson().fromJson(
                "{\"vehicle\":{\"vehicleType\":\"Skiff\",\"maxSeatCount\":1}}",ConfigEntityGadget.class));
        player = allocate(TestPlayer.class); player.setUid(3333);
        scene = allocate(TestScene.class); scene.world = allocate(World.class);
        scene.entities = new Int2ObjectOpenHashMap<>(); scene.sent = new ArrayList<>(); player.scene = scene;
        session = allocate(TestSession.class); session.player = player; session.sent = new ArrayList<>();
        router = allocate(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerCreateVehicleReq.class);
        router.registerPacketHandler(HandlerVehicleInteractReq.class);
    }
    @AfterEach void restore() {
        GameData.getGadgetDataMap().clear(); GameData.getGadgetDataMap().putAll(prior);
        if (priorSkiffConfig == null) GameData.getGadgetConfigData().remove("test-skiff");
        else GameData.getGadgetConfigData().put("test-skiff",priorSkiffConfig);
    }
    Message vector(float x, float y, float z) throws Exception {
        var v = message(SCHEMA, "BNLPFBMPCMG");
        v.setField(v.getDescriptorForType().findFieldByNumber(1), x);
        v.setField(v.getDescriptorForType().findFieldByNumber(2), y);
        v.setField(v.getDescriptorForType().findFieldByNumber(3), z); return v.build();
    }
    Message request(int gadget, int anchor, float x) throws Exception {
        var r = message(SCHEMA, "LBIDCMLHNJF", 1, gadget, 12, anchor);
        r.setField(r.getDescriptorForType().findFieldByNumber(15), vector(x, 439.8f, 4696.3f));
        r.setField(r.getDescriptorForType().findFieldByNumber(4), vector(0,245.25f,0)); return r.build();
    }
    void route(int gadget, int anchor, float x) throws Exception {
        router.handle(session,5260,new byte[0],request(gadget,anchor,x).toByteArray());
    }
    Message response() throws Exception {
        var packet=Protocol48.outbound(session.sent.get(session.sent.size()-1));
        assertNotNull(packet); assertEquals(4903,packet.getOpcode());
        var result=parse(SCHEMA,"IMCFMAHIEEF",packet.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty()); return result;
    }
    @Test void nativeRequestRetainsTheActualBoatAndAnchorIds() throws Exception {
        var old=CreateVehicleReq.parseFrom(Protocol48.inbound("CreateVehicleReq",request(BOAT,1003,4875.18f).toByteArray()));
        assertEquals(BOAT,old.getVehicleId()); assertEquals(1003,old.getScenePointId());
        assertEquals(4875.18f,old.getPos().getX()); assertEquals(245.25f,old.getRot().getY());
    }
    @Test void realRequestRoutingCreatesABoatAndEmitsTheNativeSuccessResponse() throws Exception {
        route(BOAT,1003,4875.18f); assertEquals(1,scene.entities.size());
        var boat=(EntityVehicle)scene.entities.values().iterator().next();
        assertEquals(BOAT,boat.getGadgetId()); assertEquals(1003,boat.getPointId());
        assertEquals(4875.18f,boat.getPosition().getX()); assertSame(player,boat.getOwner());
        var result=response(); assertEquals(BOAT,field(result,3)); assertEquals(boat.getId(),field(result,4));
        assertEquals(0,field(result,12));
        var appear=Protocol48.outbound(scene.sent.get(0)); assertNotNull(appear);
        var nativeAppear=parse(SCHEMA,"LHNIPONJCPF",appear.getData());
        assertTrue(nativeAppear.getUnknownFields().asMap().isEmpty());
        assertEquals(1,scene.sent.size());
    }
    @Test void repeatedSummoningReplacesTheOwnersExistingBoat() throws Exception {
        route(BOAT,1003,4875.18f); int old=scene.entities.values().iterator().next().getId();
        route(BOAT,1004,2724.92f); assertEquals(1,scene.entities.size()); assertFalse(scene.entities.containsKey(old));
        assertEquals(1004,((EntityVehicle)scene.entities.values().iterator().next()).getPointId());
    }
    @Test void summoningDoesNotRemoveAnotherPlayersBoat() throws Exception {
        var other=allocate(TestPlayer.class); other.setUid(4444); other.scene=scene;
        var boat=new EntityVehicle(scene,other,BOAT,1003,new Position(),new Position()); scene.entities.put(boat.getId(),boat);
        route(BOAT,1004,2724.92f); assertEquals(2,scene.entities.size()); assertSame(boat,scene.entities.get(boat.getId()));
    }
    @Test void missingAndNonVehicleGadgetsReturnAnErrorWithoutCreatingAnything() throws Exception {
        route(0,1003,4875.18f); assertNotEquals(0,field(response(),12));
        GameData.getGadgetDataMap().put(123,new Gson().fromJson("{\"id\":123,\"type\":\"Gadget\"}",GadgetData.class));
        route(123,1003,4875.18f); assertNotEquals(0,field(response(),12)); assertTrue(scene.entities.isEmpty());
    }
    @Test void nonFiniteSpawnCoordinatesAreRejectedBeforeRemovingAnExistingBoat() throws Exception {
        route(BOAT,1003,4875.18f); int old=scene.entities.values().iterator().next().getId();
        route(BOAT,1004,Float.NaN); assertNotEquals(0,field(response(),12)); assertTrue(scene.entities.containsKey(old));
    }
    @Test void vehicleSnapshotsRetainMembersForOtherClients() throws Exception {
        var boat=new EntityVehicle(scene,player,BOAT,1003,new Position(),new Position());
        boat.getVehicleMembers().add(VehicleMember.newBuilder().setUid(3333).setAvatarGuid(99L).build());
        var gadget=parse(SCHEMA,"IFDCBLGNKOI",Protocol48.outbound("SceneGadgetInfo",boat.toProto().getGadget().toByteArray()));
        var info=(Message)field(gadget,46); assertEquals(3333,field(info,2)); assertEquals(240f,field(info,3));
        assertEquals(1,((List<?>)field(info,1)).size());
    }
    @Test void aVehicleWithoutOptionalAbilityResourcesCanInitializeAndSerialize() throws Exception {
        var boat=new EntityVehicle(scene,player,BOAT,1003,new Position(),new Position());
        assertDoesNotThrow(boat::initAbilities); assertDoesNotThrow(boat::initAbilities);
        assertEquals(BOAT,boat.toProto().getGadget().getGadgetId());
    }
    @Test void boardingAndEjectingKeepOneMemberPerPlayerAndReportTheBoatGadget() throws Exception {
        var boat=new EntityVehicle(scene,player,BOAT,1003,new Position(),new Position());
        var member=VehicleMember.newBuilder().setUid(3333).setAvatarGuid(99L).setPos(0).build();
        new PacketVehicleInteractRsp(boat,member,VehicleInteractType.VEHICLE_INTERACT_TYPE_IN);
        var packet=new PacketVehicleInteractRsp(boat,member,VehicleInteractType.VEHICLE_INTERACT_TYPE_IN);
        assertEquals(1,boat.getVehicleMembers().size());
        var wire=Protocol48.outbound(packet); assertEquals(595,wire.getOpcode());
        var result=parse(SCHEMA,"PGGLHMDKPMI",wire.getData());
        assertEquals(BOAT,field(result,12)); assertEquals(boat.getId(),field(result,6));
        new PacketVehicleInteractRsp(boat,member.toBuilder().setAvatarGuid(100L).build(),
                VehicleInteractType.VEHICLE_INTERACT_TYPE_OUT);
        assertTrue(boat.getVehicleMembers().isEmpty());
    }
    void assertNativeTransform(Message response, Position pos, Position rot) {
        // The real 4.8 receiver unconditionally dereferences these messages on boarding.
        // Checking presence matters even when every component is zero.
        assertTrue(response.hasField(response.getDescriptorForType().findFieldByNumber(7)));
        assertTrue(response.hasField(response.getDescriptorForType().findFieldByNumber(4)));
        var nativePos=(Message)field(response,7);
        var nativeRot=(Message)field(response,4);
        assertEquals(pos.getX(),field(nativePos,1)); assertEquals(pos.getY(),field(nativePos,2));
        assertEquals(pos.getZ(),field(nativePos,3)); assertEquals(rot.getX(),field(nativeRot,1));
        assertEquals(rot.getY(),field(nativeRot,2)); assertEquals(rot.getZ(),field(nativeRot,3));
    }
    @Test void boardingIncludesBothNativeVectorsRequiredBeforeClientVehicleEvents() throws Exception {
        var pos=new Position(2426.121f,440f,3786.629f); var rot=new Position(0,177,0);
        var boat=new EntityVehicle(scene,player,BOAT,1025,pos,rot);
        var member=VehicleMember.newBuilder().setUid(3333).setAvatarGuid(99L).build();
        var wire=Protocol48.outbound(new PacketVehicleInteractRsp(boat,member,
                VehicleInteractType.VEHICLE_INTERACT_TYPE_IN));
        var nativeReply=parse(SCHEMA,"PGGLHMDKPMI",wire.getData());
        assertNativeTransform(nativeReply,pos,rot);
        assertEquals(2,field(nativeReply,3),"The 4.8 client needs Skiff type 2 for the vehicle play mode");
        assertTrue(nativeReply.getUnknownFields().asMap().isEmpty());
    }
    @Test void zeroTransformsRemainPresentInsteadOfTriggeringNativeNullVectorBranches() throws Exception {
        var boat=new EntityVehicle(scene,player,BOAT,1025,new Position(),new Position());
        var member=VehicleMember.newBuilder().setUid(3333).setAvatarGuid(99L).build();
        var wire=Protocol48.outbound(new PacketVehicleInteractRsp(boat,member,
                VehicleInteractType.VEHICLE_INTERACT_TYPE_IN));
        assertNativeTransform(parse(SCHEMA,"PGGLHMDKPMI",wire.getData()),new Position(),new Position());
    }
    @Test void actualSkiffResourcesProduceTheCorrectAliveNativeBoatSnapshot() throws Exception {
        var resources=com.google.gson.JsonParser.parseString(Files.readString(
                Path.of("resources/BinOutput/Gadget/ConfigGadget_Vehicle_Skiff.json"))).getAsJsonObject();
        var config=new Gson().fromJson(resources.get("Skiff_Normal_01"),ConfigEntityGadget.class);
        assertEquals(2,config.getVehicle().getVehicleTypeId());
        assertEquals(600201,config.getVehicle().getServerBuffId());
        // Ability execution is covered separately; this checks the actual spawn data and HP.
        config.setAbilities(List.of()); GameData.getGadgetConfigData().put("test-skiff",config);
        var pos=new Position(2426.121f,440f,3786.629f); var rot=new Position(0,177,0);
        var boat=new EntityVehicle(scene,player,BOAT,1025,pos,rot);
        assertEquals(10000f,boat.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        var nativeBoat=parse(SCHEMA,"DDJEJHHMNFN",
                Protocol48.outbound("SceneEntityInfo",boat.toProto().toByteArray()));
        assertEquals(1,field(nativeBoat,7));
        var gadget=(Message)field(nativeBoat,13); assertEquals(BOAT,field(gadget,1));
        assertTrue(gadget.hasField(gadget.getDescriptorForType().findFieldByNumber(46)));
        var motion=(Message)field(nativeBoat,4);
        assertEquals(pos.getY(),field((Message)field(motion,1),2));
        assertEquals(rot.getY(),field((Message)field(motion,2),2));
    }
    @Test void realLongPressExitRequestClearsMembershipAndTheStaminaVehicleId() throws Exception {
        // MonoVehicleOffBtn sends VehicleInteractReq(type OUT) after its hold timer completes.
        var avatar=allocate(Avatar.class); set(avatar,Avatar.class,"guid",99L);
        var avatarEntity=allocate(EntityAvatar.class); set(avatarEntity,EntityAvatar.class,"avatar",avatar);
        var team=new TeamManager(); team.getActiveTeam().add(avatarEntity);
        set(player,Player.class,"teamManager",team);
        var stamina=new StaminaManager(player); set(player,Player.class,"staminaManager",stamina);
        var pos=new Position(2426.121f,440f,3786.629f); var rot=new Position(0,177,0);
        var boat=new EntityVehicle(scene,player,BOAT,1025,pos,rot); scene.entities.put(boat.getId(),boat);
        set(stamina,StaminaManager.class,"vehicleId",boat.getId());
        boat.getVehicleMembers().add(VehicleMember.newBuilder().setUid(3333).setAvatarGuid(99L).build());
        router.handle(session,21300,new byte[0],
                message(SCHEMA,"LAJJOEABGAG",5,boat.getId(),9,2,11,0).build().toByteArray());
        assertTrue(boat.getVehicleMembers().isEmpty());
        var id=StaminaManager.class.getDeclaredField("vehicleId"); id.setAccessible(true);
        assertEquals(-1,id.getInt(stamina));
        var wire=Protocol48.outbound(session.sent.get(session.sent.size()-1));
        var reply=parse(SCHEMA,"PGGLHMDKPMI",wire.getData());
        assertEquals(0,field(reply,9)); assertEquals(2,((Descriptors.EnumValueDescriptor)field(reply,8)).getNumber());
        assertEquals(boat.getId(),field(reply,6)); assertEquals(99L,field((Message)field(reply,10),2));
        assertNativeTransform(reply,pos,rot);
    }
    @Test void everyConfiguredSceneThreeWaveriderAnchorCanSummonItsConfiguredBoat() throws Exception {
        var points=com.google.gson.JsonParser.parseString(Files.readString(
                Path.of("resources/BinOutput/Scene/Point/scene3_point.json"))).getAsJsonObject().getAsJsonObject("points");
        int checked=0;
        for (var item:points.entrySet()) {
            var anchor=item.getValue().getAsJsonObject();
            if (!anchor.has("vehicleGadgetId") || anchor.get("vehicleGadgetId").getAsInt()!=BOAT) continue;
            int id=Integer.parseInt(item.getKey());
            var pos=anchor.getAsJsonArray("bornPointList").get(0).getAsJsonObject();
            float x=pos.get("x").getAsFloat(), y=pos.get("y").getAsFloat(), z=pos.get("z").getAsFloat();
            var req=request(BOAT,id,x).toBuilder();
            req.setField(req.getDescriptorForType().findFieldByNumber(15),vector(x,y,z));
            router.handle(session,5260,new byte[0],req.build().toByteArray());
            assertEquals(0,field(response(),12),"anchor "+id);
            assertEquals(1,scene.entities.size());
            var boat=(EntityVehicle)scene.entities.values().iterator().next();
            assertEquals(x,boat.getPosition().getX()); assertEquals(y,boat.getPosition().getY());
            assertEquals(z,boat.getPosition().getZ()); assertEquals(id,boat.getPointId()); checked++;
        }
        assertTrue(checked>20,"Should cover the actual configured anchors, not one sample");
    }
    @Test void anUnknownBoatReturnsAnErrorWithoutChangingStaminaState() throws Exception {
        router.handle(session,21300,new byte[0],message(SCHEMA,"LAJJOEABGAG",5,999,9,1).build().toByteArray());
        var wire=Protocol48.outbound(session.sent.get(0)); assertEquals(595,wire.getOpcode());
        assertNotEquals(0,field(parse(SCHEMA,"PGGLHMDKPMI",wire.getData()),9));
    }
}
