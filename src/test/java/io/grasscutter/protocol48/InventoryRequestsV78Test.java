package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.activity.ActivityShopData;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.combine.CombineManger;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.shop.ShopType;
import emu.grasscutter.game.systems.InventorySystem;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketGetActivityShopSheetInfoRsp;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class InventoryRequestsV78Test {
    private static Unsafe memory;
    private TestPlayer player;
    private TestInventory inventory;
    private Map<Integer, List<Integer>> recipes;
    private List<Integer> previousRecipe;
    private static final int RECIPE = 987654;

    public static class TestPlayer extends Player {
        TestInventory inventory;
        List<BasePacket> packets;

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }
    }

    public static class TestInventory extends Inventory {
        Map<Long, GameItem> items = new HashMap<>();
        int removes, adds, pays;

        TestInventory(Player player) {
            super(player);
        }

        @Override
        public GameItem getItemByGuid(long guid) {
            return items.get(guid);
        }

        @Override
        public boolean removeItem(long guid) {
            removes++;
            return true;
        }

        @Override
        public boolean addItem(GameItem item) {
            adds++;
            return true;
        }
    }

    private static void set(Object target, Class<?> owner, String name, Object value)
            throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @BeforeAll
    static void initialize() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        memory = (Unsafe) field.get(null);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        player = (TestPlayer) memory.allocateInstance(TestPlayer.class);
        player.packets = new ArrayList<>();
        inventory = new TestInventory(player);
        player.inventory = inventory;
        var field = CombineManger.class.getDeclaredField("reliquaryDecomposeData");
        field.setAccessible(true);
        recipes = (Map<Integer, List<Integer>>) field.get(null);
        previousRecipe = recipes.put(RECIPE, List.of(15001));
    }

    @AfterEach
    void restore() {
        if (previousRecipe == null) recipes.remove(RECIPE);
        else recipes.put(RECIPE, previousRecipe);
    }

    private GameItem item(ItemType type, int stars, boolean locked, boolean equipped)
            throws Exception {
        var data = new ItemData();
        set(data, ItemData.class, "itemType", type);
        set(data, ItemData.class, "rankLevel", stars);
        var item = new GameItem();
        item.setItemData(data);
        item.setLocked(locked);
        item.setEquipCharacter(equipped ? 10000089 : 0);
        return item;
    }

    private void assertRejected(int count, List<Long> guids) throws Exception {
        new CombineManger(null).decomposeReliquaries(player, RECIPE, count, guids);
        assertEquals(0, inventory.removes);
        assertEquals(0, inventory.adds);
        assertEquals(1, player.packets.size());
        var reply =
                ReliquaryDecomposeRspOuterClass.ReliquaryDecomposeRsp.parseFrom(
                        player.packets.get(0).getData());
        assertNotEquals(0, reply.getRetcode());
    }

    @Test
    void duplicateRelicCannotBeConsumedThreeTimes() throws Exception {
        inventory.items.put(1L, item(ItemType.ITEM_RELIQUARY, 5, false, false));
        assertRejected(1, List.of(1L, 1L, 1L));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MAX_VALUE})
    void invalidCountsCannotConsumeAnything(int count) throws Exception {
        assertRejected(count, List.of());
    }

    @ParameterizedTest
    @ValueSource(strings = {"locked", "equipped", "weapon", "four_star", "missing"})
    void unsuitableRelicsAreRejectedBeforeAnyRemoval(String kind) throws Exception {
        inventory.items.put(1L, item(ItemType.ITEM_RELIQUARY, 5, false, false));
        inventory.items.put(2L, item(ItemType.ITEM_RELIQUARY, 5, false, false));
        if (!kind.equals("missing"))
            inventory.items.put(
                    3L,
                    item(
                            kind.equals("weapon") ? ItemType.ITEM_WEAPON : ItemType.ITEM_RELIQUARY,
                            kind.equals("four_star") ? 4 : 5,
                            kind.equals("locked"),
                            kind.equals("equipped")));
        assertRejected(1, List.of(1L, 2L, 3L));
    }

    @Test
    void weaponCannotBeItsOwnUpgradeMaterial() throws Exception {
        inventory.items.put(1L, item(ItemType.ITEM_WEAPON, 5, false, false));
        var system = new InventorySystem(null);
        assertNull(system.calcWeaponUpgradeReturnItems(player, 1, List.of(1L), List.of()));
        assertDoesNotThrow(() -> system.upgradeWeapon(player, 1, List.of(1L), List.of()));
        assertEquals(0, inventory.removes);
    }

    @Test
    void duplicateWeaponsAreRejectedBeforeExperienceOrPayment() throws Exception {
        inventory.items.put(2L, item(ItemType.ITEM_WEAPON, 5, false, false));
        var system = new InventorySystem(null);
        assertNull(system.calcWeaponUpgradeReturnItems(player, 1, List.of(2L, 2L), List.of()));
        assertDoesNotThrow(() -> system.upgradeWeapon(player, 1, List.of(2L, 2L), List.of()));
    }

    @Test
    void negativeUpgradeMaterialCountIsRejected() {
        var ore = ItemParamOuterClass.ItemParam.newBuilder().setItemId(104013).setCount(-1).build();
        var system = new InventorySystem(null);
        assertNull(system.calcWeaponUpgradeReturnItems(player, 1, List.of(), List.of(ore)));
        assertDoesNotThrow(() -> system.upgradeWeapon(player, 1, List.of(), List.of(ore)));
    }

    @Test
    void invalidWeaponUpgradeReturnsNativeFailureInsteadOfTimingOut() throws Exception {
        new InventorySystem(null).upgradeWeapon(player, 123, List.of(), List.of());
        assertEquals(1, player.packets.size());
        var reply = Protocol48.outbound(player.packets.get(0));
        assertEquals(26310, reply.getOpcode());
        var nativeReply = com.google.protobuf.UnknownFieldSet.parseFrom(reply.getData());
        assertEquals(123L, nativeReply.getField(7).getVarintList().get(0));
        assertEquals(1L, nativeReply.getField(8).getVarintList().get(0));
    }

    @Test
    void missingWeaponPromotionReturnsNativeFailureInsteadOfTimingOut() throws Exception {
        new InventorySystem(null).promoteWeapon(player, 123);
        assertEquals(1, player.packets.size());
        var reply = Protocol48.outbound(player.packets.get(0));
        assertEquals(28584, reply.getOpcode());
        var nativeReply = com.google.protobuf.UnknownFieldSet.parseFrom(reply.getData());
        assertEquals(123L, nativeReply.getField(8).getVarintList().get(0));
        assertEquals(1L, nativeReply.getField(14).getVarintList().get(0));
    }

    @Test
    void activityShopUsesUnixSeconds() throws Exception {
        int type = ShopType.SHOP_TYPE_PAIMON.shopTypeId, schedule = 987654;
        var shop = new ActivityShopData();
        set(shop, ActivityShopData.class, "shopType", ShopType.SHOP_TYPE_PAIMON);
        set(shop, ActivityShopData.class, "scheduleId", schedule);
        set(shop, ActivityShopData.class, "sheetList", List.of(501));
        var config = new ActivityConfigItem();
        config.setBeginTime(new Date(1796900000000L));
        config.setEndTime(new Date(1797900000000L));
        var previousShop = GameData.getActivityShopDataMap().put(type, shop);
        var previous = ActivityManager.getScheduleActivityConfigMap().put(schedule, config);
        try {
            var reply =
                    GetActivityShopSheetInfoRspOuterClass.GetActivityShopSheetInfoRsp.parseFrom(
                            new PacketGetActivityShopSheetInfoRsp(type).getData());
            assertEquals(1796900000, reply.getSheetInfoList(0).getBeginTime());
            assertEquals(1797900000, reply.getSheetInfoList(0).getEndTime());
        } finally {
            if (previousShop == null) GameData.getActivityShopDataMap().remove(type);
            else GameData.getActivityShopDataMap().put(type, previousShop);
            if (previous == null) ActivityManager.getScheduleActivityConfigMap().remove(schedule);
            else ActivityManager.getScheduleActivityConfigMap().put(schedule, previous);
        }
    }
}
