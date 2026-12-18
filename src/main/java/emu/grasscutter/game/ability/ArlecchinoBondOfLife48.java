package emu.grasscutter.game.ability;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult;
import emu.grasscutter.net.proto.ChangeHpDebtsOuterClass.ChangeHpDebts;
import emu.grasscutter.net.proto.PropChangeReasonOuterClass.PropChangeReason;
import emu.grasscutter.net.proto48.CombatMessages48;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;
import java.util.Set;
import java.util.function.LongSupplier;

/** Server-owned 4.8 normal-attack consumption and burst settlement, adapted from AstaPS. */
public final class ArlecchinoBondOfLife48 {
    public static final String NORMAL_REDUCE = "Avatar_Arlecchino_FireAttack_ReduceHPDebts";
    private static final Set<String> NORMAL_HITS =
            Set.of(
                    "ATK01_Plus",
                    "ATK02_Plus",
                    "ATK03_Plus",
                    "ATK04_1_Plus",
                    "ATK04_2_Plus",
                    "ATK05_Plus",
                    "ATK06_Plus",
                    // ReplaceEventPatternMixin in the 4.8 FireAttack buff uses these names.
                    "Arlecchino_Attack01_Plus",
                    "Arlecchino_Attack02_Plus",
                    "Arlecchino_Attack03_Plus",
                    "Arlecchino_Attack04_Plus",
                    "Arlecchino_Attack05_Plus",
                    "Arlecchino_Attack06_Plus");
    private static final Set<Integer> NORMAL_HASHES =
            NORMAL_HITS.stream()
                    .map(Utils::abilityHash)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
    private final Player player;
    private final LongSupplier clock;
    private EntityAvatar normalCaster;
    private long lastNormal = Long.MIN_VALUE;
    private EntityAvatar burstCaster;
    private long castAt;
    private long slashAt;
    private float castDebt;
    private float slashDebt;
    private EntityAvatar completedCaster;
    private long completedAt = Long.MIN_VALUE;

    public ArlecchinoBondOfLife48(Player player) {
        this(player, System::currentTimeMillis);
    }

    public ArlecchinoBondOfLife48(Player player, LongSupplier clock) {
        this.player = player;
        this.clock = clock;
    }

    public void skillStarted(EntityAvatar caster, int skill) {
        if (skill != 10965 || ArlecchinoReclaim48.caster(player, caster) == null) return;
        synchronized (player) {
            if (burstCaster == caster || recentlyCompleted(caster, 2000)) return;
            burstCaster = caster;
            castAt = clock.getAsLong();
            slashAt = -1;
            slashDebt = -1;
            castDebt = caster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
        }
    }

    public void onHit(AttackResult hit) {
        var scene = player.getScene();
        if (scene != null) onHit(hit, scene.getEntityById(hit.getDefenseId()));
    }

    /** Scene retains the validated target: lethal damage removes it before bond settlement. */
    public void onHit(AttackResult hit, GameEntity target) {
        synchronized (player) {
            var scene = player.getScene();
            if (scene == null || !Float.isFinite(hit.getDamage()) || hit.getDamage() <= 0) return;
            var source = scene.getEntityById(hit.getAttackerId());
            var caster = ArlecchinoReclaim48.caster(player, source);
            if (caster == null
                    || target == null
                    || target.getId() != hit.getDefenseId()
                    || target.getScene() != scene
                    || target instanceof EntityAvatar) return;
            String animation = hit.getAnimEventId();
            int abilityId = hit.getAbilityIdentifier().getInstancedAbilityId();
            String abilityName =
                    source != null && abilityId > 0 && abilityId <= source.getInstancedAbilities().size()
                            ? source.getInstancedAbilities().get(abilityId - 1).getData().abilityName
                            : "";
            boolean burst =
                    animation.contains("ElementalBurst")
                            || abilityName.contains("Arlecchino_ElementalBurst")
                            || source != caster
                                    && source.getInstancedAbilities().stream()
                                            .anyMatch(a -> a.getData().abilityName.contains("Arlecchino_ElementalBurst"));
            if (burst) {
                skillStarted(caster, 10965);
                if (burstCaster == caster) {
                    slashAt = clock.getAsLong();
                    if (slashDebt < 0)
                        slashDebt = caster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
                }
                return;
            }
            // Gadgets, charged attacks, plunges, E and Q never spend the normal-hit quota.
            boolean normal =
                    NORMAL_HITS.contains(animation)
                            || NORMAL_HASHES.contains(CombatMessages48.animationHash(hit));
            if (source != caster || burstCaster == caster || hit.getElementType() != 1 || !normal) return;
            float maxHp = caster.getFightProperty(FightProperty.FIGHT_PROP_MAX_HP);
            float debt = caster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
            if (!Float.isFinite(debt) || maxHp <= 0 || debt < maxHp * 0.3f) return;
            long now = clock.getAsLong();
            if (normalCaster == caster && lastNormal != Long.MIN_VALUE && now - lastNormal < 30) return;
            normalCaster = caster;
            lastNormal = now;
            sync(caster, debt * 0.925f);
        }
    }

    public boolean interceptBurstHeal(Ability ability) {
        if (ability == null || !ability.getData().abilityName.contains("Arlecchino_ElementalBurst"))
            return false;
        var caster = ArlecchinoReclaim48.caster(player, ability.getOwner());
        if (caster == null) return false;
        skillStarted(caster, 10965);
        // One settlement owns both the heal and the clear; late duplicate HealHP is ignored.
        return true;
    }

    public boolean blocksBurstAdd(Ability ability) {
        var caster = ArlecchinoReclaim48.caster(player, ability.getOwner());
        return caster != null
                && ability.getData().abilityName.contains("Arlecchino_ElementalBurst")
                && recentlyCompleted(caster, 1500);
    }

    public void tick() {
        synchronized (player) {
            var caster = burstCaster;
            if (caster == null) return;
            if (caster.getScene() != player.getScene()
                    || !caster.isAlive()
                    || caster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP) <= 0) {
                burstCaster = null;
                return;
            }
            long now = clock.getAsLong();
            if (now - castAt < 1000 || !(slashAt >= 0 && now - slashAt >= 100 || now - castAt >= 4000))
                return;
            float currentDebt = caster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
            float snapshot = Math.max(0, slashDebt >= 0 ? slashDebt : castDebt);
            float cleared = Math.min(Math.max(currentDebt, 0), snapshot);
            burstCaster = null;
            completedCaster = caster;
            completedAt = now;
            sync(caster, Math.max(0, currentDebt - cleared));
            player.getAbilityManager().getArlecchinoReclaim().clearForBurst(caster);
            float heal =
                    snapshot * healRatio(caster, 2)
                            + caster.getFightProperty(FightProperty.FIGHT_PROP_CUR_ATTACK) * healRatio(caster, 3);
            float bonus =
                    1
                            + caster.getFightProperty(FightProperty.FIGHT_PROP_HEAL_ADD)
                            + caster.getFightProperty(FightProperty.FIGHT_PROP_HEALED_ADD);
            if (Float.isFinite(heal) && heal > 0) caster.heal(heal * Math.max(0, bonus));
        }
    }

    private float healRatio(EntityAvatar caster, int index) {
        // ConfigTalent_Arlecchino: HealHp_Debt_Ratio=%3, HealHp_Atk_Ratio=%4.
        var skill = GameData.getAvatarSkillDataMap().get(10965);
        int group = skill == null ? 9639 : skill.getProudSkillGroupId();
        var avatar = caster.getAvatar();
        int level =
                avatar.getSkillDepot() == null ? 1 : avatar.getSkillLevelMap().getOrDefault(10965, 1);
        var proud = GameData.getProudSkillDataMap().get(group * 100 + level);
        if (proud != null && proud.getParamList() != null && proud.getParamList().length > index) {
            float value = proud.getParamList()[index];
            if (Float.isFinite(value) && value > 0) return value;
        }
        return 1.5f;
    }

    private boolean recentlyCompleted(EntityAvatar caster, long duration) {
        return completedCaster == caster
                && completedAt != Long.MIN_VALUE
                && clock.getAsLong() - completedAt < duration;
    }

    public static boolean isDebtKey(String key) {
        return "Cur_HPDebts".equals(key)
                || "_HPDebts".equals(key)
                || "_ABILITY_Cur_HPDebts".equals(key);
    }

    public static void sync(EntityAvatar caster, float debt) {
        float previous = caster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
        if (!Float.isFinite(debt)) return;
        debt =
                Math.max(0, Math.min(debt, caster.getFightProperty(FightProperty.FIGHT_PROP_MAX_HP) * 2));
        caster.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS, debt);
        for (String key : new String[] {"Cur_HPDebts", "_HPDebts"}) {
            caster.getGlobalAbilityValues().put(key, debt);
            caster.getWorld().broadcastPacket(new PacketServerGlobalValueChangeNotify(caster, key, debt));
        }
        caster
                .getWorld()
                .broadcastPacket(
                        new PacketEntityFightPropUpdateNotify(caster, FightProperty.FIGHT_PROP_CUR_HP_DEBTS));
        caster
                .getPlayer()
                .sendPacket(
                        new PacketAvatarFightPropUpdateNotify(
                                caster.getAvatar(), FightProperty.FIGHT_PROP_CUR_HP_DEBTS));
        float delta = debt - previous;
        if (delta != 0)
            caster
                    .getWorld()
                    .broadcastPacket(
                            new PacketEntityFightPropChangeReasonNotify(
                                    caster,
                                    FightProperty.FIGHT_PROP_CUR_HP_DEBTS,
                                    delta,
                                    PropChangeReason.PROP_CHANGE_REASON_ABILITY,
                                    debt == 0
                                            ? ChangeHpDebts.CHANGE_HP_DEBTS_PAYFINISH
                                            : delta > 0
                                                    ? ChangeHpDebts.CHANGE_HP_DEBTS_ADDABILiTY
                                                    : ChangeHpDebts.CHANGE_HP_DEBTS_PAY));
    }
}
