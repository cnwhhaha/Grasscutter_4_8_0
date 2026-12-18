package emu.grasscutter.game.activity;

public class SavedActivityV64 extends PlayerActivityData {
    public int saves;

    public SavedActivityV64() {
        super(
                null, 0, 0, null, null, 0, 0, null, 0, null, 0, null, 0, null, null, null, 0, null, null,
                null);
    }

    @Override
    public void save() {
        saves++;
    }
}
