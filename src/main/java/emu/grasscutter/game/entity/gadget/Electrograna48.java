package emu.grasscutter.game.entity.gadget;

import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;

/** Thunder Sakura boughs grant the original timed team buff; the bough is reusable. */
public final class Electrograna48 {
    private Electrograna48() {}

    public static boolean isBough(int gadgetId) {
        return gadgetId == 70330064 || gadgetId == 70330137;
    }

    public static boolean interact(Player player, EntityGadget gadget, GadgetInteractReq request) {
        if (!isBough(gadget.getGadgetId())) return false;
        if (player.getScene() != gadget.getScene()
                || !gadget.isInteractEnabled()
                || emu.grasscutter.utils.Utils.getDist(gadget.getPosition(), player.getPosition()) > 10
                || gadget.getState() == 202
                || gadget.getState() == 203) {
            player.sendPacket(new PacketGadgetInteractRsp());
            return true;
        }
        // Unupgraded boughs grant level 1. A loaded gadget chain can raise that level.
        float chain = gadget.getGlobalAbilityValues().getOrDefault("_GADGET_CHAIN_LEVEL", 1f);
        int level = Float.isFinite(chain) ? Math.max(1, Math.min(15, (int) chain)) : 1;
        if (player.getBuffManager().addBuff(500300 + level)) {
            player.sendPacket(
                    new PacketGadgetInteractRsp(
                            gadget, InteractType.INTERACT_TYPE_NONE, request.getOpType()));
        } else {
            player.sendPacket(new PacketGadgetInteractRsp());
        }
        return true;
    }
}
