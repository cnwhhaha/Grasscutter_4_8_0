package emu.grasscutter.game.entity.gadget;

import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.OfferingInfoOuterClass.OfferingInfo;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;

public final class GadgetFountain48 extends GadgetContent {
    public GadgetFountain48(EntityGadget gadget) {
        super(gadget);
    }

    @Override
    public void onBuildProto(SceneGadgetInfo.Builder info) {
        info.setOfferingInfo(OfferingInfo.newBuilder().setOfferingId(7));
    }

    @Override
    public boolean onInteract(Player player, GadgetInteractReq request) {
        if (FountainOffering48.canInteract(player, 7)) {
            FountainOffering48.interact(player, 7);
            player.sendPacket(
                    new PacketGadgetInteractRsp(getGadget(), InteractType.INTERACT_TYPE_UI_INTERACT));
        }
        return false;
    }
}
