package emu.grasscutter.game.home;

import emu.grasscutter.game.avatar.Avatar;

/** Keeps appearance tests independent of housing persistence and network sessions. */
public class CosmeticsTestHome extends GameHome {
    public int changes;

    public CosmeticsTestHome() {
        super(null, 0L, null, 0, 0, 0, 0, 0, 0, null, null, null, null, 0, null, null);
    }

    @Override public void onPlayerChangedAvatarCostume(Avatar avatar) { changes++; }
}
