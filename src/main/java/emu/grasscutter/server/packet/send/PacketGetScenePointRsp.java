package emu.grasscutter.server.packet.send;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetScenePointRspOuterClass.GetScenePointRsp;

public class PacketGetScenePointRsp extends BasePacket {

    public PacketGetScenePointRsp(Player player, int sceneId) {
        super(PacketOpcodes.GetScenePointRsp);

        GetScenePointRsp.Builder p = GetScenePointRsp.newBuilder().setSceneId(sceneId);
        var visible = emu.grasscutter.game.player.ScenePointUnlocks.visiblePoints(player, sceneId);

        if (GameData.getScenePointIdList().size() == 0) {
            for (int i = 1; i < 1000; i++) {
                visible.add(i);
            }
        }
        p.addAllUnlockedPointList(visible);
        p.addAllUnhidePointList(visible);

        if (sceneId == 48000) {
            for (var entry : GameData.getScenePointEntryMap().values()) {
                if (entry.getSceneId() != sceneId || !entry.getPointData().isUnlocked()) continue;
                int id = entry.getPointData().getId();
                if (!p.getUnlockedPointListList().contains(id)) p.addUnlockedPointList(id);
                if (!p.getUnhidePointListList().contains(id)) p.addUnhidePointList(id);
            }
        }

        // The shipped scene point table predates this 4.8 activity entry. The client
        // knows point 1344, but cannot navigate to it while it is hidden server-side.
        if (sceneId == 3
                && !emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled
                && player.getActivityManager() != null
                && player.getActivityManager().isActivityOpen(5202)) {
            if (!p.getUnlockedPointListList().contains(1344)) p.addUnlockedPointList(1344);
            if (!p.getUnhidePointListList().contains(1344)) p.addUnhidePointList(1344);
        }
        for (int point :
                emu.grasscutter.net.proto48.FairyTalesNavigation48.visibleClientPoints(player, sceneId)) {
            if (!p.getUnlockedPointListList().contains(point)) p.addUnlockedPointList(point);
            if (!p.getUnhidePointListList().contains(point)) p.addUnhidePointList(point);
        }

        var areas = new java.util.TreeSet<>(player.getUnlockedSceneAreas(sceneId));
        for (int i = 1; i < 9; i++) areas.add(i);
        p.addAllUnlockAreaList(areas);

        this.setData(p);
    }
}
