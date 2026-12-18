package emu.grasscutter.game.player;

import com.google.gson.JsonParser;
import emu.grasscutter.GameConstants;
import emu.grasscutter.net.proto.AbilityControlBlockOuterClass.AbilityControlBlock;
import emu.grasscutter.net.proto.AbilityEmbryoOuterClass.AbilityEmbryo;
import emu.grasscutter.server.packet.send.PacketWidgetUseAttachAbilityGroupChangeNotify;
import emu.grasscutter.utils.Utils;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Cosmetic followers are client effects on team abilities, not independent world vehicles. */
public final class WidgetCompanion48 {
    private static final Map<Integer, String> ABILITIES = load();

    private WidgetCompanion48() {}

    private static Map<Integer, String> load() {
        try (var input =
                WidgetCompanion48.class.getResourceAsStream("/proto48/widget-companions.json")) {
            if (input == null) throw new IllegalStateException("Missing 4.8 companion abilities");
            var result = new HashMap<Integer, String>();
            JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                    .getAsJsonObject()
                    .entrySet()
                    .forEach(e -> result.put(Integer.parseInt(e.getKey()), e.getValue().getAsString()));
            return Map.copyOf(result);
        } catch (java.io.IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static void addEmbryo(AbilityControlBlock.Builder block, int material) {
        var name = ABILITIES.get(material);
        if (name == null) return;
        int hash = Utils.abilityHash(name);
        if (block.getAbilityEmbryoListList().stream().anyMatch(e -> e.getAbilityNameHash() == hash))
            return;
        int next =
                block.getAbilityEmbryoListList().stream()
                                .mapToInt(AbilityEmbryo::getAbilityId)
                                .max()
                                .orElse(0)
                        + 1;
        block.addAbilityEmbryoList(
                AbilityEmbryo.newBuilder()
                        .setAbilityId(next)
                        .setAbilityNameHash(hash)
                        .setAbilityOverrideNameHash(GameConstants.DEFAULT_ABILITY_NAME));
    }

    public static void changed(Player player, int previous) {
        var team = player.getTeamManager();
        if (team == null || team.getEntity() == null)
            return; // Login restores the slot before a team exists.
        int current = player.getAttachedWidgetId();
        if (previous != 0 && previous != current && ABILITIES.containsKey(previous))
            player.sendPacket(new PacketWidgetUseAttachAbilityGroupChangeNotify(previous, false));
        team.syncWidgetAbilities();
        if (ABILITIES.containsKey(current))
            player.sendPacket(new PacketWidgetUseAttachAbilityGroupChangeNotify(current, true));
    }

    public static void enteredScene(Player player) {
        changed(player, 0);
    }
}
