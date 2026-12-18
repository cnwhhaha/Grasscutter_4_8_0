package emu.grasscutter.net.proto48;

import com.google.protobuf.CodedOutputStream;
import emu.grasscutter.game.player.Player;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** The older generated widget API omits the 4.8 crystal-fly trap state. */
public final class WispCageMessages48 {
    public static final int MODEL_ALL_WIDGET_FIELD = 60002;

    private WispCageMessages48() {}

    public static byte[] data(Player player) {
        var entity = player.getWidgetGadgets48().find(220088);
        if (entity == null
                || entity.getScene() != player.getScene()
                || entity.getScene().getEntityById(entity.getId()) != entity) return new byte[0];
        try {
            var bytes = new ByteArrayOutputStream();
            var out = CodedOutputStream.newInstance(bytes);
            out.writeByteArray(6, entity.getPosition().toProto().toByteArray());
            out.writeByteArray(9, entity.getRotation().toProto().toByteArray());
            out.writeUInt32(11, entity.getId());
            out.writeUInt32(14, entity.getScene().getId());
            out.writeUInt32(15, 1); // WISP_CAGE_STATE_CREATED; no materials delivered yet.
            out.flush();
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
