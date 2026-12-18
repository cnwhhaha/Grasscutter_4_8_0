package emu.grasscutter.game.ability;

import com.google.protobuf.ByteString;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.AbilityData;
import emu.grasscutter.data.binout.AbilityModifier;
import emu.grasscutter.game.ability.actions.ActionAddHPDebts;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.utils.Utils;
import java.util.*;

/** Reclaim Blood-Debt Directives on the original caster, including client-owned bullets. */
public final class ArlecchinoReclaim48 {
    private final Player player;
    private final java.util.function.LongSupplier clock;

    private record Mark(EntityMonster target, long time, int level) {}

    private final Map<Integer, Mark> marks = new LinkedHashMap<>();
    private final Set<Integer> reclaimed = new HashSet<>();
    private EntityAvatar roundCaster;
    private long roundStart;
    private float grantedRatio;

    public void clearForBurst(EntityAvatar caster) {
        synchronized (player) {
            if (roundCaster != caster) return;
            reclaimed.addAll(marks.keySet());
            marks.clear();
        }
    }

    public ArlecchinoReclaim48(Player player) {
        this(player, System::currentTimeMillis);
    }

    public ArlecchinoReclaim48(Player player, java.util.function.LongSupplier clock) {
        this.player = player;
        this.clock = clock;
    }

    public void skillStarted(EntityAvatar caster, int skillId) {
        synchronized (player) {
            if (caster(player, caster) == null) return;
            // The charged skill succeeds even when it hits no target. Reclaiming nearby
            // directives must not depend on a subsequent combat-hit/child-modifier packet.
            if (skillId == 10961) {
                var extra = GameData.getAbilityData("Avatar_Arlecchino_ExtraAttack");
                if (extra != null)
                    onModifierAdded(
                            caster,
                            null,
                            extra,
                            "Arlecchino_Clear_HPDebtsMark_Handler",
                            extra.modifiers.get("Arlecchino_Clear_HPDebtsMark_Handler"),
                            caster.getId());
                return;
            }
            // 10963 is the strike within the same elemental skill, not a new cast.
            // Resetting here discarded marks already recorded for 10962.
            if (skillId != 10962) return;
            roundCaster = caster;
            roundStart = clock.getAsLong();
            grantedRatio = 0;
            marks.clear();
            reclaimed.clear();
        }
    }

    public void combatHit(emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult hit) {
        synchronized (player) {
            if (player.getScene() == null) return;
            var attacker = player.getScene().getEntityById(hit.getAttackerId());
            var caster = caster(player, attacker);
            if (caster == null) return;
            int id = hit.getAbilityIdentifier().getInstancedAbilityId();
            Ability source =
                    attacker != null && id > 0 && id <= attacker.getInstancedAbilities().size()
                            ? attacker.getInstancedAbilities().get(id - 1)
                            : null;
            String name = source == null ? "" : source.getData().abilityName;
            String animation = hit.getAnimEventId();
            boolean elementalArt =
                    name.startsWith("Avatar_Arlecchino_ElementalArt")
                            || animation.contains("ElementalArt")
                            || animation.contains("Elemental_Art");
            if (elementalArt
                    && player.getScene().getEntityById(hit.getDefenseId()) instanceof EntityMonster target) {
                if (roundCaster != caster || clock.getAsLong() - roundStart > 30000)
                    skillStarted(caster, 10962);
                if (clock.getAsLong() - roundStart <= 2500
                        && marks.size() < 10
                        && !reclaimed.contains(target.getId()))
                    marks.putIfAbsent(
                            target.getId(),
                            new Mark(
                                    target,
                                    clock.getAsLong(),
                                    caster.getAvatar().getCoreProudSkillLevel() >= 2 ? 2 : 1));
            } else if ("ExtraAttack".equals(animation) || "ExtraAttack_Plus".equals(animation)) {
                var data = GameData.getAbilityData("Avatar_Arlecchino_ExtraAttack");
                if (data != null)
                    onModifierAdded(
                            caster,
                            source,
                            data,
                            "Arlecchino_Clear_HPDebtsMark_Handler",
                            data.modifiers.get("Arlecchino_Clear_HPDebtsMark_Handler"),
                            caster.getId());
            }
        }
    }

    public void onModifierAdded(
            GameEntity recipient,
            Ability ability,
            AbilityData data,
            String name,
            AbilityModifier modifier,
            int applierId) {
        synchronized (player) {
            if (data == null || !data.abilityName.startsWith("Avatar_Arlecchino_")) return;
            if (recipient instanceof EntityClientGadget gadget && gadget.getOwner() != player) return;

            var caster = caster(player, ability == null ? null : ability.getOwner());
            if (caster == null) caster = caster(player, recipient);
            if (caster == null && player.getScene() != null)
                caster = caster(player, player.getScene().getEntityById(applierId));
            if (caster == null
                    && roundCaster != null
                    && roundCaster.getScene() == player.getScene()
                    && clock.getAsLong() - roundStart < 30000
                    && applierId == 0
                    && ability == null) caster = roundCaster;
            if (caster == null) return;

            long now = clock.getAsLong();
            if ("UNIQUE_Avatar_Arlecchino_HPDebtsMark_Handler_OnMonster".equals(name)
                    && recipient instanceof EntityMonster monster
                    && roundCaster == caster) {
                if (marks.size() < 10 || marks.containsKey(monster.getId()))
                    marks.put(
                            monster.getId(),
                            new Mark(monster, now, caster.getAvatar().getCoreProudSkillLevel() >= 2 ? 2 : 1));
                reclaimed.remove(monster.getId());
                return;
            }
            // AstaPS keeps a caster-owned mark ledger because client-only predicates may not
            // emit the child AddHPDebts action. Use only actually observed marks in this scene.
            if ("Arlecchino_Clear_HPDebtsMark_Handler".equals(name) && roundCaster == caster) {
                var extra = GameData.getAbilityData("Avatar_Arlecchino_ExtraAttack");
                if (extra == null) return;
                for (var entry : List.copyOf(marks.entrySet())) {
                    var mark = entry.getValue();
                    if (mark.target.getScene() != player.getScene() || now - mark.time > 30000) {
                        marks.remove(entry.getKey());
                        continue;
                    }
                    if (Utils.getDist(mark.target.getPosition(), caster.getPosition()) > 40) continue;
                    int level =
                            mark.level == 2
                                            || caster.getAvatar().getPromoteLevel() >= 1 && now - mark.time >= 5000
                                    ? 2
                                    : 1;
                    var grant =
                            extra.modifiers.get("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_" + level);
                    if (grant != null) grant(caster, new Ability(extra, caster, player), grant, true);
                    marks.remove(entry.getKey());
                    reclaimed.add(entry.getKey());
                }
                return;
            }
            if (!"Avatar_Arlecchino_ExtraAttack".equals(data.abilityName)
                    || !("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_1".equals(name)
                            || "UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_2".equals(name))) return;
            if (reclaimed.contains(recipient.getId())) return;
            if (roundCaster == caster && marks.remove(recipient.getId()) != null)
                reclaimed.add(recipient.getId());

            var castAbility =
                    ability != null && ability.getOwner() == caster
                            ? ability
                            : new Ability(data, caster, player);
            grant(caster, castAbility, modifier, roundCaster == caster);
        }
    }

    private void grant(
            EntityAvatar caster, Ability castAbility, AbilityModifier modifier, boolean limited) {
        if (modifier.onAdded == null) return;
        synchronized (caster) {
            for (var action : modifier.onAdded) {
                if (action == null || action.type != AbilityModifier.AbilityModifierAction.Type.AddHPDebts)
                    continue;
                float ratio = action.ratio.get(castAbility);
                if (limited) {
                    ratio = Math.min(ratio, Math.max(0, 1.3f - grantedRatio));
                    grantedRatio += ratio;
                }
                var applied = new AbilityModifier.AbilityModifierAction();
                applied.ratio = new emu.grasscutter.data.common.DynamicFloat(ratio);
                new ActionAddHPDebts().execute(castAbility, applied, ByteString.EMPTY, caster);
            }
        }
    }

    public static EntityAvatar caster(Player player, GameEntity entity) {
        var visited = new HashSet<Integer>();
        while (entity instanceof EntityClientGadget gadget && visited.add(entity.getId())) {
            if (gadget.getOwner() != player || gadget.getScene() != player.getScene()) return null;
            entity = gadget.getScene().getEntityById(gadget.getOwnerEntityId());
        }
        return entity instanceof EntityAvatar avatar
                        && avatar.getAvatar() != null
                        && avatar.getAvatar().getAvatarId() == 10000096
                        && avatar.getPlayer() == player
                        && avatar.getScene() == player.getScene()
                ? avatar
                : null;
    }
}
