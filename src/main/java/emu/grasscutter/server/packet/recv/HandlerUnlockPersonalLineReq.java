package emu.grasscutter.server.packet.recv;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.quest.PersonalLineProgress;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.UnlockPersonalLineReqOuterClass.UnlockPersonalLineReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketUnlockPersonalLineRsp;

@Opcodes(PacketOpcodes.UnlockPersonalLineReq)
public class HandlerUnlockPersonalLineReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = UnlockPersonalLineReq.parseFrom(payload);
        var data = GameData.getPersonalLineDataMap().get(req.getPersonalLineId());
        if (data == null) {
            session.send(new PacketUnlockPersonalLineRsp(req.getPersonalLineId(), Retcode.RET_FAIL));
            return;
        }

        var player = session.getPlayer();
        synchronized (player) {
            if (PersonalLineProgress.isStarted(player, data) || PersonalLineProgress.isFinished(player, data)) {
                session.send(new PacketUnlockPersonalLineRsp(data.getId(), Retcode.RET_PERSONAL_LINE_NOT_OPEN));
                return;
            }
            var lock = PersonalLineProgress.lock(player, data);
            if (lock != null) {
                session.send(new PacketUnlockPersonalLineRsp(data.getId(),
                        lock.getLockReasonValue() == 0 ? Retcode.RET_PLAYER_LEVEL_LESS_THAN
                                : Retcode.RET_PERSONAL_LINE_PRE_QUEST_NOT_FINISH));
                return;
            }
            if (player.getLegendaryKey() < 1) {
                session.send(new PacketUnlockPersonalLineRsp(data.getId(), Retcode.RET_LEGENDARY_KEY_NOT_ENOUGH));
                return;
            }
            player.useLegendaryKey(1);
            player.addPersonalLine(data.getId());
            player.save();
            session.send(new PacketUnlockPersonalLineRsp(data.getId(), 1, data.getChapterId()));
        }
    }
}
