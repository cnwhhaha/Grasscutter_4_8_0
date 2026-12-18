package io.grasscutter.protocol48;

import static emu.grasscutter.game.props.FightProperty.FIGHT_PROP_MAX_HP;
import static emu.grasscutter.game.props.PlayerProperty.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.avatar.*;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.systems.InventorySystem;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import sun.misc.Unsafe;

/** Exercises original 4.8 requests through routing, payment, progression and wire replies. */
class AvatarProgressionProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final long GUID = 0x1234567800000059L;
    private static final int[] AVATARS = {10000005, 10000015, 10000021, 10000042, 10000089, 10000096};

    static {
        try (var input = AvatarProgressionProtocolTest.class.getResourceAsStream(
                "/protocol48/avatar-progression-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    public static class TestPlayer extends Player {
        Inventory inventory;
        AvatarStorage avatars;
        List<BasePacket> packets;
        int mora;
        @Override public Inventory getInventory() { return inventory; }
        @Override public AvatarStorage getAvatars() { return avatars; }
        @Override public int getMora() { return mora; }
        @Override public boolean setMora(int value) { mora = value; return true; }
        @Override public boolean hasSentLoginPackets() { return true; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;
        GameServer server;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public GameServer getServer() { return server; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    private static class TestStorage extends AvatarStorage {
        TestStorage(Player player) { super(player); }
        @Override public Avatar getAvatarByGuid(long guid) {
            return getAvatars().values().stream().filter(a -> a.getGuid() == guid).findFirst().orElse(null);
        }
    }

    private static class TestAvatar extends Avatar {
        final TestPlayer player;
        final AvatarData data;
        final Set<Integer> proudSkills = new HashSet<>();
        int saves;
        TestAvatar(TestPlayer player, AvatarData data) { this.player = player; this.data = data; }
        @Override public Player getPlayer() { return player; }
        @Override public int getAvatarId() { return data.getId(); }
        @Override public long getGuid() { return GUID; }
        @Override public AvatarData getAvatarData() { return data; }
        @Override public Set<Integer> getProudSkillList() { return proudSkills; }
        @Override public EntityAvatar getAsEntity() { return null; }
        @Override public void save() { saves++; }
    }

    private static class TestItem extends GameItem {
        final long guid;
        TestItem(ItemData data, int count) {
            guid = 0x2345678900000000L + data.getId();
            setItemData(data);
            setItemId(data.getId());
            setCount(count);
        }
        @Override public long getGuid() { return guid; }
        @Override public void save() {}
    }

    private final Map<Class<?>, Map<Integer, ?>> resourcesBefore = new LinkedHashMap<>();
    private TestPlayer player;
    private TestSession session;
    private TestAvatar avatar;
    private GameServerPacketHandler handler;

    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        try (var input = new InputStreamReader(getClass().getResourceAsStream(
                "/protocol48/avatar-progression-resources-4.8.json"), StandardCharsets.UTF_8)) {
            var tables = JSON.fromJson(input, JsonObject.class);
            for (var type : List.of(AvatarData.class, AvatarPromoteData.class, AvatarCurveData.class,
                    AvatarLevelData.class, ItemData.class)) loadTable(type, tables.getAsJsonArray(type.getSimpleName()));
        }
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.packets = new ArrayList<>();
        player.mora = 10_000_000;
        player.inventory = new Inventory(player);
        player.avatars = new TestStorage(player);
        var server = (GameServer) MEMORY.allocateInstance(GameServer.class);
        set(server, GameServer.class, "inventorySystem", new InventorySystem(server));
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        session.server = server;
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerAvatarUpgradeReq.class);
        handler.registerPacketHandler(HandlerAvatarPromoteReq.class);
        selectAvatar(10000021);
    }

    @SuppressWarnings("unchecked")
    private <T extends GameResource> void loadTable(Class<T> type, JsonArray rows) {
        var map = (Int2ObjectMap<T>) GameData.getMapByResourceDef(type);
        resourcesBefore.put(type, new HashMap<>(map));
        map.clear();
        for (var row : rows) {
            var resource = JSON.fromJson(row, type);
            resource.onLoad();
            map.put(resource.getId(), resource);
        }
    }

    @AfterEach @SuppressWarnings({"rawtypes", "unchecked"})
    void restoreResources() {
        resourcesBefore.forEach((type, saved) -> {
            var map = (Int2ObjectMap) GameData.getMapByResourceDef(type);
            map.clear();
            map.putAll(saved);
        });
    }

    private void selectAvatar(int id) {
        avatar = new TestAvatar(player, GameData.getAvatarDataMap().get(id));
        player.avatars.getAvatars().clear();
        player.avatars.getAvatars().put(id, avatar);
        avatar.recalcStats();
        player.packets.clear();
    }

    private TestItem material(int id, int count) {
        var item = new TestItem(GameData.getItemDataMap().get(id), count);
        player.inventory.getItems().put(item.getGuid(), item);
        player.inventory.getInventoryTab(item.getItemData().getItemType()).onAddItem(item);
        return item;
    }

    private static DynamicMessage message(String name, Object... fields) {
        var descriptor = NATIVE.findMessageTypeByName(name);
        var builder = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2)
            builder.setField(descriptor.findFieldByNumber((Integer) fields[i]), fields[i + 1]);
        return builder.build();
    }

    private static Object field(DynamicMessage message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private DynamicMessage reply(Class<? extends BasePacket> type, int opcode, String raw) throws Exception {
        var packet = player.packets.stream().filter(type::isInstance).findFirst().orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire, type.getSimpleName() + " was dropped by the 4.8 bridge");
        assertEquals(opcode, wire.getOpcode());
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), wire.getData());
    }

    private Map<Integer, Long> properties() throws Exception {
        var notify = reply(PacketAvatarPropNotify.class, 28304, "MJEPPOEEKOL");
        assertEquals(GUID, field(notify, 4));
        var result = new HashMap<Integer, Long>();
        for (var entry : (List<?>) field(notify, 1)) {
            var message = (DynamicMessage) entry;
            result.put((Integer) field(message, 1), (Long) field(message, 2));
        }
        return result;
    }

    private void upgrade(long guid, int count) {
        var item = message("LIIBENDPBIH", 1, 104003, 2, count);
        var request = message("BLFGFKPMGBJ", 6, List.of(item), 9, guid);
        handler.handle(session, 26209, new byte[0], request.toByteArray());
    }

    private void promote(long guid) {
        handler.handle(session, 27214, new byte[0], message("DJKEECDBGPP", 8, guid).toByteArray());
    }

    @ParameterizedTest @ValueSource(ints = {10000005, 10000015, 10000021, 10000042, 10000089, 10000096})
    void upgradeSendsCompletionAndUpdatedPropertiesWithoutReopeningThePage(int id) throws Exception {
        selectAvatar(id);
        var books = material(104003, 20);
        int mora = player.mora;
        upgrade(GUID, 1);
        assertTrue(avatar.getLevel() > 1);
        assertEquals(1, avatar.saves);
        assertEquals(19, books.getCount());
        assertEquals(mora - 4000, player.mora);
        var result = reply(PacketAvatarUpgradeRsp.class, 27277, "FEOHGHDIFNE");
        assertEquals(0, field(result, 2));
        assertEquals(GUID, field(result, 4));
        assertEquals(1, field(result, 7));
        assertEquals(avatar.getLevel(), field(result, 10));
        assertEquals((long) avatar.getLevel(), properties().get(PROP_LEVEL.getId()));
        assertEquals((long) avatar.getExp(), properties().get(PROP_EXP.getId()));
        assertTrue(player.packets.stream().anyMatch(PacketAvatarFightPropNotify.class::isInstance));
        assertTrue(player.packets.indexOf(player.packets.stream().filter(PacketAvatarPropNotify.class::isInstance)
                .findFirst().orElseThrow()) < player.packets.indexOf(player.packets.stream()
                .filter(PacketAvatarUpgradeRsp.class::isInstance).findFirst().orElseThrow()));
    }

    @Test void experienceOnlyUpgradeStillSendsCompletion() throws Exception {
        avatar.setPromoteLevel(1);
        avatar.setLevel(39);
        avatar.recalcStats();
        player.packets.clear();
        material(104003, 20);
        upgrade(GUID, 1);
        assertEquals(39, avatar.getLevel());
        assertEquals(20000, avatar.getExp());
        var result = reply(PacketAvatarUpgradeRsp.class, 27277, "FEOHGHDIFNE");
        assertEquals(39, field(result, 7));
        assertEquals(39, field(result, 10));
        assertEquals(20000L, properties().get(PROP_EXP.getId()));
    }

    static Stream<Arguments> ascensions() {
        return Arrays.stream(AVATARS).boxed().flatMap(id ->
                java.util.stream.IntStream.rangeClosed(1, 6).mapToObj(stage -> Arguments.of(id, stage)));
    }

    @ParameterizedTest @MethodSource("ascensions")
    void eachAscensionStagePaysOnceAndSendsTheNewBreakLevel(int id, int stage) throws Exception {
        selectAvatar(id);
        var current = GameData.getAvatarPromoteData(avatar.data.getAvatarPromoteId(), stage - 1);
        var next = GameData.getAvatarPromoteData(avatar.data.getAvatarPromoteId(), stage);
        avatar.setPromoteLevel(stage - 1);
        avatar.setLevel(current.getUnlockMaxLevel());
        avatar.recalcStats();
        float hpBefore = avatar.getFightProperty(FIGHT_PROP_MAX_HP);
        var materials = new HashMap<TestItem, Integer>();
        for (var cost : next.getCostItems()) {
            var item = material(cost.getId(), cost.getCount() + 10);
            materials.put(item, cost.getCount());
        }
        int mora = player.mora;
        player.packets.clear();
        promote(GUID);
        assertEquals(stage, avatar.getPromoteLevel());
        assertEquals(1, avatar.saves);
        assertEquals(mora - next.getCoinCost(), player.mora);
        materials.forEach((item, cost) -> assertEquals(10, item.getCount()));
        assertTrue(avatar.getFightProperty(FIGHT_PROP_MAX_HP) > hpBefore);
        assertEquals((long) stage, properties().get(PROP_BREAK_LEVEL.getId()));
        var result = reply(PacketAvatarPromoteRsp.class, 23751, "EECHDLBCEKE");
        assertEquals(GUID, field(result, 7));
        assertEquals(0, field(result, 10));
        assertTrue(player.packets.stream().anyMatch(PacketAvatarFightPropNotify.class::isInstance));
        promote(GUID); // The old level is below the new cap, so this must not pay again.
        assertEquals(stage, avatar.getPromoteLevel());
        assertEquals(mora - next.getCoinCost(), player.mora);
        assertEquals(1, avatar.saves);
    }

    @Test void ascendedAvatarCanContinueLevelling() throws Exception {
        avatar.setLevel(20);
        var next = GameData.getAvatarPromoteData(avatar.data.getAvatarPromoteId(), 1);
        for (var cost : next.getCostItems()) material(cost.getId(), cost.getCount() + 10);
        promote(GUID);
        assertEquals(1, avatar.getPromoteLevel());
        material(104003, 20);
        player.packets.clear();
        upgrade(GUID, 10);
        assertTrue(avatar.getLevel() > 20);
        assertEquals(avatar.getLevel(), field(reply(PacketAvatarUpgradeRsp.class, 27277, "FEOHGHDIFNE"), 10));
    }

    @Test void insufficientAscensionMaterialsDoNotChargeOrPromote() {
        avatar.setLevel(20);
        int mora = player.mora;
        promote(GUID);
        assertEquals(0, avatar.getPromoteLevel());
        assertEquals(mora, player.mora);
        assertEquals(0, avatar.saves);
    }

    @Test void insufficientMoraDoesNotConsumeAscensionMaterials() {
        avatar.setLevel(20);
        var next = GameData.getAvatarPromoteData(avatar.data.getAvatarPromoteId(), 1);
        var materials = new ArrayList<TestItem>();
        for (var cost : next.getCostItems()) materials.add(material(cost.getId(), 100));
        player.mora = 0;
        promote(GUID);
        assertEquals(0, avatar.getPromoteLevel());
        assertEquals(0, avatar.saves);
        materials.forEach(item -> assertEquals(100, item.getCount()));
    }

    @Test void invalidAvatarRequestsDoNotConsumeItems() {
        var books = material(104003, 20);
        int mora = player.mora;
        upgrade(GUID + 1, 1);
        promote(GUID + 1);
        assertEquals(20, books.getCount());
        assertEquals(mora, player.mora);
        assertEquals(0, avatar.saves);
    }
}
