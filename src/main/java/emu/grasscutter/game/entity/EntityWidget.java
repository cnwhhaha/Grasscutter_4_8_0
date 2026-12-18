package emu.grasscutter.game.entity;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.GadgetBornTypeOuterClass.GadgetBornType;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;

/** A player-placed widget is a gadget; vehicle metadata prevents widget ownership lookup. */
public final class EntityWidget extends EntityGadget {
    private final Player player;
    private final int materialId;

    public EntityWidget(
            Scene scene, Player player, int materialId, int gadgetId, Position pos, Position rot) {
        super(scene, gadgetId, pos, rot);
        this.player = player;
        this.materialId = materialId;
        setOwner(player.getTeamManager().getCurrentAvatarEntity());
    }

    public Player getPlayer() {
        return player;
    }

    public int getMaterialId() {
        return materialId;
    }

    /** UI-only widget actions must acknowledge interaction rather than enter the gather path. */
    public boolean openWidgetUi(
            Player user,
            emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq request) {
        if (materialId != 220088) return false;
        var a = user.getPosition();
        var b = getPosition();
        float x = a.getX() - b.getX(), y = a.getY() - b.getY(), z = a.getZ() - b.getZ();
        if (user != player
                || user.getScene() != getScene()
                || !isInteractEnabled()
                || x * x + y * y + z * z > 25
                || !Float.isFinite(x + y + z)
                || request.getGadgetId() != 0 && request.getGadgetId() != getGadgetId()) {
            user.sendPacket(new emu.grasscutter.server.packet.send.PacketGadgetInteractRsp());
            return true;
        }
        user.sendPacket(new emu.grasscutter.server.packet.send.PacketWispCageDataNotify(user));
        user.sendPacket(
                new emu.grasscutter.server.packet.send.PacketGadgetInteractRsp(
                        this,
                        emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType.INTERACT_TYPE_UI_INTERACT,
                        request.getOpType()));
        return true;
    }

    @Override
    public SceneEntityInfo toProto() {
        var result = super.toProto().toBuilder();
        result.setGadget(
                result.getGadget().toBuilder()
                        // v70 did not force a born type; keep the client-computed placement.
                        .setBornType(GadgetBornType.GADGET_BORN_TYPE_NONE)
                        .setKPKNNJLPMFP(emu.grasscutter.game.props.EntityType.WidgetGadget.getValue())
                        .setAuthorityPeerId(player.getPeerId()));
        return result.build();
    }
}
