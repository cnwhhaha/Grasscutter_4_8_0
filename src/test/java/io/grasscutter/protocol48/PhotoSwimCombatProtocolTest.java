package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.config.Configuration;
import emu.grasscutter.game.ability.AbilityManager;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.managers.energy.EnergyManager;
import emu.grasscutter.game.managers.stamina.StaminaManager;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult;
import emu.grasscutter.net.proto.CombatInvokeEntryOuterClass.CombatInvokeEntry;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.EntityMoveInfoOuterClass.EntityMoveInfo;
import emu.grasscutter.net.proto.EvtBeingHitInfoOuterClass.EvtBeingHitInfo;
import emu.grasscutter.net.proto.MotionStateOuterClass.MotionState;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;
import emu.grasscutter.server.event.entity.EntityDamageEvent;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.net.proto48.Protocol48;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class PhotoSwimCombatProtocolTest {
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor RAW;
    static {
        try (var in = PhotoSwimCombatProtocolTest.class.getResourceAsStream("/protocol48/photo-swim-combat-4.8.pb")) {
            RAW = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(in), new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true); MEMORY = (Unsafe) field.get(null);
        } catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }

    public static class TestPlayer extends Player {
        TestScene scene;
        TeamManager team;
        TestSession session;
        TestEnergy energy;
        TestStamina stamina;
        AbilityManager abilities;
        World world;
        List<BasePacket> packets;
        Queue<AttackResult> attacks;
        InvokeHandler<CombatInvokeEntry> combat;
        InvokeHandler<AbilityInvokeEntry> ability;
        boolean god;
        @Override public Scene getScene() { return scene; }
        @Override public World getWorld() { return world; }
        @Override public TeamManager getTeamManager() { return team; }
        @Override public GameSession getSession() { return session; }
        @Override public EnergyManager getEnergyManager() { return energy; }
        @Override public StaminaManager getStaminaManager() { return stamina; }
        @Override public AbilityManager getAbilityManager() { return abilities; }
        @Override public Queue<AttackResult> getAttackResults() { return attacks; }
        @Override public InvokeHandler<CombatInvokeEntry> getCombatInvokeHandler() { return combat; }
        @Override public InvokeHandler<AbilityInvokeEntry> getAbilityInvokeHandler() { return ability; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public boolean isInGodMode() { return god; }
        @Override public SceneLoadState getSceneLoadState() { return SceneLoadState.LOADED; }
    }
    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }
    public static class TestEnergy extends EnergyManager {
        TestEnergy() { super(null); }
        @Override public void handleAttackHit(EvtBeingHitInfo info) {}
    }
    public static class TestStamina extends StaminaManager {
        MotionState lastState;
        TestStamina() { super(null); }
        @Override public void handleCombatInvocationsNotify(GameSession session, EntityMoveInfo move, GameEntity entity) {
            lastState = move.getMotionInfo().getState();
        }
    }
    public static class TestScene extends Scene {
        Map<Integer, GameEntity> entities;
        List<BasePacket> packets;
        List<Integer> deaths;
        TestScene() { super(null, null); }
        @Override public GameEntity getEntityById(int id) { return entities.get(id); }
        @Override public void broadcastPacket(BasePacket packet) { packets.add(packet); }
        @Override public void broadcastPacketToOthers(Player ignored, BasePacket packet) { packets.add(packet); }
        @Override public void killEntity(GameEntity entity, int attacker) { deaths.add(entity.getId()); }
    }
    public static class TestAvatar extends EntityAvatar {
        TestPlayer owner;
        Int2FloatMap hp;
        Position pos;
        Position rotation;
        TestAvatar() { super((Avatar) null); }
        @Override public Player getPlayer() { return owner; }
        @Override public Scene getScene() { return owner.scene; }
        @Override public Int2FloatMap getFightProperties() { return hp; }
        @Override public Position getPosition() { return pos; }
        @Override public Position getRotation() { return rotation; }
        @Override public void runLuaCallbacks(EntityDamageEvent event) {}
    }
    private static class Target extends GameEntity {
        final Int2FloatMap hp = new Int2FloatOpenHashMap();
        final Position pos = new Position();
        Target(Scene scene) { super(scene); id = 0x02000001; }
        @Override public void initAbilities() {}
        @Override public int getEntityTypeId() { return 2; }
        @Override public Int2FloatMap getFightProperties() { return hp; }
        @Override public Position getPosition() { return pos; }
        @Override public Position getRotation() { return pos; }
        @Override public SceneEntityInfo toProto() { return SceneEntityInfo.getDefaultInstance(); }
        @Override public void runLuaCallbacks(EntityDamageEvent event) {}
    }

    private TestPlayer player;
    private TestAvatar avatar;
    private Target target;
    private GameServerPacketHandler handler;
    private boolean previousQuesting;

    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        previousQuesting = Configuration.GAME_OPTIONS.questing.enabled;
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        set(player, Player.class, "properties", new HashMap<Integer, Integer>());
        player.packets = new ArrayList<>(); player.attacks = new ArrayDeque<>();
        player.combat = new InvokeHandler<>(PacketCombatInvocationsNotify.class);
        player.ability = new InvokeHandler<>(PacketAbilityInvocationsNotify.class);
        player.world = (World) MEMORY.allocateInstance(World.class);
        player.scene = (TestScene) MEMORY.allocateInstance(TestScene.class);
        player.scene.entities = new HashMap<>(); player.scene.packets = new ArrayList<>(); player.scene.deaths = new ArrayList<>();
        player.team = new TeamManager(player);
        player.session = (TestSession) MEMORY.allocateInstance(TestSession.class); player.session.player = player;
        player.energy = (TestEnergy) MEMORY.allocateInstance(TestEnergy.class);
        player.stamina = (TestStamina) MEMORY.allocateInstance(TestStamina.class);
        player.abilities = (AbilityManager) MEMORY.allocateInstance(AbilityManager.class);
        avatar = (TestAvatar) MEMORY.allocateInstance(TestAvatar.class);
        avatar.owner = player; avatar.hp = new Int2FloatOpenHashMap(); avatar.pos = new Position();
        avatar.rotation = new Position();
        set(avatar, GameEntity.class, "id", 0x01000001);
        player.team.getActiveTeam().add(avatar);
        target = new Target(player.scene);
        for (GameEntity entity : List.of(avatar, target)) {
            entity.setFightProperty(FightProperty.FIGHT_PROP_MAX_HP, 1000);
            entity.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 1000);
            player.scene.entities.put(entity.getId(), entity);
        }
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        for (var type : List.of(HandlerUnionCmdNotify.class, HandlerCombatInvocationsNotify.class)) handler.registerPacketHandler(type);
        var server = (GameServer) MEMORY.allocateInstance(GameServer.class);
        set(server, GameServer.class, "packetHandler", handler);
        set(player.session, GameSession.class, "server", server);
    }
    @AfterEach void restore() { Configuration.GAME_OPTIONS.questing.enabled = previousQuesting; }

    private static DynamicMessage message(String raw, Object... fields) {
        var d = RAW.findMessageTypeByName(raw); var out = DynamicMessage.newBuilder(d);
        for (int i = 0; i < fields.length; i += 2) {
            var field = d.findFieldByNumber((int) fields[i]); Object value = fields[i + 1];
            if (field.getJavaType() == Descriptors.FieldDescriptor.JavaType.ENUM) value = field.getEnumType().findValueByNumber((int) value);
            out.setField(field, value);
        }
        return out.build();
    }
    private static Object field(Message msg, int tag) { return msg.getField(msg.getDescriptorForType().findFieldByNumber(tag)); }
    private void initializeProperties() throws Exception {
        var method = Player.class.getDeclaredMethod("applyProperties"); method.setAccessible(true); method.invoke(player);
    }
    private void invoke(Message combatBody, int argument) {
        var entry = message("MAMHOMEDGIP", 9, combatBody.toByteString(), 12, 1, 14, argument);
        var combat = message("KHOEFIPFACB", 1, List.of(entry));
        var command = message("FOLMMKLFEGK", 12, 25474, 7, combat.toByteString());
        handler.handle(player.session, 21127, new byte[0], message("CJDAPNDCKNM", 7, List.of(command)).toByteArray());
    }
    private void hit(int attacker, int defender, float damage) {
        invoke(message("EKOOAPLOMHG", 9, message("PJFLGCFCBDD", 11, attacker, 15, defender, 6, damage, 2, 1, 1970, 7.5f)), 1);
    }

    @Test void photographFetterIdsAndUnlockedStatesReachTheClient() throws Exception {
        var fetter = emu.grasscutter.net.proto.AvatarFetterInfoOuterClass.AvatarFetterInfo.newBuilder().setExpLevel(10).setExpNumber(12)
                .addFetterList(emu.grasscutter.net.proto.FetterDataOuterClass.FetterData.newBuilder().setFetterId(10401).setFetterState(3))
                .addFetterList(emu.grasscutter.net.proto.FetterDataOuterClass.FetterData.newBuilder().setFetterId(10402).setFetterState(3)).build();
        var raw = DynamicMessage.parseFrom(RAW.findMessageTypeByName("JJMEONMKJMC"), Protocol48.outbound("AvatarFetterInfo", fetter.toByteArray()));
        assertEquals(10, field(raw, 2)); assertEquals(12, field(raw, 1));
        var entries = (List<?>) field(raw, 6);
        assertEquals(2, entries.size());
        assertEquals(10401, field((Message) entries.get(0), 1));
        assertEquals(10402, field((Message) entries.get(1), 1));
        for (var entry : entries) assertEquals(3, field((Message) entry, 2));
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void divingStartsWithUsableStamina(boolean questing) throws Exception {
        Configuration.GAME_OPTIONS.questing.enabled = questing;
        initializeProperties();
        assertEquals(10000, player.getProperty(PlayerProperty.PROP_DIVE_MAX_STAMINA));
        assertEquals(10000, player.getProperty(PlayerProperty.PROP_DIVE_CUR_STAMINA));
        assertEquals(questing ? 10000 : 24000, player.getProperty(PlayerProperty.PROP_MAX_STAMINA));
    }
    @Test void existingZeroDivingStaminaIsRepairedOnLogin() throws Exception {
        Configuration.GAME_OPTIONS.questing.enabled = false;
        player.getProperties().put(10049, 0); player.getProperties().put(10050, 0);
        initializeProperties();
        assertEquals(10000, player.getProperty(PlayerProperty.PROP_DIVE_MAX_STAMINA));
        assertEquals(10000, player.getProperty(PlayerProperty.PROP_DIVE_CUR_STAMINA));
    }
    @Test void customPositiveDivingStaminaIsPreserved() throws Exception {
        Configuration.GAME_OPTIONS.questing.enabled = false;
        player.getProperties().put(10049, 8000);
        initializeProperties(); assertEquals(8000, player.getProperty(PlayerProperty.PROP_DIVE_CUR_STAMINA));
    }
    @Test void divingStaminaUpdatesReachTheClientPropertyModel() throws Exception {
        player.getProperties().put(10049, 10000);
        assertTrue(player.setProperty(PlayerProperty.PROP_DIVE_CUR_STAMINA, 9000));
        var packet = player.packets.stream().filter(PacketPlayerPropNotify.class::isInstance).findFirst().orElseThrow();
        var wire = Protocol48.outbound(packet); assertNotNull(wire); assertEquals(4092, wire.getOpcode());
        var raw = DynamicMessage.parseFrom(RAW.findMessageTypeByName("DABHCHLMDGM"), wire.getData());
        Message entry = (Message) ((List<?>) field(raw, 13)).get(0);
        assertEquals(10050, field(entry, 1));
        assertEquals(9000L, field((Message) field(entry, 2), 2));
    }
    @Test void playerHitInUnionBatchReducesEnemyHpAndSendsAnUpdate() throws Exception {
        hit(avatar.getId(), target.getId(), 125);
        assertEquals(875, target.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        assertTrue(player.attacks.isEmpty());
        var packet = player.scene.packets.stream().filter(PacketEntityFightPropUpdateNotify.class::isInstance).findFirst().orElseThrow();
        var wire = Protocol48.outbound(packet); assertNotNull(wire); assertEquals(5236, wire.getOpcode());
        var raw = DynamicMessage.parseFrom(RAW.findMessageTypeByName("ICJHPEFDBGC"), wire.getData());
        assertEquals(target.getId(), field(raw, 5));
        Message entry = (Message) ((List<?>) field(raw, 13)).get(0);
        assertEquals(1010, field(entry, 1)); assertEquals(875f, field(entry, 2));
    }
    @Test void enemyHitInUnionBatchReducesAvatarHp() {
        hit(target.getId(), avatar.getId(), 125);
        assertEquals(875, avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
    }
    @Test void lethalHitUsesTheExistingDeathPath() {
        hit(avatar.getId(), target.getId(), 1500);
        assertEquals(0, target.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        assertEquals(List.of(target.getId()), player.scene.deaths);
    }
    @Test void intentionalGodModeStillBlocksIncomingDamage() {
        player.god = true;
        hit(target.getId(), avatar.getId(), 125);
        assertEquals(1000, avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
    }
    @Test void combatRelayPreservesTheOriginalOpaqueClientData() throws Exception {
        hit(avatar.getId(), target.getId(), 125);
        var packet = player.scene.packets.stream().filter(PacketCombatInvocationsNotify.class::isInstance).findFirst().orElseThrow();
        var raw = DynamicMessage.parseFrom(RAW.findMessageTypeByName("KHOEFIPFACB"), Protocol48.outbound(packet).getData());
        var entry = (Message) ((List<?>) field(raw, 1)).get(0);
        var original = message("EKOOAPLOMHG", 9, message("PJFLGCFCBDD", 11, avatar.getId(), 15, target.getId(), 6, 125f, 2, 1, 1970, 7.5f));
        assertEquals(original.toByteString(), field(entry, 9));
    }
    @ParameterizedTest @ValueSource(ints = {16, 60, 66})
    void swimmingMotionStateAndCoordinatesSurviveTheUnionBatch(int state) {
        var motion = message("DPIIFNKDJEP", 1, message("BNLPFBMPCMG", 1, 3f, 2, 4f, 3, 5f), 4, state);
        invoke(message("GHHLJJONGOC", 1, avatar.getId(), 2, motion), 7);
        assertEquals(MotionState.forNumber(state), player.stamina.lastState);
        assertEquals(3f, avatar.getPosition().getX());
        assertEquals(4f, avatar.getPosition().getY());
        assertEquals(5f, avatar.getPosition().getZ());
    }
}
