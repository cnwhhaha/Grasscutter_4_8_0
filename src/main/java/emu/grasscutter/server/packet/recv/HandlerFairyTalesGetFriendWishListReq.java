package emu.grasscutter.server.packet.recv;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.integer;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.game.activity.FairyTalesToyExchange48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;

@Opcodes(1)
public final class HandlerFairyTalesGetFriendWishListReq extends PacketHandler {
    @Override public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = UnknownFieldSet.parseFrom(payload);
        session.send(FairyTalesToyExchange48.friendWishes(session.getPlayer(), integer(request, 5)));
    }
}
