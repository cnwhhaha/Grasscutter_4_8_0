package emu.grasscutter.game.home;

/** Persistence sink for offline home tests; never connects to a player's database. */
public class SavedHomeV60 extends GameHome {
    public int saves;

    public SavedHomeV60() {
        super(null, 3333, null, 1, 0, 0, 0, 0, 0, null, null, null, null, 0, null, null);
    }

    @Override
    public void save() {
        saves++;
    }
}
