package emu.grasscutter.data.excels;

import emu.grasscutter.data.*;
import lombok.Getter;

@Getter
@ResourceType(name = "DailyTaskLevelExcelConfigData.json")
public class DailyTaskLevelData extends GameResource {
    private int ID;
    private int minPlayerLevel;
    private int maxPlayerLevel;
    private int scorePreviewRewardId;

    @Override
    public int getId() {
        return ID;
    }
}
