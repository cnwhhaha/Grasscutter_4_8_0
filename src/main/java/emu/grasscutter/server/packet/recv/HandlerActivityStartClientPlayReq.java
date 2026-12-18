package emu.grasscutter.server.packet.recv;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.net.packet.*;
import static emu.grasscutter.net.proto48.ClientPlayMessages48.integer;
import emu.grasscutter.server.game.GameSession;

@Opcodes(3703)
public final class HandlerActivityStartClientPlayReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = UnknownFieldSet.parseFrom(payload);
        var reply = session.getPlayer().getActivityClientPlayManager().start(request);
        Grasscutter.getLogger().info("[ClientPlay] UID {} activity {} type {} level {} start retcode {}",
                session.getPlayer().getUid(), integer(request, 11), integer(request, 4), integer(request, 14),
                integer(UnknownFieldSet.parseFrom(reply.getData()), 7));
        session.send(reply);
    }
}
