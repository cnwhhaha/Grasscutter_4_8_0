package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.LaunchFireworksReqOuterClass.LaunchFireworksReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.LaunchFireworksReq)
public class HandlerLaunchFireworksReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = LaunchFireworksReq.parseFrom(payload);
        // Widget metadata must reach the owner before its FireworksLauncherMixin can resolve the
        // launcher. Older servers spawned it as a vehicle and dropped WidgetGadgetDataNotify.
        var player = session.getPlayer();
        if (player.getWidgetGadgets48().find(220047) == null) {
            var result = player.getWidgetGadgets48().use(
                    emu.grasscutter.net.proto.WidgetDoBagReqOuterClass.WidgetDoBagReq.newBuilder()
                            .setMaterialId(220047).build());
            if (result != emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_SUCC) return;
        }
        player.getWidgetGadgets48().sync();
        session.send(new PacketFireworksLaunchDataNotify(req.getSchemeData()));
        session.send(new PacketLaunchFireworksRsp());
    }
}
