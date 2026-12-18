package emu.grasscutter.command.commands;

import emu.grasscutter.command.*;
import emu.grasscutter.game.player.Player;
import java.util.List;
import java.util.Locale;

@Command(
        label = "time",
        usage = {"", "[set] <HH:mm|0-1439>", "add <minutes>"},
        permission = "player.time",
        permissionTargeted = "player.time.others")
public final class TimeCommand implements CommandHandler {
    @Override
    public void execute(Player sender, Player targetPlayer, List<String> args) {
        var world = targetPlayer.getWorld();
        if (args.isEmpty() || (args.size() == 1 && args.get(0).equalsIgnoreCase("get"))) {
            CommandHandler.sendTranslatedMessage(sender, "commands.time.status", format(world.getGameTime()));
            return;
        }

        int time;
        int days = 0;
        try {
            if (args.size() == 2 && args.get(0).equalsIgnoreCase("add")) {
                int minutes = Integer.parseInt(args.get(1));
                if (minutes < 0) throw new IllegalArgumentException();
                time = (world.getGameTime() + minutes % 1440) % 1440;
                days = minutes / 1440;
            } else if (args.size() == 1) {
                time = parseTime(args.get(0));
            } else if (args.size() == 2 && args.get(0).equalsIgnoreCase("set")) {
                time = parseTime(args.get(1));
            } else {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            CommandHandler.sendTranslatedMessage(sender, "commands.time.invalid");
            sendUsageMessage(sender);
            return;
        }

        if (world.isTimeLocked()) {
            CommandHandler.sendTranslatedMessage(sender, "commands.time.locked");
            return;
        }
        world.changeTime(time, days);
        CommandHandler.sendTranslatedMessage(sender, "commands.time.success", format(world.getGameTime()));
    }

    private static int parseTime(String value) {
        if (value.matches("[0-9]{1,2}:[0-9]{2}")) {
            String[] parts = value.split(":");
            int hour = Integer.parseInt(parts[0]);
            int minute = Integer.parseInt(parts[1]);
            if (hour > 23 || minute > 59) throw new IllegalArgumentException();
            return hour * 60 + minute;
        }
        if (!value.matches("[0-9]+")) throw new IllegalArgumentException();
        int minute = Integer.parseInt(value);
        if (minute > 1439) throw new IllegalArgumentException();
        return minute;
    }

    private static String format(int minute) {
        return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }
}
