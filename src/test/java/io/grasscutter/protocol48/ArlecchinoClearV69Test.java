package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.ByteString;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.*;
import emu.grasscutter.game.ability.*;
import emu.grasscutter.game.ability.actions.*;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ArlecchinoClearV69Test {
    final ArlecchinoReclaimV59Test env = new ArlecchinoReclaimV59Test();
    ArlecchinoBondOfLife48 bond;
    long now;

    public static class HitTarget extends EntityMonster {
        HitTarget() {
            super(null, null, null, null, 1);
        }

        @Override
        public void damage(float amount, int killer, ElementType element) {}
    }

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        env.setup();
        var monster = allocate(HitTarget.class);
        env.fixture.entity(monster, env.monster.getId());
        now = 10000;
        // Also permit the old v68 JAR for the two entry-point regression checks.
        try {
            var field = AbilityManager.class.getDeclaredField("arlecchinoBondOfLife");
            field.setAccessible(true);
            bond = new ArlecchinoBondOfLife48(env.player, () -> now);
            field.set(env.player.manager, bond);
        } catch (NoSuchFieldException ignored) {
        }
        env.avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 1000);
        env.avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_ATTACK, 1000);
        debt(6500);
        env.player.scene.world.packets.clear();
    }

    @AfterEach
    void cleanup() {
        env.restoreAbility();
    }

    void debt(float value) {
        env.avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS, value);
    }

    float debt() {
        return env.debt();
    }

    AttackResult hit(String animation) {
        return env.hit(animation).toBuilder().setDamage(100).build();
    }

    void attack(String animation) {
        env.player.scene.handleAttack(hit(animation));
    }

    void burst() {
        env.player.manager.onSkillStart(env.player, 10965, env.avatar.getId());
    }

    void tick(long delta) {
        now += delta;
        env.player.manager.tickArlecchinoBondOfLife();
    }

    @Test
    void actualSceneNormalHitConsumesExistingBond() {
        attack("ATK01_Plus");
        assertEquals(6012.5f, debt(), 0.01);
        assertEquals(debt(), env.avatar.getGlobalAbilityValues().get("Cur_HPDebts"));
        assertTrue(
                env.player.scene.world.packets.stream()
                        .anyMatch(PacketAvatarFightPropUpdateNotify.class::isInstance));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ATK02_Plus",
                "ATK03_Plus",
                "ATK04_1_Plus",
                "ATK04_2_Plus",
                "ATK05_Plus",
                "ATK06_Plus"
            })
    void allResourceDefinedInfusedNormalHitsConsumeBond(String animation) {
        attack(animation);
        assertEquals(6012.5f, debt(), 0.01);
    }

    @Test
    void multipleTargetsWithinThirtyMillisecondsOnlyConsumeOnce() {
        attack("ATK01_Plus");
        attack("ATK01_Plus");
        tick(29);
        attack("ATK01_Plus");
        assertEquals(6012.5f, debt(), 0.01);
        tick(1);
        attack("ATK02_Plus");
        assertEquals(5561.5625f, debt(), 0.01);
    }

    @Test
    void chargedSkillPlungeAndUninfusedAttacksDoNotSpendNormalQuota() {
        for (var name : List.of("ATK01", "ExtraAttack_Plus", "ElementalArt_EndAttack", "FallingAnthem"))
            attack(name);
        assertEquals(6500, debt());
    }

    @Test
    void damageFromClientGadgetDoesNotSpendNormalQuota() {
        env.player.scene.handleAttack(
                hit("ATK01_Plus").toBuilder().setAttackerId(env.fixture.gadget.getId()).build());
        assertEquals(6500, debt());
    }

    @Test
    void underThirtyPercentStopsNormalConsumptionButBurstClearsRemainder() {
        debt(2900);
        attack("ATK01_Plus");
        assertEquals(2900, debt());
        burst();
        tick(4000);
        assertEquals(0, debt());
    }

    @Test
    void burstWaitsForDamageThenClearsAndHealsOnce() {
        debt(1000);
        burst();
        assertEquals(1000, debt());
        attack("ElementalBurst");
        tick(999);
        assertEquals(1000, debt());
        tick(1);
        assertEquals(0, debt());
        assertEquals(4000, env.avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        burst();
        tick(1000);
        assertEquals(4000, env.avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        assertEquals(0f, env.avatar.getGlobalAbilityValues().get("_HPDebts"));
    }

    @Test
    void burstWhiffClearsAndHealsAtFallbackDeadline() {
        debt(1000);
        burst();
        tick(3999);
        assertEquals(1000, debt());
        tick(1);
        assertEquals(0, debt());
        assertEquals(4000, env.avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
    }

    @Test
    void burstGadgetHitIsAttributedToOriginalCaster() {
        burst();
        var data = new AbilityData();
        data.abilityName = "Avatar_Arlecchino_ElementalBurst_Gadget";
        env.fixture
                .gadget
                .getInstancedAbilities()
                .add(new Ability(data, env.fixture.gadget, env.player));
        env.player.scene.handleAttack(
                hit("").toBuilder().setAttackerId(env.fixture.gadget.getId()).build());
        tick(1000);
        assertEquals(0, debt());
    }

    @Test
    void normalHitsDuringBurstDoNotReduceTheBurstSnapshot() {
        burst();
        attack("ATK01_Plus");
        assertEquals(6500, debt());
        attack("ElementalBurst");
        tick(1000);
        assertEquals(0, debt());
    }

    @Test
    void newBondAfterBurstDamageIsNotErasedByOlderBurstSettlement() {
        debt(1000);
        burst();
        attack("ElementalBurst");
        debt(2000);
        tick(1000);
        assertEquals(1000, debt());
    }

    @Test
    void nativeSkillSuccessReachesBurstLifecycle() throws Exception {
        var bytes =
                message("arlecchino-clear-v69-4.8.pb", "FIIMEBKNADC", 11, env.avatar.getId(), 14, 10965)
                        .build()
                        .toByteArray();
        var notify =
                EvtDoSkillSuccNotifyOuterClass.EvtDoSkillSuccNotify.parseFrom(
                        Protocol48.inbound("EvtDoSkillSuccNotify", bytes));
        env.player.manager.onSkillStart(env.player, notify.getSkillId(), notify.getCasterId());
        tick(4000);
        assertEquals(0, debt());
    }

    @Test
    void nativeGlobalNotificationIncludesKeyHashNeededToUpdateBar() throws Exception {
        var packet =
                Protocol48.outbound(new PacketServerGlobalValueChangeNotify(env.avatar, "Cur_HPDebts", 0));
        var message = parse("arlecchino-clear-v69-4.8.pb", "ALGPCMFDCNK", packet.getData());
        assertEquals(emu.grasscutter.utils.Utils.abilityHash("Cur_HPDebts"), field(message, 6));
        assertEquals(env.avatar.getId(), field(message, 9));
        assertEquals(0f, field(message, 11));
    }

    @Test
    void lateClientFloatCannotRestoreClearedBond() throws Exception {
        burst();
        tick(4000);
        var entry =
                AbilityScalarValueEntryOuterClass.AbilityScalarValueEntry.newBuilder()
                        .setKey(AbilityStringOuterClass.AbilityString.newBuilder().setStr("Cur_HPDebts"))
                        .setValueType(AbilityScalarTypeOuterClass.AbilityScalarType.ABILITY_SCALAR_TYPE_FLOAT)
                        .setFloatValue(6500);
        env.player.manager.onAbilityInvoke(
                AbilityInvokeEntryOuterClass.AbilityInvokeEntry.newBuilder()
                        .setEntityId(env.avatar.getId())
                        .setArgumentType(
                                AbilityInvokeArgumentOuterClass.AbilityInvokeArgument
                                        .ABILITY_INVOKE_ARGUMENT_META_GLOBAL_FLOAT_VALUE)
                        .setAbilityData(entry.build().toByteString())
                        .build());
        assertEquals(0, debt());
        assertEquals(0f, env.avatar.getGlobalAbilityValues().get("Cur_HPDebts"));
    }

    @Test
    void resourceReduceActionIsRecognizedAndDoesNotDoubleConsumeNormalHit() {
        var data = new AbilityData();
        data.abilityName = "Avatar_Arlecchino_HealToHpDebts";
        var ability = new Ability(data, env.avatar, env.player);
        var action = new AbilityModifier.AbilityModifierAction();
        action.ratio = new emu.grasscutter.data.common.DynamicFloat(0.075f);
        attack("ATK01_Plus");
        assertTrue(new ActionReduceHPDebts().execute(ability, action, ByteString.EMPTY, env.avatar));
        assertEquals(6012.5f, debt(), 0.01);
    }

    @Test
    void wrongCasterSkillDoesNotClearThePlayersBond() {
        env.player.manager.onSkillStart(env.player, 10965, env.fixture.gadget.getId());
        tick(5000);
        assertEquals(6500, debt());
    }

    @Test
    void burstDoesNotReviveADeadAvatar() {
        burst();
        env.avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 0);
        tick(4000);
        assertEquals(6500, debt());
        assertEquals(0, env.avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
    }

    @Test
    void lateBurstAddCannotRefillJustClearedBond() {
        burst();
        tick(4000);
        var data = new AbilityData();
        data.abilityName = "Avatar_Arlecchino_ElementalBurst_Attack";
        var ability = new Ability(data, env.avatar, env.player);
        var action = new AbilityModifier.AbilityModifierAction();
        action.ratio = new emu.grasscutter.data.common.DynamicFloat(0.65f);
        assertTrue(new ActionAddHPDebts().execute(ability, action, ByteString.EMPTY, env.avatar));
        assertEquals(0, debt());
    }

    @Test
    void duplicateBurstHealActionDoesNotHealTwice() {
        debt(1000);
        burst();
        tick(4000);
        var data = new AbilityData();
        data.abilityName = "Avatar_Arlecchino_ElementalBurst_Attack";
        assertTrue(
                new ActionHealHP()
                        .execute(
                                new Ability(data, env.avatar, env.player),
                                new AbilityModifier.AbilityModifierAction(),
                                ByteString.EMPTY,
                                env.avatar));
        tick(1000);
        assertEquals(4000, env.avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
    }

    @Test
    void burstWithoutBondStillHealsFromAttack() {
        debt(0);
        burst();
        tick(4000);
        assertEquals(0, debt());
        assertEquals(2500, env.avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
    }

    @Test
    void burstHealUsesTheCorrectTalentParameterSlots() {
        var table = GameData.getProudSkillDataMap();
        var previous =
                table.put(
                        963901,
                        emu.grasscutter.utils.JsonUtils.decode(
                                "{\"proudSkillId\":963901,\"paramList\":[0,0,2,3]}",
                                emu.grasscutter.data.excels.ProudSkillData.class));
        try {
            debt(1000);
            burst();
            tick(4000);
            assertEquals(6000, env.avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        } finally {
            if (previous == null) table.remove(963901);
            else table.put(963901, previous);
        }
    }

    @Test
    void anotherCharacterDoesNotSpendBondOnTheseAnimationNames() throws Exception {
        set(env.avatar.getAvatar(), emu.grasscutter.game.avatar.Avatar.class, "avatarId", 10000089);
        attack("ATK01_Plus");
        assertEquals(6500, debt());
    }
}
