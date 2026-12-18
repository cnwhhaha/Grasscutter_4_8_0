package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityPlayOpenAnimNotifyOuterClass.ActivityPlayOpenAnimNotify;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.ActivityPlayOpenAnimNotify)
public final class HandlerActivityPlayOpenAnimNotify extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var notification = ActivityPlayOpenAnimNotify.parseFrom(payload);
        session.getPlayer().getActivityManager().markOpenAnimationPlayed(notification.getActivityId());
    }
}
