package emu.grasscutter.command.commands;

import emu.grasscutter.command.Command;
import emu.grasscutter.command.CommandHandler;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.server.packet.send.PacketWindy;
import emu.grasscutter.server.packet.send.GameSpeedScript;
import java.util.List;

@Command(
        label = "GameSpeed",
        usage = {"<positive multiplier[x]>", "list"},
        aliases = {"speed"},
        permission = "player.windy",
        permissionTargeted = "player.windy.others")
public class GameSpeedCommand implements CommandHandler {
    @Override
    public void execute(final Player sender, final Player targetPlayer, final List<String> args) {
        if (args.isEmpty() || (args.size() == 1 && args.get(0).equalsIgnoreCase("list"))) {
            CommandHandler.sendTranslatedMessage(sender, "commands.gamespeed.list", GameSpeedScript.PRESETS);
            return;
        }
        double speed;
        try {
            if (args.size() != 1) throw new IllegalArgumentException();
            speed = GameSpeedScript.parseMultiplier(args.get(0));
        } catch (IllegalArgumentException exception) {
            CommandHandler.sendTranslatedMessage(sender, "commands.gamespeed.invalid");
            return;
        }
        targetPlayer.sendPacket(new PacketWindy(GameSpeedScript.forMultiplier(speed)));
        CommandHandler.sendTranslatedMessage(sender, "commands.gamespeed.sent", speed);
    }
}
