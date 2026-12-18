package emu.grasscutter.game.entity.gadget;

import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;
import emu.grasscutter.scripts.constants.ScriptGadgetState;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;

/** The shipped ViewPoint.lua completes the interaction by setting GearAction1. */
public final class GadgetViewPoint extends GadgetContent {
    public GadgetViewPoint(EntityGadget gadget) {
        super(gadget);
        var host = gadget.getScene().getWorld().getHost();
        if (host != null
                && host.getCodex()
                        .hasVisitedViewpoint(
                                gadget.getScene().getId(), gadget.getGroupId(), gadget.getConfigId()))
            gadget.setState(ScriptGadgetState.GearAction1);
    }

    public void activate(Player player) {
        var gadget = getGadget();
        player
                .getCodex()
                .visitViewpoint(gadget.getScene().getId(), gadget.getGroupId(), gadget.getConfigId());
        gadget.updateState(ScriptGadgetState.GearAction1);
    }

    @Override
    public boolean onInteract(Player player, GadgetInteractReq req) {
        activate(player);
        player.sendPacket(
                new PacketGadgetInteractRsp(getGadget(), InteractType.INTERACT_TYPE_VIEW, req.getOpType()));
        return false;
    }

    @Override
    public void onBuildProto(SceneGadgetInfo.Builder info) {}
}
