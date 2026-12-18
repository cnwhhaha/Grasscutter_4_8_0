package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PropValueOuterClass.PropValue;
import emu.grasscutter.net.proto.SetPlayerPropReqOuterClass.SetPlayerPropReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketSetPlayerPropRsp;

@Opcodes(PacketOpcodes.SetPlayerPropReq)
public class HandlerSetPlayerPropReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = SetPlayerPropReq.parseFrom(payload);
        var player = session.getPlayer();

        // This client request is used for the world-join permission toggle. It is not
        // an authorization to write arbitrary server-owned player properties.
        if (req.getPropListCount() != 1) {
            session.send(new PacketSetPlayerPropRsp(1));
            return;
        }

        var update = req.getPropList(0);
        long value = update.getValueCase() == PropValue.ValueCase.IVAL ? update.getIval() : update.getVal();
        if (update.getType() != PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE.getId()
                || update.getValueCase() != PropValue.ValueCase.IVAL
                || value < 0
                || value > 2
                || !player.setProperty(PlayerProperty.PROP_PLAYER_MP_SETTING_TYPE, (int) value)) {
            session.send(new PacketSetPlayerPropRsp(1));
            return;
        }

        player.save();
        session.send(new PacketSetPlayerPropRsp(0));
    }
}
