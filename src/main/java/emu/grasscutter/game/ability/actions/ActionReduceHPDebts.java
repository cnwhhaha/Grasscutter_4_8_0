package emu.grasscutter.game.ability.actions;

import com.google.protobuf.ByteString;
import emu.grasscutter.data.binout.AbilityModifier.AbilityModifierAction;
import emu.grasscutter.game.ability.*;
import emu.grasscutter.game.entity.*;

@AbilityAction(AbilityModifierAction.Type.ReduceHPDebts)
public final class ActionReduceHPDebts extends AbilityActionHandler {
    @Override
    public boolean execute(
            Ability ability, AbilityModifierAction action, ByteString data, GameEntity target) {
        var owner = ArlecchinoReclaim48.caster(ability.getPlayerOwner(), ability.getOwner());
        if (owner != null
                && (ability.getData().abilityName.equals("Avatar_Arlecchino_HealToHpDebts")
                        || ability.getData().abilityName.equals(ArlecchinoBondOfLife48.NORMAL_REDUCE))) {
            // The confirmed normal hit in Scene owns the 30ms ICD; never spend twice.
            return true;
        }
        return false;
    }
}
