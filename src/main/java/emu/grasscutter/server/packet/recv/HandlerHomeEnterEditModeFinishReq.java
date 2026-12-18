package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.home.HomeScene;
import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketHomeEnterEditModeFinishRsp;

@Opcodes(PacketOpcodes.HomeEnterEditModeFinishReq)
public class HandlerHomeEnterEditModeFinishReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        /*
         * This packet is about the edit mode
         */

        var player = session.getPlayer();
        var world = player.getCurHomeWorld();
        if (!(player.getScene() instanceof HomeScene scene)
                || world == null
                || player.getWorld() != world
                || world.getHost().getUid() != player.getUid()
                || !player.isInEditMode()) {
            session.send(new PacketHomeEnterEditModeFinishRsp(Retcode.RET_FAIL_VALUE));
            return;
        }
        scene.onEnterEditModeFinish();

        session.send(new PacketHomeEnterEditModeFinishRsp());
    }
}
