package emu.grasscutter.data.excels;

import emu.grasscutter.data.*;
import lombok.Getter;

@ResourceType(name = "InvestigationConfigData.json")
@Getter
public final class InvestigationData extends GameResource {
    private int id;
    private int unlockLevel;
    private int rewardId;
    private String investigationType;

    /** The experience and preparation chapters are unlocked by adventure rank. */
    public boolean isRankChapter() {
        return investigationType == null || "INVESTIGATION_NORMAL".equals(investigationType)
                || "INVESTIGATION_EDCATION".equals(investigationType);
    }
}
