package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static emu.grasscutter.config.Configuration.INVENTORY_LIMITS;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.command.commands.GameSpeedCommand;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.nio.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InventorySpeedV56ProtocolTest {
    public static class TestPlayer extends Player {
        List<BasePacket> packets;
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
    }
    static class StoredItem extends GameItem { @Override public void save() {} }
    ItemData definition(int id, int limit) {
        return new Gson().fromJson("{\"id\":" + id + ",\"itemType\":\"ITEM_MATERIAL\",\"stackLimit\":" + limit + "}", ItemData.class);
    }
    @Test void reusableItemSemanticsSurviveTheExpandedStackLimit() {
        int old = INVENTORY_LIMITS.stackableItems;
        try {
            INVENTORY_LIMITS.stackableItems = Integer.MAX_VALUE;
            var data = definition(220026, 1);
            assertEquals(1, data.getStackLimit());
            assertEquals(Integer.MAX_VALUE, new GameItem(data, Integer.MAX_VALUE).getCount());
            INVENTORY_LIMITS.stackableItems = 0;
            assertEquals(1, new GameItem(data, 20).getCount());
        } finally { INVENTORY_LIMITS.stackableItems = old; }
    }
    @Test void stackMergingSaturatesWithoutSignedIntegerOverflow() throws Exception {
        var inventory = new Inventory(allocate(TestPlayer.class));
        var data = definition(999999, Integer.MAX_VALUE);
        var existing = new StoredItem(); existing.setItemData(data); existing.setItemId(data.getId()); existing.setCount(Integer.MAX_VALUE - 2);
        inventory.getInventoryTab(ItemType.ITEM_MATERIAL).onAddItem(existing);
        var put = Inventory.class.getDeclaredMethod("putItem", GameItem.class); put.setAccessible(true);
        put.invoke(inventory, new GameItem(data, 10));
        assertEquals(Integer.MAX_VALUE, existing.getCount());
    }
    @Test void nativeCapacityFieldsMatchTheirSeparateConfiguredCategories() throws Exception {
        int[] old = {INVENTORY_LIMITS.relics, INVENTORY_LIMITS.materials, INVENTORY_LIMITS.weapons, INVENTORY_LIMITS.furniture};
        try {
            INVENTORY_LIMITS.relics = 123; INVENTORY_LIMITS.materials = 456;
            INVENTORY_LIMITS.weapons = 789; INVENTORY_LIMITS.furniture = 999;
            var wire = Protocol48.outbound(new PacketStoreWeightLimitNotify());
            assertEquals(27728, wire.getOpcode());
            var raw = parse("inventory-speed-4.8.pb", "COIOIDOPGDN", wire.getData());
            assertTrue(raw.getUnknownFields().asMap().isEmpty());
            assertEquals(123, field(raw, 6)); assertEquals(456, field(raw, 1));
            assertEquals(789, field(raw, 7)); assertEquals(999, field(raw, 9));
        } finally {
            INVENTORY_LIMITS.relics = old[0]; INVENTORY_LIMITS.materials = old[1];
            INVENTORY_LIMITS.weapons = old[2]; INVENTORY_LIMITS.furniture = old[3];
        }
    }
    @ParameterizedTest @ValueSource(strings = {"1", "0.02x", "12.345", "100X", "1.25×", "1e-3"})
    void speedReachesTheOriginal4_8AreaScriptPayload(String value) throws Exception {
        var player = allocate(TestPlayer.class); player.packets = new ArrayList<>();
        new GameSpeedCommand().execute(null, player, List.of(value));
        assertEquals(1, player.packets.size());
        var wire = Protocol48.outbound(player.packets.get(0)); assertNotNull(wire); assertEquals(4244, wire.getOpcode());
        var raw = parse("inventory-speed-4.8.pb", "FHLMNDLLCNP", wire.getData());
        var area = (Message) field(raw, 14);
        assertEquals(1, field(area, 1)); assertEquals(1, field(area, 4));
        var code = ((ByteString) field(area, 3)).toByteArray();
        assertEquals(GameSpeedScript.parseMultiplier(value), ByteBuffer.wrap(code).order(ByteOrder.LITTLE_ENDIAN).getDouble(126));
    }
    @ParameterizedTest @ValueSource(strings = {"0", "-1", "NaN", "Infinity", "1e100", "1e-1000", "bad"})
    void invalidSpeedsSendNoScript(String value) throws Exception {
        var player = allocate(TestPlayer.class); player.packets = new ArrayList<>();
        new GameSpeedCommand().execute(null, player, List.of(value)); assertTrue(player.packets.isEmpty());
    }
    @Test void listAndMissingArgumentsAreHandledWithoutSendingAScript() throws Exception {
        var player = allocate(TestPlayer.class); player.packets = new ArrayList<>();
        new GameSpeedCommand().execute(null, player, List.of());
        new GameSpeedCommand().execute(null, player, List.of("list")); assertTrue(player.packets.isEmpty());
    }
}
