package emu.grasscutter.command.commands;

import emu.grasscutter.command.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.net.proto.ChangeHpDebtsOuterClass.ChangeHpDebts;
import emu.grasscutter.net.proto.PropChangeReasonOuterClass.PropChangeReason;
import emu.grasscutter.server.packet.send.*;
import java.util.List;

@Command(label = "bol", aliases = {"bond", "hpdebt"}, usage = {"<0-200[%]|clear|now>"},
        permission = "player.bol", permissionTargeted = "player.bol.others")
public final class BondOfLifeCommand implements CommandHandler {
    @Override public void execute(Player sender, Player targetPlayer, List<String> args) {
        if (targetPlayer == null || targetPlayer.getTeamManager() == null
                || targetPlayer.getTeamManager().getCurrentAvatarEntity() == null) {
            CommandHandler.sendTranslatedMessage(sender, "commands.bol.no_avatar");
            return;
        }
        var avatar = targetPlayer.getTeamManager().getCurrentAvatarEntity();
        float maxHp = avatar.getFightProperty(FightProperty.FIGHT_PROP_MAX_HP);
        if (args.size() == 1 && args.get(0).equalsIgnoreCase("now")) {
            float current = avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
            if (!Float.isFinite(maxHp) || maxHp <= 0 || !Float.isFinite(current)) {
                CommandHandler.sendTranslatedMessage(sender, "commands.bol.no_avatar");
                return;
            }
            CommandHandler.sendTranslatedMessage(sender, "commands.bol.now",
                    String.format(java.util.Locale.ROOT, "%.2f", current * 100d / maxHp),
                    String.format(java.util.Locale.ROOT, "%.2f", current),
                    String.format(java.util.Locale.ROOT, "%.2f", maxHp));
            return;
        }
        float percent;
        try {
            if (args.size() != 1) throw new IllegalArgumentException();
            String value = args.get(0);
            percent = value.equalsIgnoreCase("clear") ? 0
                    : Float.parseFloat(value.endsWith("%") ? value.substring(0, value.length() - 1) : value);
            if (!Float.isFinite(percent) || percent < 0 || percent > 200) throw new IllegalArgumentException();
        } catch (IllegalArgumentException error) {
            CommandHandler.sendTranslatedMessage(sender, "commands.bol.invalid");
            sendUsageMessage(sender);
            return;
        }
        float debt = maxHp * (percent / 100f);
        if (!Float.isFinite(maxHp) || maxHp <= 0 || !Float.isFinite(debt)) {
            CommandHandler.sendTranslatedMessage(sender, "commands.bol.no_avatar");
            return;
        }
        float old = avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
        float delta = debt - old;
        if (delta != 0) {
            avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS, debt);
            avatar.getWorld().broadcastPacket(new PacketEntityFightPropUpdateNotify(avatar,
                    FightProperty.FIGHT_PROP_CUR_HP_DEBTS));
            avatar.getWorld().broadcastPacket(new PacketEntityFightPropChangeReasonNotify(avatar,
                    FightProperty.FIGHT_PROP_CUR_HP_DEBTS, delta, PropChangeReason.PROP_CHANGE_REASON_ABILITY,
                    debt == 0 ? ChangeHpDebts.CHANGE_HP_DEBTS_PAYFINISH
                            : delta > 0 ? ChangeHpDebts.CHANGE_HP_DEBTS_ADDABILiTY : ChangeHpDebts.CHANGE_HP_DEBTS_PAY));
        }
        CommandHandler.sendTranslatedMessage(sender, "commands.bol.success", percent, debt);
    }
}
