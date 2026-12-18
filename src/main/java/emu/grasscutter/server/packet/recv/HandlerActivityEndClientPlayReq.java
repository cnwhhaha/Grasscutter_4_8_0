package emu.grasscutter.server.packet.recv;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.ClientPlayMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(552)
public final class HandlerActivityEndClientPlayReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = UnknownFieldSet.parseFrom(payload);
        Grasscutter.getLogger().info(
                "[ClientPlay] UID {} received end activity {} type {} level {} cancel {} bird statistics {}",
                session.getPlayer().getUid(), ClientPlayMessages48.integer(request, 5),
                ClientPlayMessages48.integer(request, 6), ClientPlayMessages48.integer(request, 9),
                ClientPlayMessages48.integer(request, 4), request.getField(1900).getLengthDelimitedList().size());
        var manager = session.getPlayer().getActivityClientPlayManager();
        var reply = manager.end(request);
        Grasscutter.getLogger().info("[ClientPlay] UID {} activity {} type {} level {} cancel {} end retcode {}",
                session.getPlayer().getUid(), ClientPlayMessages48.integer(request, 5),
                ClientPlayMessages48.integer(request, 6), ClientPlayMessages48.integer(request, 9),
                ClientPlayMessages48.integer(request, 4),
                ClientPlayMessages48.integer(UnknownFieldSet.parseFrom(reply.getData()), 11));
        session.send(reply);
        if (ClientPlayMessages48.integer(UnknownFieldSet.parseFrom(reply.getData()), 11) == 0) {
            manager.sendActivityUpdate();
        }
    }
}
