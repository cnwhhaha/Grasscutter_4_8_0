package emu.grasscutter.data.excels;

import emu.grasscutter.data.*;
import lombok.Getter;
import java.util.List;

@ResourceType(name = "InvestigationTargetConfigData.json")
@Getter
public final class InvestigationTargetData extends GameResource {
    private int id;
    private int investigationId;
    private int progress;
    private int questId;
    private int rewardId;
    private TriggerConfig triggerConfig;

    @Getter
    public static final class TriggerConfig {
        private String triggerType;
        private List<String> paramList;
    }
}
