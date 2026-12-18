package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.*;
import emu.grasscutter.game.ability.*;
import emu.grasscutter.game.entity.GameEntity;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AbilityScalarValueEntryOuterClass.AbilityScalarValueEntry;
import emu.grasscutter.net.proto.AbilityScalarTypeOuterClass.AbilityScalarType;
import emu.grasscutter.net.proto.AbilityMetaModifierChangeOuterClass.AbilityMetaModifierChange;
import emu.grasscutter.net.proto.AbilityMetaSetKilledStateOuterClass.AbilityMetaSetKilledState;
import emu.grasscutter.net.proto.AbilityInvocationsNotifyOuterClass.AbilityInvocationsNotify;
import emu.grasscutter.net.proto.ClientAbilityInitFinishNotifyOuterClass.ClientAbilityInitFinishNotify;
import emu.grasscutter.net.proto.ClientAbilityChangeNotifyOuterClass.ClientAbilityChangeNotify;
import emu.grasscutter.net.proto.ClientAbilitiesInitFinishCombineNotifyOuterClass.ClientAbilitiesInitFinishCombineNotify;
import emu.grasscutter.net.proto.EntityAbilityInvokeEntryOuterClass.EntityAbilityInvokeEntry;
import emu.grasscutter.net.proto.ForwardTypeOuterClass.ForwardType;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;
import emu.grasscutter.net.proto48.*;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class AbilityPayloadProtocolTest {
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor RAW;
    static {
        try (var in = AbilityPayloadProtocolTest.class.getResourceAsStream("/protocol48/scene-4.8.pb")) {
            RAW = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(in),
                    new Descriptors.FileDescriptor[0]);
            var f = Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
            MEMORY = (Unsafe) f.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static class TestPlayer extends Player {
        TestScene scene; TestWorld world; AbilityManager manager;
        InvokeHandler<AbilityInvokeEntry> abilities, init;
        @Override public Scene getScene() { return scene; }
        @Override public World getWorld() { return world; }
        @Override public AbilityManager getAbilityManager() { return manager; }
        @Override public InvokeHandler<AbilityInvokeEntry> getAbilityInvokeHandler() { return abilities; }
        @Override public InvokeHandler<AbilityInvokeEntry> getClientAbilityInitFinishHandler() { return init; }
    }
    public static class TestWorld extends World {
        TestPlayer host;
        TestWorld() { super(null); }
        @Override public Player getHost() { return host; }
    }
    public static class TestScene extends Scene {
        TestWorld world; GameEntity entity; List<BasePacket> packets; int kills;
        TestScene() { super(null, null); }
        @Override public World getWorld() { return world; }
        @Override public GameEntity getEntityById(int id) { return entity.getId() == id ? entity : null; }
        @Override public void broadcastPacket(BasePacket packet) { packets.add(packet); }
        @Override public void killEntity(GameEntity entity) { kills++; }
    }
    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
    }
    static class Target extends GameEntity {
        Target(Scene scene) { super(scene); id = 0x04000001; }
        @Override public Int2FloatMap getFightProperties() { return null; }
        @Override public void initAbilities() {}
        @Override public int getEntityTypeId() { return 4; }
        @Override public Position getPosition() { return new Position(); }
        @Override public Position getRotation() { return new Position(); }
        @Override public SceneEntityInfo toProto() { return SceneEntityInfo.getDefaultInstance(); }
        void markDead() { setDead(true); }
    }

    TestPlayer player; Target target; TestSession session; GameServerPacketHandler handler;
    @BeforeEach void setup() throws Exception {
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.world = (TestWorld) MEMORY.allocateInstance(TestWorld.class); player.world.host = player;
        player.scene = (TestScene) MEMORY.allocateInstance(TestScene.class); player.scene.world = player.world;
        player.scene.packets = new ArrayList<>();
        target = new Target(player.scene); player.scene.entity = target;
        player.manager = new AbilityManager(player);
        player.abilities = new InvokeHandler<>(PacketAbilityInvocationsNotify.class);
        player.init = new InvokeHandler<>(PacketClientAbilityInitFinishNotify.class);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class); session.player = player;
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var f = GameServerPacketHandler.class.getDeclaredField("handlers"); f.setAccessible(true);
        f.set(handler, new Int2ObjectOpenHashMap<PacketHandler>());
        for (var type : List.of(HandlerAbilityInvocationsNotify.class, HandlerClientAbilityInitFinishNotify.class,
                HandlerClientAbilityChangeNotify.class, HandlerClientAbilitiesInitFinishCombineNotify.class)) {
            handler.registerPacketHandler(type);
        }
    }

    private static DynamicMessage message(String name, Object... fields) {
        var d = RAW.findMessageTypeByName(name); var b = DynamicMessage.newBuilder(d);
        for (int i = 0; i < fields.length; i += 2) b.setField(d.findFieldByNumber((int) fields[i]), fields[i + 1]);
        return b.build();
    }
    private AbilityInvokeEntry invoke(int argument, ByteString data) {
        return AbilityInvokeEntry.newBuilder().setEntityId(target.getId()).setArgumentTypeValue(argument)
                .setForwardType(ForwardType.FORWARD_TYPE_TO_ALL).setAbilityData(data).build();
    }
    private ByteString scalar(String key, float value) {
        return message("IHJFKPPHJHN", 1, message("BIEOOGLOMGB", 1, key), 3, value).toByteString();
    }

    @Test void capturedGlobalElementValueReachesTheServerModel() throws Exception {
        // Frozen from recv_21127_UNKNOWN_1795180123505.bin, argument 7.
        var data = ByteString.copyFrom(HexFormat.of().parseHex(
                "0a2b0a29456c656d656e744162696c6974795f4275726e696e675f426173655265616374696f6e44616d6167651d682ba142"));
        assertEquals(AbilityScalarType.ABILITY_SCALAR_TYPE_UNKNOW,
                AbilityScalarValueEntry.parseFrom(data).getValueType());
        player.manager.onAbilityInvoke(AbilityMessages48.forServer(invoke(7, data)));
        assertEquals(80.58478f, target.getGlobalAbilityValues().get("ElementAbility_Burning_BaseReactionDamage"), .0001f);
    }

    @Test void zeroValuedOverrideRetainsTypeAndPresence() throws Exception {
        var raw = message("AKMGDJAMFJO", 13, List.of(message("IHJFKPPHJHN", 1,
                message("BIEOOGLOMGB", 1, "ElementViewValue"))));
        var data = AbilityMessages48.forServer(invoke(6, raw.toByteString())).getAbilityData();
        var map = emu.grasscutter.net.proto.AbilityMetaReInitOverrideMapOuterClass.AbilityMetaReInitOverrideMap.parseFrom(data);
        assertEquals(1, map.getOverrideMapCount());
        assertTrue(map.getOverrideMap(0).hasFloatValue());
        assertEquals(0f, map.getOverrideMap(0).getFloatValue());
        assertEquals(AbilityScalarType.ABILITY_SCALAR_TYPE_FLOAT, map.getOverrideMap(0).getValueType());
    }

    @Test void modifierLocalIndexAndRemovalAreDecodedIn48Layout() throws Exception {
        var data = new AbilityData(); data.abilityName = "test_ElementAbility_Rock";
        data.modifiers = new LinkedHashMap<>(); data.modifiers.put("first", new AbilityModifier());
        var expected = new AbilityModifier(); data.modifiers.put("highlight", expected);
        target.getInstancedAbilities().add(new Ability(data, target, player));
        var head = emu.grasscutter.net.proto.AbilityInvokeEntryHeadOuterClass.AbilityInvokeEntryHead.newBuilder()
                .setInstancedAbilityId(1).setInstancedModifierId(23);
        var added = invoke(1, message("HLHFHNJCJCD", 4, 1).toByteString()).toBuilder().setHead(head).build();
        player.manager.onAbilityInvoke(AbilityMessages48.forServer(added));
        assertSame(expected, target.getInstancedModifiers().get(23).getModifierData());
        var removed = invoke(1, message("HLHFHNJCJCD", 8,
                RAW.findEnumTypeByName("MIEAMIHDPCL").findValueByNumber(1)).toByteString()).toBuilder().setHead(head).build();
        assertEquals(0, AbilityMetaModifierChange.parseFrom(removed.getAbilityData()).getActionValue());
        player.manager.onAbilityInvoke(AbilityMessages48.forServer(removed));
        assertFalse(target.getInstancedModifiers().containsKey(23));
    }

    @Test void capturedKilledStateDoesNotReviveOrDereferenceNonCombatProperties() throws Exception {
        var captured = ByteString.copyFrom(new byte[] {8, 1});
        assertFalse(AbilityMetaSetKilledState.parseFrom(captured).getKilled());
        target.markDead();
        assertDoesNotThrow(() -> player.manager.onAbilityInvoke(AbilityMessages48.forServer(invoke(11, captured))));
        assertEquals(1, player.scene.kills);
        assertDoesNotThrow(() -> player.manager.onAbilityInvoke(AbilityMessages48.forServer(invoke(11, ByteString.EMPTY))));
    }

    @Test void addAbilityPreservesTheResourceName() throws Exception {
        var data = new AbilityData(); data.abilityName = "test_ElementAbility_Wet"; data.modifiers = new HashMap<>();
        GameData.getAbilityDataMap().put(data.abilityName, data);
        try {
            var raw = message("NFHLDGHKJJN", 8, message("PJEOMBNFMAH", 1,
                    message("BIEOOGLOMGB", 1, data.abilityName)));
            player.manager.onAbilityInvoke(AbilityMessages48.forServer(invoke(13, raw.toByteString())));
            assertEquals(1, target.getInstancedAbilities().size());
            assertSame(data, target.getInstancedAbilities().get(0).getData());
        } finally { GameData.getAbilityDataMap().remove(data.abilityName); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"AbilityInvocationsNotify", "ClientAbilityInitFinishNotify",
            "ClientAbilityChangeNotify", "ClientAbilitiesInitFinishCombineNotify"})
    void malformedEventDoesNotDropLaterElementStateOrAlterRelayedBytes(String name) throws Exception {
        var broken = invoke(1, ByteString.copyFrom(new byte[] {(byte) 0xff}));
        var valid = invoke(7, scalar("ElementViewValue", 3f));
        var entries = List.of(broken, valid);
        byte[] old = switch (name) {
            case "AbilityInvocationsNotify" -> AbilityInvocationsNotify.newBuilder().addAllInvokes(entries).build().toByteArray();
            case "ClientAbilityInitFinishNotify" -> ClientAbilityInitFinishNotify.newBuilder().setEntityId(target.getId())
                    .addAllInvokes(entries).build().toByteArray();
            case "ClientAbilityChangeNotify" -> ClientAbilityChangeNotify.newBuilder().setEntityId(target.getId())
                    .addAllInvokes(entries).build().toByteArray();
            default -> ClientAbilitiesInitFinishCombineNotify.newBuilder().addEntityInvokeList(
                    EntityAbilityInvokeEntry.newBuilder().setEntityId(target.getId()).addAllInvokes(entries)).build().toByteArray();
        };
        handler.handle(session, Protocol48.opcode(name), new byte[0], Protocol48.outbound(name, old));
        player.abilities.update(player); player.init.update(player);
        assertEquals(3f, target.getGlobalAbilityValues().get("ElementViewValue"));
        assertEquals(1, player.scene.packets.size());
        var packet = player.scene.packets.get(0);
        String outName = packet instanceof PacketAbilityInvocationsNotify ? "AbilityInvocationsNotify" : "ClientAbilityInitFinishNotify";
        var out = Protocol48.outbound(packet);
        var decoded = outName.equals("AbilityInvocationsNotify")
                ? AbilityInvocationsNotify.parseFrom(Protocol48.inbound(outName, out.getData())).getInvokesList()
                : ClientAbilityInitFinishNotify.parseFrom(Protocol48.inbound(outName, out.getData())).getInvokesList();
        assertEquals(entries, decoded);
    }
}
