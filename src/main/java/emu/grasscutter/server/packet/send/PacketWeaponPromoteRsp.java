package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.WeaponPromoteRspOuterClass.WeaponPromoteRsp;

public class PacketWeaponPromoteRsp extends BasePacket {

    public PacketWeaponPromoteRsp(long targetGuid, int retcode) {
        super(PacketOpcodes.WeaponPromoteRsp);
        setData(WeaponPromoteRsp.newBuilder().setTargetWeaponGuid(targetGuid).setRetcode(retcode));
    }

    public PacketWeaponPromoteRsp(GameItem item, int oldPromoteLevel) {
        super(PacketOpcodes.WeaponPromoteRsp);

        WeaponPromoteRsp proto =
                WeaponPromoteRsp.newBuilder()
                        .setTargetWeaponGuid(item.getGuid())
                        .setCurPromoteLevel(item.getPromoteLevel())
                        .setOldPromoteLevel(oldPromoteLevel)
                        .build();

        this.setData(proto);
    }
}
