package emu.grasscutter.data.excels.reliquary;

import com.google.gson.annotations.SerializedName;
import emu.grasscutter.data.*;
import emu.grasscutter.game.props.FightProperty;
import lombok.Getter;

@ResourceType(name = "ReliquaryAffixExcelConfigData.json")
@Getter
public class ReliquaryAffixData extends GameResource {
    @Getter(onMethod_ = @Override)
    private int id;

    private int depotId;
    private int groupId;

    @SerializedName("propType")
    private FightProperty fightProp;

    private float propValue;

    @Getter(lombok.AccessLevel.NONE)
    private Integer weight;

    @Getter(lombok.AccessLevel.NONE)
    private Integer upgradeWeight;

    public int getWeight() {
        return weight == null ? 0 : weight;
    }

    public int getUpgradeWeight() {
        return upgradeWeight == null ? 0 : upgradeWeight;
    }

    @Override
    public void onLoad() {
        if (weight == null) weight = RelicWeightDefaults.affix(fightProp);
        if (upgradeWeight == null) upgradeWeight = RelicWeightDefaults.UPGRADE_WEIGHT;
    }
}
