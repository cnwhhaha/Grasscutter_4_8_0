package emu.grasscutter.game.achievement;

import java.util.ArrayList;
import java.util.HashMap;

public class SavedAchievementsV64 extends Achievements {
    public int saves;

    public SavedAchievementsV64() {
        super(null, 0, null, new HashMap<>(), 0, new ArrayList<>());
    }

    @Override
    public void save() {
        saves++;
    }
}
