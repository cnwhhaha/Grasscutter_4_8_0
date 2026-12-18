package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.binout.AbilityData;
import emu.grasscutter.game.ability.FurinaTeamWaterWalk;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.Scene;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.AbilityControlBlockOuterClass.AbilityControlBlock;
import emu.grasscutter.net.proto.AbilityEmbryoOuterClass.AbilityEmbryo;
import emu.grasscutter.net.proto.AbilityInvokeEntryHeadOuterClass.AbilityInvokeEntryHead;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AbilityInvokeArgumentOuterClass.AbilityInvokeArgument;
import emu.grasscutter.net.proto.AbilityMetaAddAbilityOuterClass.AbilityMetaAddAbility;
import emu.grasscutter.net.proto.AbilityAppliedAbilityOuterClass.AbilityAppliedAbility;
import emu.grasscutter.net.proto.EvtCreateGadgetNotifyOuterClass.EvtCreateGadgetNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.utils.Utils;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.*;

class FurinaTeamWaterWalkTest {
    static final String SCHEMA = "scene-4.8.pb";
    public static class TestPlayer extends Player {
        Scene scene; TeamManager team; List<BasePacket> packets;
        volatile Thread watchedSceneThread;
        java.util.concurrent.CountDownLatch sceneAttempt;
        @Override public Scene getScene() {
            if(Thread.currentThread()==watchedSceneThread&&sceneAttempt!=null)sceneAttempt.countDown();
            synchronized(this) {return scene;}
        }
        @Override public TeamManager getTeamManager() { return team; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
    }
    public static class TestAvatar extends EntityAvatar {
        Avatar avatar; Scene scene; AbilityControlBlock block;
        TestAvatar() { super((Avatar) null); }
        @Override public Avatar getAvatar() { return avatar; }
        @Override public Scene getScene() { return scene; }
        @Override public AbilityControlBlock getAbilityControlBlock() { return block; }
    }
    public static class TestGadget extends EntityClientGadget {
        Player owner; int ownerId, config;
        TestGadget() { super(null, null, EvtCreateGadgetNotify.getDefaultInstance()); }
        @Override public Player getOwner() { return owner; }
        @Override public int getOwnerEntityId() { return ownerId; }
        @Override public int getGadgetId() { return config; }
    }
    public static class TestScene extends Scene {
        Map<Integer,GameEntity> entities;
        TestScene() { super(null, null); }
        @Override public GameEntity getEntityById(int id) { return entities.get(id); }
    }
    TestPlayer player; TestScene scene; TestAvatar furina, teammate; TestGadget gadget;
    FurinaTeamWaterWalk water; AtomicLong clock; AbilityData previous;
    @BeforeAll static void bootConfiguration() { Grasscutter.getLogger(); }
    @BeforeEach void setup() throws Exception {
        previous = GameData.getAbilityDataMap().get(FurinaTeamWaterWalk.ABILITY);
        var json = JsonParser.parseString(Files.readString(Path.of(
                "resources/BinOutput/Ability/Temp/AvatarAbilities/ConfigAbility_Avatar_Furina.json"))).getAsJsonArray();
        for (var row : json) {
            var value = row.getAsJsonObject().getAsJsonObject("Default");
            if (value.get("abilityName").getAsString().equals(FurinaTeamWaterWalk.ABILITY))
                GameData.getAbilityDataMap().put(FurinaTeamWaterWalk.ABILITY, JsonUtils.decode(value, AbilityData.class));
        }
        player = allocate(TestPlayer.class); player.packets = new ArrayList<>(); player.team = allocate(TeamManager.class);
        set(player.team, TeamManager.class, "avatars", new ArrayList<EntityAvatar>());
        scene = allocate(TestScene.class); scene.entities = new HashMap<>(); player.scene = scene;
        furina = avatar(0x01000001, FurinaTeamWaterWalk.FURINA);
        teammate = avatar(0x01000002, 10000021);
        player.team.getActiveTeam().addAll(List.of(furina, teammate));
        gadget = controller(0x40000001); clock = new AtomicLong(1000); water = new FurinaTeamWaterWalk(player, clock::get);
    }
    @AfterEach void restore() {
        if (previous == null) GameData.getAbilityDataMap().remove(FurinaTeamWaterWalk.ABILITY);
        else GameData.getAbilityDataMap().put(FurinaTeamWaterWalk.ABILITY, previous);
    }
    TestAvatar avatar(int id, int avatarId) throws Exception {
        var entity = allocate(TestAvatar.class); set(entity, GameEntity.class, "id", id);
        entity.avatar = allocate(Avatar.class); set(entity.avatar, Avatar.class, "avatarId", avatarId); entity.scene = scene;
        entity.block = AbilityControlBlock.newBuilder().addAbilityEmbryoList(AbilityEmbryo.newBuilder()
                .setAbilityId(17).setAbilityNameHash(Utils.abilityHash(avatarId == FurinaTeamWaterWalk.FURINA
                        ? FurinaTeamWaterWalk.ABILITY : "Avatar_Test_ElementalArt"))).build();
        return entity;
    }
    TestGadget controller(int id) throws Exception {
        var value = allocate(TestGadget.class); set(value, GameEntity.class, "id", id);
        value.owner = player; value.ownerId = furina.getId(); value.config = FurinaTeamWaterWalk.CONTROLLER;
        scene.entities.put(id, value); return value;
    }
    List<Message> entries(int index) throws Exception {
        var packet = Protocol48.outbound(player.packets.get(index));
        var notification = parse(SCHEMA, "OBPPJPEOAOK", packet.getData());
        return ((List<?>) field(notification, 1)).stream().map(Message.class::cast).toList();
    }
    Message entry(int index) throws Exception {
        var entries = entries(index);
        return entries.get(entries.size() == 4 ? 1 : 0);
    }
    int argument(Message entry) {
        return ((Descriptors.EnumValueDescriptor) field(entry,14)).getNumber();
    }
    Message change(int index) throws Exception {
        return parse(SCHEMA, "HLHFHNJCJCD", ((ByteString) field(entry(index), 3)).toByteArray());
    }
    @Test void realFurinaResourceUsesExplicitOnAndOffActions() {
        var data = GameData.getAbilityData(FurinaTeamWaterWalk.ABILITY);
        assertEquals("EnableAvatarMoveOnWater", data.modifiers.get(FurinaTeamWaterWalk.ON).onAdded[0].type.name());
        assertEquals(5, FurinaTeamWaterWalk.modifierIndex(FurinaTeamWaterWalk.ON));
        assertEquals(4, FurinaTeamWaterWalk.modifierIndex(FurinaTeamWaterWalk.OFF));
        assertTrue(data.modifiers.get(FurinaTeamWaterWalk.ON).onRemoved == null
                || data.modifiers.get(FurinaTeamWaterWalk.ON).onRemoved.length == 0);
        assertTrue(data.modifiers.get(FurinaTeamWaterWalk.OFF).onRemoved == null
                || data.modifiers.get(FurinaTeamWaterWalk.OFF).onRemoved.length == 0);
    }
    @Test void originalControllerUsesRecipientOwnedCommandsAndImmediatelyRemovesTheTemporaryParent() throws Exception {
        player.team.getActiveTeam().add(avatar(0x01000003, 10000003));
        water.controllerCreated(gadget); assertEquals(2, player.packets.size());
        for (int i = 0; i < 2; i++) {
            var event = entry(i); var body = change(i); var head = (Message)field(event,15);
            assertNotEquals(furina.getId(),field(event,1));
            assertEquals(field(event,1),field(head,9)); // The native action modifies the ability owner.
            assertEquals(5,field(head,1));
            assertEquals(18,field(head,14)); assertEquals(0,field(head,3));
            assertEquals(5,field(body,4)); assertEquals(field(event,1),field(body,9));
            assertEquals(FurinaTeamWaterWalk.ABILITY,field((Message)field(body,1),1));
            assertTrue(body.getUnknownFields().asMap().isEmpty());
            var batch = entries(i);
            assertEquals(List.of(13,2,2,14),batch.stream().map(this::argument).toList());
            var added = parse(SCHEMA,"NFHLDGHKJJN",((ByteString)field(batch.get(0),3)).toByteArray());
            var ability = (Message)field(added,8);
            assertEquals(18,field(ability,4));
            assertEquals(FurinaTeamWaterWalk.ABILITY,field((Message)field(ability,1),1));
            assertEquals(18,field((Message)field(batch.get(3),15),14));
            var removal = parse(SCHEMA,"HLHFHNJCJCD",((ByteString)field(batch.get(2),3)).toByteArray());
            assertEquals(5,field(removal,4));
            assertEquals(1,((Descriptors.EnumValueDescriptor)field(removal,8)).getNumber());
            assertTrue(((ByteString)field(batch.get(3),3)).isEmpty());
        }
    }
    @Test void repeatedControllerNotifyDoesNotStackModifiers() {
        water.controllerCreated(gadget); water.controllerCreated(gadget); water.tick();
        assertEquals(1,player.packets.size());
    }
    @Test void expiryExplicitlyDisablesWaterWalkingInsteadOfOnlyRemovingTheOnModifier() throws Exception {
        water.controllerCreated(gadget); clock.addAndGet(30001); water.tick();
        assertEquals(2,player.packets.size());
        assertEquals(4,field(change(1),4));
        assertEquals(4,field((Message)field(entry(1),15),1));
        assertEquals(0,((Descriptors.EnumValueDescriptor)field(change(1),8)).getNumber());
        assertEquals(List.of(13,2,2,14),entries(1).stream().map(this::argument).toList());
        water.tick(); assertEquals(2,player.packets.size());
    }
    @Test void nativeReceiverCannotSelectTheMovementModifierFromTheLegacyBodyAlone() throws Exception {
        // KJNDOBPBNDH 0x38a5970 passes head+0x20/raw1 to JOIEOCNIGNK, which
        // indexes the ordinal modifier list at 0x38a7534. The v45 head omitted it.
        var oldHead = AbilityInvokeEntryHead.newBuilder().setTargetId(furina.getId())
                .setInstancedAbilityId(17).setInstancedModifierId(32768).build();
        var decoded = parse(SCHEMA, "MLMAMCNIDHJ",
                Protocol48.outbound("AbilityInvokeEntryHead",oldHead.toByteArray()));
        var modifiers = new ArrayList<>(new TreeSet<>(GameData.getAbilityData(
                FurinaTeamWaterWalk.ABILITY).modifiers.keySet()));
        assertEquals(0,field(decoded,1));
        assertEquals("Furina_ElementalArt_CreatePartner",modifiers.get((Integer)field(decoded,1)));
        water.controllerCreated(gadget);
        var newHead = (Message)field(entry(0),15);
        assertEquals(FurinaTeamWaterWalk.ON,modifiers.get((Integer)field(newHead,1)));
        clock.addAndGet(30001); water.tick();
        assertEquals(FurinaTeamWaterWalk.OFF,modifiers.get((Integer)field((Message)field(entry(1),15),1)));
    }
    @Test void replacingTheControllerRefreshesDurationAndIgnoresTheOldDestroyEvent() throws Exception {
        water.controllerCreated(gadget); clock.addAndGet(20000);
        var replacement=controller(0x40000002); water.controllerCreated(replacement);
        water.controllerDestroyed(gadget.getId()); water.tick(); assertEquals(1,player.packets.size());
        clock.addAndGet(11000); water.tick(); assertEquals(1,player.packets.size());
        water.controllerDestroyed(replacement.getId()); assertEquals(2,player.packets.size());
    }
    @Test void newlyAddedTeamMembersReceiveTheActiveEffect() throws Exception {
        water.controllerCreated(gadget); player.team.getActiveTeam().add(avatar(0x01000003,10000003));
        water.tick(); assertEquals(2,player.packets.size());
    }
    @Test void changingScenesDoesNotSendStaleEntityIdsIntoTheNewScene() throws Exception {
        water.controllerCreated(gadget); player.scene=allocate(TestScene.class);
        water.tick(); assertEquals(1,player.packets.size());
        player.scene=scene; water.tick(); assertEquals(1,player.packets.size());
    }
    @Test void unrelatedGadgetsAndMissingAbilityNeverGrantWaterWalking() {
        gadget.config=1; water.controllerCreated(gadget); assertTrue(player.packets.isEmpty());
        gadget.config=FurinaTeamWaterWalk.CONTROLLER; furina.block=AbilityControlBlock.getDefaultInstance();
        water.controllerCreated(gadget); assertTrue(player.packets.isEmpty());
    }
    @Test void successfulElementalSkillWorksEvenWhenControllerIsClientLocal() {
        water.skillSucceeded(furina,10895); assertTrue(player.packets.isEmpty());
        water.skillSucceeded(teammate,10892); assertTrue(player.packets.isEmpty());
        water.skillSucceeded(furina,10892); water.tick(); assertEquals(1,player.packets.size());
        clock.addAndGet(30001); water.tick(); assertEquals(2,player.packets.size());
    }
    @Test void lateSkillSuccessKeepsTheConfirmedControllerForDestructionCleanup() {
        water.controllerCreated(gadget); water.skillSucceeded(furina,10892);
        water.controllerDestroyed(gadget.getId()); assertEquals(2,player.packets.size());
    }
    @Test void nativeOffClearsAClientLocalControllerAndThinkEventsCannotExtendTheEffect() {
        water.nativeWaterFlag(furina,1); clock.addAndGet(20000); water.nativeWaterFlag(furina,1);
        clock.addAndGet(10001); water.tick(); assertEquals(2,player.packets.size());
        water.nativeWaterFlag(furina,1); water.nativeWaterFlag(furina,0);
        assertEquals(4,player.packets.size());
    }
    @Test void temporaryAbilityIdsAdvancePastEmbryosServerInstancesAndObservedNativeIds() throws Exception {
        teammate.block = teammate.block.toBuilder().addAbilityEmbryoList(AbilityEmbryo.newBuilder()
                .setAbilityId(240).setAbilityNameHash(Utils.abilityHash("Avatar_Test_Second"))).build();
        set(teammate,GameEntity.class,"instancedAbilities",new ArrayList<>(Collections.nCopies(300,null)));
        water.observeInvocation(AbilityInvokeEntry.newBuilder().setEntityId(teammate.getId())
                .setHead(AbilityInvokeEntryHead.newBuilder().setInstancedAbilityId(345)).build());
        water.observeInvocation(AbilityInvokeEntry.newBuilder().setEntityId(teammate.getId())
                .setArgumentType(AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_ADD_NEW_ABILITY)
                .setAbilityData(AbilityMetaAddAbility.newBuilder().setAbility(AbilityAppliedAbility.newBuilder()
                        .setInstancedAbilityId(456)).build().toByteString()).build());
        water.controllerCreated(gadget);
        assertEquals(457,field((Message)field(entry(0),15),14));
        assertTrue(water.observeInvocation(AbilityInvokeEntry.newBuilder().setEntityId(teammate.getId())
                .setHead(AbilityInvokeEntryHead.newBuilder().setInstancedAbilityId(457)).build()));
        clock.addAndGet(30001); water.tick();
        assertEquals(458,field((Message)field(entry(1),15),14));
    }
    @Test void switchingToPreviouslyInactiveTeammatesReappliesTheNativeMovementAction() {
        water.controllerCreated(gadget); assertEquals(1,player.packets.size());
        player.team.setCurrentCharacterIndex(1); water.tick(); assertEquals(2,player.packets.size());
        water.tick(); assertEquals(2,player.packets.size());
        player.team.setCurrentCharacterIndex(0); water.tick();
        player.team.setCurrentCharacterIndex(1); water.tick(); assertEquals(3,player.packets.size());
    }
    @Test void anExistingRecipientOwnedFurinaAbilityIsNeverRemovedOrOverwritten() throws Exception {
        teammate.block = AbilityControlBlock.newBuilder().addAbilityEmbryoList(AbilityEmbryo.newBuilder()
                .setAbilityId(77).setAbilityNameHash(Utils.abilityHash(FurinaTeamWaterWalk.ABILITY))).build();
        water.controllerCreated(gadget);
        assertEquals(List.of(2,2),entries(0).stream().map(this::argument).toList());
        assertEquals(77,field((Message)field(entry(0),15),14));
    }
    @Test void expiryRetainsOffUntilAPreviouslyEnabledBackgroundAvatarBecomesCurrent() throws Exception {
        water.controllerCreated(gadget);
        player.team.setCurrentCharacterIndex(1); water.tick();
        player.team.setCurrentCharacterIndex(0); water.tick();
        clock.addAndGet(30001); water.tick(); assertEquals(3,player.packets.size());
        water.tick(); assertEquals(3,player.packets.size());
        player.team.setCurrentCharacterIndex(1); water.tick();
        assertEquals(4,player.packets.size());
        assertEquals(4,field(change(3),4));
        assertEquals(List.of(13,2,2,14),entries(3).stream().map(this::argument).toList());
        water.tick(); assertEquals(4,player.packets.size());
    }
    @Test void unrelatedGadgetAndMonsterAbilitiesDoNotInfluenceRecipientAbilityIds() throws Exception {
        water.observeInvocation(AbilityInvokeEntry.newBuilder().setEntityId(0x04000001)
                .setHead(AbilityInvokeEntryHead.newBuilder().setInstancedAbilityId(900000)).build());
        water.observeInvocation(AbilityInvokeEntry.newBuilder().setEntityId(0x0b000001)
                .setArgumentType(AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_ADD_NEW_ABILITY)
                .setAbilityData(AbilityMetaAddAbility.newBuilder().setAbility(AbilityAppliedAbility.newBuilder()
                        .setInstancedAbilityId(900001)).build().toByteString()).build());
        water.controllerCreated(gadget);
        assertEquals(18,field((Message)field(entry(0),15),14));
    }
    @Test void timerAndNetworkInvocationCannotInvertPlayerAndHelperLocks()throws Exception {
        var executor=java.util.concurrent.Executors.newFixedThreadPool(2,r->{var t=new Thread(r,"water-deadlock-regression");t.setDaemon(true);return t;});
        var tickOwnsPlayer=new java.util.concurrent.CountDownLatch(1);
        var networkStarted=new java.util.concurrent.CountDownLatch(1);
        player.sceneAttempt=new java.util.concurrent.CountDownLatch(1);
        try {
            var timer=executor.submit(()->{
                synchronized(player) {
                    tickOwnsPlayer.countDown();
                    assertTrue(networkStarted.await(2,java.util.concurrent.TimeUnit.SECONDS));
                    // In the old code the network now owned the helper and waited for
                    // Player.getScene; the timer then waited for that same helper.
                    player.sceneAttempt.await(200,java.util.concurrent.TimeUnit.MILLISECONDS);
                    water.tick();
                }
                return true;
            });
            var network=executor.submit(()->{
                assertTrue(tickOwnsPlayer.await(2,java.util.concurrent.TimeUnit.SECONDS));
                player.watchedSceneThread=Thread.currentThread();networkStarted.countDown();
                return water.observeInvocation(AbilityInvokeEntry.getDefaultInstance());
            });
            assertTrue(timer.get(3,java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(network.get(3,java.util.concurrent.TimeUnit.SECONDS));
        } finally {executor.shutdownNow();}
    }
    @Test void invocationNoLongerAcquiresASecondHelperMonitor()throws Exception {
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"water-monitor-regression");t.setDaemon(true);return t;});
        try {
            synchronized(water) {
                assertFalse(executor.submit(()->water.observeInvocation(AbilityInvokeEntry.getDefaultInstance()))
                        .get(2,java.util.concurrent.TimeUnit.SECONDS));
            }
        } finally {executor.shutdownNow();}
    }
}
