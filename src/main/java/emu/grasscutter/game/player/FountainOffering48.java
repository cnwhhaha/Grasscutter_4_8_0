package emu.grasscutter.game.player;

import com.google.gson.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.proto.ItemParamOuterClass.ItemParam;
import emu.grasscutter.net.proto.PlayerOfferingDataOuterClass.PlayerOfferingData;
import emu.grasscutter.server.packet.send.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Fontaine's verified 4.8 sigil offering, with progress and claims stored on PlayerProgress. */
public final class FountainOffering48 {
    public record Level(
            int level, List<ItemParamData> cost, int rewardId, List<ItemParamData> rewards) {}

    private static final List<Level> LEVELS = load();

    private FountainOffering48() {}

    private static List<Level> load() {
        try (var stream =
                FountainOffering48.class.getResourceAsStream("/proto48/fontaine-offering-v76.json")) {
            var gson = new Gson();
            var root =
                    JsonParser.parseReader(
                                    new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8))
                            .getAsJsonObject();
            var rows = new ArrayList<Level>();
            for (var element : root.getAsJsonArray("levels")) {
                var row = element.getAsJsonObject();
                rows.add(
                        new Level(
                                row.get("level").getAsInt(),
                                List.of(gson.fromJson(row.get("cost"), ItemParamData[].class)),
                                row.get("rewardId").getAsInt(),
                                List.of(gson.fromJson(row.get("rewards"), ItemParamData[].class))));
            }
            if (rows.size() != 50)
                throw new IllegalStateException("Expected 50 Fontaine offering levels");
            for (int i = 0; i < rows.size(); i++) {
                var row = rows.get(i);
                if (row.level() != i + 1
                        || row.cost().size() != 1
                        || row.cost().get(0).getId() != 302
                        || row.cost().get(0).getCount() != 30
                        || row.rewards().isEmpty())
                    throw new IllegalStateException("Unexpected Fontaine offering definition");
            }
            return List.copyOf(rows);
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static List<Level> levels() {
        return LEVELS;
    }

    public static PlayerOfferingData snapshot(Player player) {
        var progress = player.getPlayerProgress();
        return PlayerOfferingData.newBuilder()
                .setOfferingId(7)
                .setLevel(progress.getFontaineOfferingLevel())
                .setIsFirstInteract(!progress.isFontaineOfferingInteracted())
                .addAllTakenLevelRewardList(new TreeSet<>(progress.getFontaineOfferingRewards()))
                .build();
    }

    public static boolean canInteract(Player player, int offeringId) {
        if (offeringId != 7
                || player == null
                || player.getScene() == null
                || player.getSceneId() != 3
                || player.getWorld() == null
                || player.getWorld().getHost() != player) return false;
        return player.getScene().getEntities().values().stream()
                .anyMatch(
                        e ->
                                e instanceof EntityGadget gadget
                                        && gadget.getGadgetId() == 70330637
                                        && gadget.isInteractEnabled()
                                        && player.getPosition().computeDistance(gadget.getPosition()) <= 10);
    }

    public static void sendSnapshot(Player player) {
        player.sendPacket(new PacketPlayerOfferingDataNotify(player));
    }

    public static void interact(Player player, int offeringId) {
        synchronized (player) {
            int error = canInteract(player, offeringId) ? 0 : -1;
            if (error == 0) {
                player.getPlayerProgress().setFontaineOfferingInteracted(true);
                player.save();
                sendSnapshot(player);
            }
            player.sendPacket(new PacketOfferingInteractRsp(player, error));
        }
    }

    public static void offer(Player player, int offeringId) {
        synchronized (player) {
            var progress = player.getPlayerProgress();
            int level = progress.getFontaineOfferingLevel();
            int error = -1;
            if (canInteract(player, offeringId) && level >= 0 && level < LEVELS.size()) {
                var cost = LEVELS.get(level).cost().get(0);
                var item = player.getInventory().getItemById(cost.getId());
                if (item != null
                        && item.getCount() >= cost.getCount()
                        && player.getInventory().removeItem(item, cost.getCount())) {
                    progress.setFontaineOfferingLevel(level + 1);
                    player.save();
                    sendSnapshot(player);
                    error = 0;
                }
            }
            player.sendPacket(new PacketPlayerOfferingRsp(player, error));
        }
    }

    public static void claim(Player player, int offeringId, int level) {
        synchronized (player) {
            var progress = player.getPlayerProgress();
            int error = -1;
            List<ItemParamData> rewards = List.of();
            if (canInteract(player, offeringId)
                    && level > 0
                    && level <= LEVELS.size()
                    && level <= progress.getFontaineOfferingLevel()
                    && !progress.getFontaineOfferingRewards().contains(level)) {
                var row = LEVELS.get(level - 1);
                // All authored rewards must be resolvable before granting or recording the claim.
                if (canGrant(player, row.rewards())) {
                    player.getInventory().addItemParamDatas(row.rewards(), ActionReason.CityLevelupReward);
                    progress.getFontaineOfferingRewards().add(level);
                    player.save();
                    rewards = row.rewards();
                    sendSnapshot(player);
                    error = 0;
                }
            }
            player.sendPacket(new PacketTakeOfferingLevelRewardRsp(offeringId, level, error, rewards));
        }
    }

    private static boolean canGrant(Player player, List<ItemParamData> rewards) {
        var extraSlots = new HashMap<InventoryTab, Integer>();
        for (var reward : rewards) {
            var data = GameData.getItemDataMap().get(reward.getId());
            if (data == null) return false;
            if (data.isUseOnGain()
                    || Set.of(101, 102, 105, 106, 107, 121, 201, 202, 203, 204).contains(data.getId()))
                continue;
            var tab = player.getInventory().getInventoryTabByItemId(data.getId());
            if (data.getItemType() == ItemType.ITEM_VIRTUAL)
                tab = player.getInventory().getInventoryTab(ItemType.ITEM_MATERIAL);
            if (tab == null) return false;
            var existing = tab.getItemById(data.getId());
            if (existing == null) extraSlots.merge(tab, 1, Integer::sum);
            if (data.getStackLimit() > 0
                    && (long) (existing == null ? 0 : existing.getCount()) + reward.getCount()
                            > data.getStackLimit()) return false;
        }
        return extraSlots.entrySet().stream()
                .allMatch(e -> (long) e.getKey().getSize() + e.getValue() <= e.getKey().getMaxCapacity());
    }

    public static ItemParam item(ItemParamData data) {
        return ItemParam.newBuilder().setItemId(data.getId()).setCount(data.getCount()).build();
    }
}
