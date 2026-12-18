package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AbilityChangeNotifyOuterClass.AbilityChangeNotify;
import emu.grasscutter.net.proto.AbilityControlBlockOuterClass.AbilityControlBlock;

public class PacketAbilityChangeNotify extends BasePacket {

    public PacketAbilityChangeNotify(EntityAvatar entity) {
        this(entity.getId(), entity.getAbilityControlBlock());
    }

    public PacketAbilityChangeNotify(int entityId, AbilityControlBlock abilities) {
        super(PacketOpcodes.AbilityChangeNotify, true);

        AbilityChangeNotify proto =
                AbilityChangeNotify.newBuilder()
                        .setEntityId(entityId)
                        .setAbilityControlBlock(abilities)
                        .build();

        this.setData(proto);
    }
}
