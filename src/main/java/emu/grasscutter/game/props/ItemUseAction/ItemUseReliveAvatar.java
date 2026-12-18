package emu.grasscutter.game.props.ItemUseAction;

import emu.grasscutter.game.props.ItemUseOp;

public class ItemUseReliveAvatar extends ItemUseAction {
    public ItemUseReliveAvatar(String[] useParam) {}

    @Override
    public ItemUseOp getItemUseOp() {
        return ItemUseOp.ITEM_USE_RELIVE_AVATAR;
    }

    @Override
    public boolean useItem(UseItemParams params) {
        var avatar = params.targetAvatar;
        if (avatar == null) return false;
        if (avatar.getAsEntity() == null) {
            var hp = emu.grasscutter.game.props.FightProperty.FIGHT_PROP_CUR_HP;
            if (avatar.getFightProperty(hp) > 0) return false;
            avatar.setFightProperty(hp, 1f);
            avatar.setCurrentHp(1f);
            avatar.setSatiation(0);
            avatar.setSatiationPenalty(0);
            avatar.save();
            params.player.sendPacket(
                    new emu.grasscutter.server.packet.send.PacketAvatarFightPropUpdateNotify(avatar, hp));
            params.player.sendPacket(
                    new emu.grasscutter.server.packet.send.PacketAvatarLifeStateChangeNotify(avatar));
            return true;
        }
        return params.player.getTeamManager().reviveAvatar(params.targetAvatar);
    }
}
