package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetDailyDungeonEntryInfoReqOuterClass;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGetDailyDungeonEntryInfoRsp;

@Opcodes(PacketOpcodes.GetDailyDungeonEntryInfoReq)
public class HandlerGetDailyDungeonEntryInfoReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = GetDailyDungeonEntryInfoReqOuterClass.GetDailyDungeonEntryInfoReq.parseFrom(payload);

        int sceneId = req.getSceneId();
        // The handbook can request the default world while the player is in a subscene.
        if ((sceneId <= 1 || sceneId >= 2000 && sceneId < 2400
                || emu.grasscutter.data.GameData.getSceneDataMap().containsKey(sceneId))
                && emu.grasscutter.data.GameData.getDungeonEntryDataMap().values().stream()
                    .noneMatch(d -> d.isShowInAdvHandbook() && d.getSceneId() == req.getSceneId()))
            sceneId = 0;
        session.send(new PacketGetDailyDungeonEntryInfoRsp(session.getPlayer(), sceneId));
    }
}
