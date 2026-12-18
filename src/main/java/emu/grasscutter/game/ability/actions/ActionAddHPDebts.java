package emu.grasscutter.game.ability.actions;

import com.google.protobuf.ByteString;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.binout.AbilityModifier;
import emu.grasscutter.game.ability.Ability;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.entity.GameEntity;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.net.proto.ChangeHpDebtsOuterClass;
import emu.grasscutter.net.proto.PropChangeReasonOuterClass;
import emu.grasscutter.server.packet.send.PacketEntityFightPropChangeReasonNotify;
import emu.grasscutter.server.packet.send.PacketEntityFightPropUpdateNotify;
import emu.grasscutter.server.packet.send.PacketServerGlobalValueChangeNotify;

@AbilityAction(value = AbilityModifier.AbilityModifierAction.Type.AddHPDebts)
public final class ActionAddHPDebts extends AbilityActionHandler {
    @Override
    public boolean execute(
            Ability ability,
            AbilityModifier.AbilityModifierAction action,
            ByteString abilityData,
            GameEntity target) {
        if ("Caster".equals(action.target) && !(target instanceof EntityAvatar)) {
            var caster = emu.grasscutter.game.ability.ArlecchinoReclaim48.caster(
                    ability.getPlayerOwner(), ability.getOwner());
            if (caster != null) target = caster;
        }
        float debt =
                action.ratio.get(ability) * target.getFightProperty(FightProperty.FIGHT_PROP_MAX_HP);
        if (!Float.isFinite(debt) || target.getFightProperty(FightProperty.FIGHT_PROP_MAX_HP) <= 0)
            return false;

        if (target instanceof EntityAvatar) {
            var avatar = (EntityAvatar) target;
            if (avatar.getAvatar().getAvatarId() == 10000096) {
                synchronized (avatar.getPlayer()) {
                    var bond = avatar.getPlayer().getAbilityManager().getArlecchinoBondOfLife();
                    if (!bond.blocksBurstAdd(ability))
                        emu.grasscutter.game.ability.ArlecchinoBondOfLife48.sync(avatar,
                                avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS) + debt);
                }
                return true;
            }
            float curDebt = target.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
            float newDebt = curDebt + debt;
            if (newDebt < 0) {
                newDebt = 0;
            } else if (newDebt > 2 * target.getFightProperty(FightProperty.FIGHT_PROP_MAX_HP)) {
                newDebt = 2 * target.getFightProperty(FightProperty.FIGHT_PROP_MAX_HP);
            }
            float changeDebt = newDebt - curDebt;
            if (changeDebt == 0) return true;
            target.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS, newDebt);
            if (((EntityAvatar) target).getAvatar().getAvatarId() == 10000096) {
                for (String key : new String[] {"Cur_HPDebts", "_HPDebts"}) {
                    target.getGlobalAbilityValues().put(key, newDebt);
                    target.getWorld().broadcastPacket(new PacketServerGlobalValueChangeNotify(target, key, newDebt));
                }
            }
            target
                    .getWorld()
                    .broadcastPacket(
                            new PacketEntityFightPropUpdateNotify(target, FightProperty.FIGHT_PROP_CUR_HP_DEBTS));
            if (changeDebt != 0) {
                if (newDebt == 0) {
                    target
                            .getWorld()
                            .broadcastPacket(
                                    new PacketEntityFightPropChangeReasonNotify(
                                            target,
                                            FightProperty.FIGHT_PROP_CUR_HP_DEBTS,
                                            changeDebt,
                                            PropChangeReasonOuterClass.PropChangeReason.PROP_CHANGE_REASON_ABILITY,
                                            ChangeHpDebtsOuterClass.ChangeHpDebts.CHANGE_HP_DEBTS_PAYFINISH));
                } else if (changeDebt > 0) {
                    target
                            .getWorld()
                            .broadcastPacket(
                                    new PacketEntityFightPropChangeReasonNotify(
                                            target,
                                            FightProperty.FIGHT_PROP_CUR_HP_DEBTS,
                                            changeDebt,
                                            PropChangeReasonOuterClass.PropChangeReason.PROP_CHANGE_REASON_ABILITY,
                                            ChangeHpDebtsOuterClass.ChangeHpDebts.CHANGE_HP_DEBTS_ADDABILiTY));
                } else if (changeDebt < 0) {
                    target
                            .getWorld()
                            .broadcastPacket(
                                    new PacketEntityFightPropChangeReasonNotify(
                                            target,
                                            FightProperty.FIGHT_PROP_CUR_HP_DEBTS,
                                            changeDebt,
                                            PropChangeReasonOuterClass.PropChangeReason.PROP_CHANGE_REASON_ABILITY,
                                            ChangeHpDebtsOuterClass.ChangeHpDebts.CHANGE_HP_DEBTS_PAY));
                }
            }
        } else {
            Grasscutter.getLogger().warn("[ActionAddHPDebts] CANNOT ADD HP DEBT TO NON AVATAR ENTITY");
            return false;
        }
        return true;
    }
}
