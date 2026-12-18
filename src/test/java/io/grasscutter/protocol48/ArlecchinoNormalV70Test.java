package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.ability.*;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.managers.energy.EnergyManager;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult;
import emu.grasscutter.net.proto.CombatInvokeEntryOuterClass.CombatInvokeEntry;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;
import emu.grasscutter.server.event.entity.EntityDamageEvent;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Native 4.8 Union -> combat handler -> damage/death -> bond settlement regression. */
class ArlecchinoNormalV70Test {
    public static class WirePlayer extends ArlecchinoReclaimV59Test.CurrentPlayer {
        Queue<AttackResult> attacks = new ArrayDeque<>();
        InvokeHandler<CombatInvokeEntry> combat =
                new InvokeHandler<>(PacketCombatInvocationsNotify.class);
        InvokeHandler<AbilityInvokeEntry> abilities =
                new InvokeHandler<>(PacketAbilityInvocationsNotify.class);
        EnergyManager energy;

        @Override
        public Queue<AttackResult> getAttackResults() {
            return attacks;
        }

        @Override
        public InvokeHandler<CombatInvokeEntry> getCombatInvokeHandler() {
            return combat;
        }

        @Override
        public InvokeHandler<AbilityInvokeEntry> getAbilityInvokeHandler() {
            return abilities;
        }

        @Override
        public EnergyManager getEnergyManager() {
            return energy;
        }
    }

    public static class WireSession extends GameSession {
        Player player;

        WireSession() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public SessionState getState() {
            return SessionState.ACTIVE;
        }
    }

    public static class KillScene extends ArlecchinoReclaimV56Test.TestScene {
        KillScene() {
            super();
        }

        @Override
        public void killEntity(GameEntity target, int attacker) {
            entities.remove(target.getId());
        }
    }

    // Use GameEntity.damage, including checkIfDead and removal, instead of a no-op damage stub.
    static class Target extends GameEntity {
        final Int2FloatMap properties = new Int2FloatOpenHashMap();
        final Position position = new Position();

        Target(Scene scene, int entityId) {
            super(scene);
            id = entityId;
        }

        @Override
        public void initAbilities() {}

        @Override
        public int getEntityTypeId() {
            return 2;
        }

        @Override
        public Int2FloatMap getFightProperties() {
            return properties;
        }

        @Override
        public Position getPosition() {
            return position;
        }

        @Override
        public Position getRotation() {
            return position;
        }

        @Override
        public SceneEntityInfo toProto() {
            return SceneEntityInfo.getDefaultInstance();
        }

        @Override
        public void runLuaCallbacks(EntityDamageEvent event) {}
    }

    ArlecchinoReclaimV56Test fixture;
    WirePlayer player;
    WireSession session;
    EntityAvatar avatar;
    Target target;
    GameServerPacketHandler handler;
    ArlecchinoBondOfLife48 bond;
    long now;

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        fixture = new ArlecchinoReclaimV56Test();
        fixture.setup();
        avatar = fixture.avatar;
        player = allocate(WirePlayer.class);
        player.attacks = new ArrayDeque<>();
        player.combat = new InvokeHandler<>(PacketCombatInvocationsNotify.class);
        player.abilities = new InvokeHandler<>(PacketAbilityInvocationsNotify.class);
        player.scene = allocate(KillScene.class);
        player.scene.world = fixture.player.scene.world;
        player.scene.entities = fixture.player.scene.entities;
        player.scene.world.host = player;
        fixture.player.scene = player.scene;
        for (var entity : player.scene.entities.values())
            set(entity, GameEntity.class, "scene", player.scene);
        player.team = new TeamManager(player);
        player.team.getActiveTeam().add(avatar);
        player.manager = new AbilityManager(player);
        player.energy = allocate(PhotoSwimCombatProtocolTest.TestEnergy.class);
        set(player, Player.class, "position", new Position());
        set(avatar.getAvatar(), Avatar.class, "owner", player);
        set(fixture.gadget, EntityClientGadget.class, "owner", player);
        avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 1000);
        avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_ATTACK, 1000);
        avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS, 6500);
        now = 10000;
        bond = new ArlecchinoBondOfLife48(player, () -> now);
        set(player.manager, AbilityManager.class, "arlecchinoBondOfLife", bond);
        target = target(0x02000001, 1000);
        session = allocate(WireSession.class);
        session.player = player;
        handler = allocate(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerUnionCmdNotify.class);
        handler.registerPacketHandler(HandlerCombatInvocationsNotify.class);
        var server = allocate(GameServer.class);
        set(server, GameServer.class, "packetHandler", handler);
        set(session, GameSession.class, "server", server);
    }

    Target target(int entityId, float hp) {
        var result = new Target(player.scene, entityId);
        result.setFightProperty(FightProperty.FIGHT_PROP_MAX_HP, hp);
        result.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, hp);
        player.scene.entities.put(entityId, result);
        return result;
    }

    // These raw descriptors were archived independently of runtime.json in the earlier combat audit.
    DynamicMessage raw(String name, Object... fields) throws Exception {
        var descriptor = schema("photo-swim-combat-4.8.pb").findMessageTypeByName(name);
        var builder = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2) {
            var field = descriptor.findFieldByNumber((int) fields[i]);
            var value = fields[i + 1];
            if (field.getJavaType() == Descriptors.FieldDescriptor.JavaType.ENUM)
                value = field.getEnumType().findValueByNumber((int) value);
            builder.setField(field, value);
        }
        return builder.build();
    }

    void hit(String event, int defender, float damage) throws Exception {
        var attack = raw("PJFLGCFCBDD", 11, avatar.getId(), 15, defender, 6, damage, 2, 1, 10, event);
        var body = raw("EKOOAPLOMHG", 9, attack);
        var entry = raw("MAMHOMEDGIP", 9, body.toByteString(), 12, 1, 14, 1);
        var combat = raw("KHOEFIPFACB", 1, List.of(entry));
        var command = raw("FOLMMKLFEGK", 12, 25474, 7, combat.toByteString());
        handler.handle(
                session, 21127, new byte[0], raw("CJDAPNDCKNM", 7, List.of(command)).toByteArray());
        assertTrue(player.attacks.isEmpty(), "Union must drain the combat queue");
    }

    float debt() {
        return avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
    }

    @Test
    void lethalNormalHitConsumesBondAfterDeathRemovesTheTarget() throws Exception {
        hit("ATK01_Plus", target.getId(), 1500);
        assertNull(player.scene.getEntityById(target.getId()));
        assertEquals(0, target.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        assertEquals(6012.5f, debt(), 0.01);
        assertEquals(debt(), avatar.getGlobalAbilityValues().get("Cur_HPDebts"));
        assertTrue(
                player.scene.world.packets.stream()
                        .anyMatch(PacketAvatarFightPropUpdateNotify.class::isInstance));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Arlecchino_Attack01_Plus",
                "Arlecchino_Attack02_Plus",
                "Arlecchino_Attack03_Plus",
                "Arlecchino_Attack04_Plus",
                "Arlecchino_Attack05_Plus",
                "Arlecchino_Attack06_Plus"
            })
    void resourceReplacementPatternConsumesBondOnSurvivingTarget(String event) throws Exception {
        hit(event, target.getId(), 100);
        assertEquals(900, target.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        assertEquals(6012.5f, debt(), 0.01);
    }

    @Test
    void normalHitsOnSeveralLethalTargetsShareTheThirtyMillisecondQuota() throws Exception {
        var second = target(0x02000002, 1000);
        hit("ATK01_Plus", target.getId(), 1500);
        now += 29;
        hit("ATK01_Plus", second.getId(), 1500);
        assertEquals(6012.5f, debt(), 0.01);
        var third = target(0x02000003, 1000);
        now++;
        hit("ATK02_Plus", third.getId(), 1500);
        assertEquals(5561.5625f, debt(), 0.01);
    }

    @Test
    void staleHitForAlreadyRemovedTargetDoesNotConsumeAgain() throws Exception {
        hit("ATK01_Plus", target.getId(), 1500);
        assertEquals(6012.5f, debt(), 0.01);
        now += 100;
        hit("ATK01_Plus", target.getId(), 1500);
        assertEquals(6012.5f, debt(), 0.01);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ATK01",
                "Arlecchino_Attack01",
                "Arlecchino_ExtraAttack_Plus",
                "ExtraAttack_Plus",
                "FallingAnthem",
                "ElementalArt_EndAttack",
                "",
                "Unrecognized_ATK01_Plus"
            })
    void otherOrUnknownEventsDoNotConsumeBondEvenWhenLethal(String event) throws Exception {
        hit(event, target.getId(), 1500);
        assertNull(player.scene.getEntityById(target.getId()));
        assertEquals(6500, debt());
    }

    @Test
    void lethalBurstRetainsTheExistingEarlySettlement() throws Exception {
        player.manager.onSkillStart(player, 10965, avatar.getId());
        hit("ElementalBurst", target.getId(), 1500);
        now += 1000;
        bond.tick();
        assertEquals(0, debt());
        assertEquals(10000, avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
    }

    @Test
    void residualBondBelowThirtyPercentIsPreservedOnLethalNormalHit() throws Exception {
        avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS, 2900);
        hit("Arlecchino_Attack01_Plus", target.getId(), 1500);
        assertEquals(2900, debt());
    }
}
