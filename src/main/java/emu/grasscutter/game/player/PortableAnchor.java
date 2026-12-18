package emu.grasscutter.game.player;

import dev.morphia.annotations.Entity;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.proto.AnchorPointDataOuterClass.AnchorPointData;
import lombok.Data;

@Entity
@Data
public class PortableAnchor {
    private int id;
    private int sceneId;
    private int endTime;
    private Position position;
    private Position rotation;
    private transient emu.grasscutter.game.entity.EntityGadget entity;

    public static boolean isInHome(Player player) {
        // onLogin creates and assigns the owner's HomeWorld even while in Teyvat.
        return player.getCurHomeWorld() != null && player.getCurHomeWorld().isInHome(player);
    }

    public void removeEntity() {
        if (entity != null) {
            entity.getScene().removeEntity(entity);
            entity = null;
        }
    }

    public void spawn(Player player) {
        var scene = player.getScene();
        if (!isActive()
                || scene == null
                || player.getSceneId() != sceneId
                || isInHome(player)
                || player.getWorld().isMultiplayer()
                || !emu.grasscutter.data.GameData.getGadgetDataMap().containsKey(70500004)
                || emu.grasscutter.data.GameData.getGadgetDataMap().get(70500004).getJsonName() == null)
            return;
        if (entity != null
                && entity.getScene() == scene
                && scene.getEntityById(entity.getId()) == entity) return;
        removeEntity();
        entity =
                new emu.grasscutter.game.entity.EntityGadget(
                        scene, 70500004, position.clone(), rotation.clone());
        scene.addEntity(entity);
    }

    public PortableAnchor() {}

    public PortableAnchor(int id, int sceneId, Position position, Position rotation, int endTime) {
        this.id = id;
        this.sceneId = sceneId;
        this.position = position.clone();
        this.rotation = rotation.clone();
        this.endTime = endTime;
    }

    public boolean isActive() {
        return endTime > System.currentTimeMillis() / 1000L && position != null && rotation != null;
    }

    public AnchorPointData toProto() {
        return AnchorPointData.newBuilder()
                .setAnchorPointId(id)
                .setSceneId(sceneId)
                .setEndTime(endTime)
                .setPos(position.toProto())
                .setRot(rotation.toProto())
                .build();
    }
}
