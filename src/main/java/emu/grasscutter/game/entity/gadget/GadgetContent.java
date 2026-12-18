package emu.grasscutter.game.entity.gadget;

import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.MaterialType;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;

public abstract class GadgetContent {
    private final EntityGadget gadget;

    public GadgetContent(EntityGadget gadget) {
        this.gadget = gadget;
    }

    public EntityGadget getGadget() {
        return gadget;
    }

    public int getItemId() {
        return 0;
    }

    public VisionType getInteractDisappearType() {
        var item=GameData.getItemDataMap().get(getItemId());
        return item != null && item.getMaterialType() == MaterialType.MATERIAL_ELEM_CRYSTAL
                ? VisionType.VISION_TYPE_PICKUP : VisionType.VISION_TYPE_DIE;
    }

    public abstract boolean onInteract(Player player, GadgetInteractReq req);

    public abstract void onBuildProto(SceneGadgetInfo.Builder gadgetInfo);
}
