package emu.grasscutter.data.excels.reliquary;

import emu.grasscutter.game.props.FightProperty;

/** Server roll defaults for client resource packs that omit reliquary substat weights. */
final class RelicWeightDefaults {
    static final int UPGRADE_WEIGHT = 2500;

    private RelicWeightDefaults() {}

    static int affix(FightProperty prop) {
        if (prop == null) return 0;
        // Same fallback ratios as AstaPS: flat stats : percent/ER/EM : crit = 6 : 4 : 3.
        return switch (prop) {
            case FIGHT_PROP_HP, FIGHT_PROP_ATTACK, FIGHT_PROP_DEFENSE -> 150;
            case FIGHT_PROP_HP_PERCENT,
                    FIGHT_PROP_ATTACK_PERCENT,
                    FIGHT_PROP_DEFENSE_PERCENT,
                    FIGHT_PROP_CHARGE_EFFICIENCY,
                    FIGHT_PROP_ELEMENT_MASTERY -> 100;
            case FIGHT_PROP_CRITICAL, FIGHT_PROP_CRITICAL_HURT -> 75;
            default -> 1;
        };
    }
}
