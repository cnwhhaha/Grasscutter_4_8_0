package emu.grasscutter.net.proto48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import emu.grasscutter.game.player.Player;
import java.util.Set;

/** Verified 4.8 client scene-100 activity points absent from the newer server export. */
public final class FairyTalesNavigation48 {
    private FairyTalesNavigation48() {}

    public static Set<Integer> visibleClientPoints(Player player, int sceneId) {
        if (sceneId != 100 || GAME_OPTIONS.questing.enabled || player == null
                || player.getActivityManager() == null
                || !player.getActivityManager().isActivityOpen(2032)
                || !player.getActivityManager().isActivityActive(2032)
                || player.getActivityManager().getOpenDay(2032) < 4) return Set.of();
        // PC 4.8 scene100_point, asset 84ab819d / PathID 30339:
        // 25 is the combat entry; 27 is the Flyppy Hat entry beside NPC30603.
        // 4801/4802 are icon types and must never be used as point IDs.
        return Set.of(25, 27);
    }
}
