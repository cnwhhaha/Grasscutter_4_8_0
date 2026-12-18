package io.grasscutter.protocol48;

import static emu.grasscutter.game.props.FightProperty.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.avatar.*;
import emu.grasscutter.data.excels.reliquary.*;
import emu.grasscutter.data.excels.weapon.*;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import sun.misc.Unsafe;

class EquipmentStatsProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Unsafe MEMORY;
    private static final long AVATAR_GUID = 0x1234567800000005L;
    private static final long ITEM_GUID = 0x7abc123400000000L;
    static {
        try (var input = EquipmentStatsProtocolTest.class.getResourceAsStream("/protocol48/equipment-stats-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    public static class StatsPlayer extends Player {
        Inventory inventory;
        AvatarStorage avatars;
        List<BasePacket> packets;
        @Override public Inventory getInventory() { return inventory; }
        @Override public AvatarStorage getAvatars() { return avatars; }
        @Override public boolean hasSentLoginPackets() { return true; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
    }

    public static class StatsSession extends GameSession {
        StatsPlayer player;
        StatsSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    private static class StatsAvatars extends AvatarStorage {
        StatsAvatars(Player player) { super(player); }
        @Override public Avatar getAvatarByGuid(long guid) {
            return getAvatars().values().stream().filter(a -> a.getGuid() == guid).findFirst().orElse(null);
        }
    }

    private static class StatsAvatar extends Avatar {
        final StatsPlayer player;
        final AvatarData data;
        final long guid;
        final Set<Integer> proudSkills = new HashSet<>();
        StatsAvatar(StatsPlayer player, AvatarData data, long guid) {
            this.player = player;
            this.data = data;
            this.guid = guid;
        }
        @Override public Player getPlayer() { return player; }
        @Override public int getAvatarId() { return data.getId(); }
        @Override public long getGuid() { return guid; }
        @Override public AvatarData getAvatarData() { return data; }
        @Override public Set<Integer> getProudSkillList() { return proudSkills; }
        @Override public EntityAvatar getAsEntity() { return null; }
        // Use the real recalcStats/equip/unequip methods; no sockets or database writes.
    }

    private static class StatsItem extends GameItem {
        final long guid;
        final List<Integer> substats;
        StatsItem(ItemData data, int level, long guid, int mainProp, Integer... substats) {
            this.guid = guid;
            this.substats = List.of(substats);
            setItemData(data);
            setItemId(data.getId());
            setLevel(level);
            setMainPropId(mainProp);
        }
        @Override public long getGuid() { return guid; }
        @Override public List<Integer> getAppendPropIdList() { return substats; }
        @Override public List<Integer> getAffixes() {
            var ids = getItemData().getSkillAffix();
            return ids == null ? List.of() : Arrays.stream(ids).filter(id -> id > 0).boxed().toList();
        }
        @Override public void save() {}
    }

    private final Map<Class<?>, Map<Integer, ?>> resourcesBefore = new LinkedHashMap<>();
    private StatsPlayer player;
    private StatsSession session;
    private StatsAvatar avatar;
    private GameServerPacketHandler handler;
    private long nextItemGuid;

    @BeforeAll static void initializeApplication() { assertNotNull(Grasscutter.getConfig()); }

    @BeforeEach void setup() throws Exception {
        try (var input = new InputStreamReader(getClass().getResourceAsStream(
                "/protocol48/equipment-stats-resources-4.8.json"), StandardCharsets.UTF_8)) {
            var tables = JSON.fromJson(input, JsonObject.class);
            for (var type : List.of(AvatarCurveData.class, WeaponCurveData.class, AvatarPromoteData.class,
                    WeaponPromoteData.class, ItemData.class, ReliquaryMainPropData.class,
                    ReliquaryAffixData.class, ReliquaryLevelData.class, ReliquarySetData.class,
                    EquipAffixData.class, AvatarData.class))
                loadTable(type, tables.getAsJsonArray(type.getSimpleName()));
        }
        player = (StatsPlayer) MEMORY.allocateInstance(StatsPlayer.class);
        player.packets = new ArrayList<>();
        player.inventory = new Inventory(player);
        player.avatars = new StatsAvatars(player);
        avatar = avatar(10000005, AVATAR_GUID);
        nextItemGuid = ITEM_GUID;
        session = (StatsSession) MEMORY.allocateInstance(StatsSession.class);
        session.player = player;
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var field = GameServerPacketHandler.class.getDeclaredField("handlers");
        field.setAccessible(true);
        field.set(handler, new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerWearEquipReq.class);
        handler.registerPacketHandler(HandlerTakeoffEquipReq.class);
        player.packets.clear();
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

    private StatsAvatar avatar(int id, long guid) {
        var result = new StatsAvatar(player, GameData.getAvatarDataMap().get(id), guid);
        player.avatars.getAvatars().put(id, result);
        result.recalcStats();
        return result;
    }

    private StatsItem item(int id, int level, int mainProp, Integer... substats) {
        var result = new StatsItem(GameData.getItemDataMap().get(id), level, ++nextItemGuid, mainProp, substats);
        player.inventory.getItems().put(result.getGuid(), result);
        return result;
    }

    private static DynamicMessage message(String name, Object... fields) {
        var descriptor = NATIVE.findMessageTypeByName(name);
        var builder = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2)
            builder.setField(descriptor.findFieldByNumber((Integer) fields[i]), fields[i + 1]);
        return builder.build();
    }

    private static Object field(Message message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private void wear(StatsAvatar target, StatsItem item) {
        handler.handle(session, 9416, new byte[0], message("JBNADPNKIKI",
                6, target.getGuid(), 9, item.getGuid()).toByteArray());
        assertSame(item, target.getEquipBySlot(item.getItemData().getEquipType()));
    }

    private Map<Integer, Float> fullStats(StatsAvatar target) throws Exception {
        var packet = player.packets.stream().filter(PacketAvatarFightPropNotify.class::isInstance)
                .filter(p -> {
                    try {
                        var decoded = emu.grasscutter.net.proto.AvatarFightPropNotifyOuterClass.AvatarFightPropNotify.parseFrom(p.getData());
                        return decoded.getAvatarGuid() == target.getGuid();
                    } catch (Exception exception) { throw new AssertionError(exception); }
                }).reduce((a, b) -> b).orElseThrow();
        return decodeStats(packet, "CCEDEEPOMIE", 28553, 12, 13, target.getGuid());
    }

    private static Map<Integer, Float> decodeStats(BasePacket packet, String raw, int opcode,
            int guidField, int mapField, long guid) throws Exception {
        var converted = Protocol48.outbound(packet);
        assertNotNull(converted, "Attribute notifications must reach the client");
        assertEquals(opcode, converted.getOpcode());
        var decoded = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), converted.getData());
        assertTrue(decoded.getUnknownFields().asMap().isEmpty());
        assertEquals(guid, field(decoded, guidField));
        var stats = new HashMap<Integer, Float>();
        for (var row : (List<?>) field(decoded, mapField)) {
            var entry = (Message) row;
            stats.put((Integer) field(entry, 1), (Float) field(entry, 2));
        }
        return stats;
    }

    private void assertAttack(StatsAvatar target, float expected) throws Exception {
        assertEquals(expected, target.getFightProperty(FIGHT_PROP_CUR_ATTACK), 0.001f);
        var wire = fullStats(target);
        assertEquals(expected, wire.get(2001), 0.001f);
        assertEquals(new HashMap<>(target.getFightProperties()), wire);
    }

    @ParameterizedTest @CsvSource({"11101,1,0,23.245", "11509,1,0,47.537",
            "11509,20,0,133.293748", "11509,90,6,674.334546"})
    void weaponBaseAttackAndGrowthReachTheClient(int id, int level, int promote, float weaponAttack) throws Exception {
        var weapon = item(id, level, 0);
        weapon.setPromoteLevel(promote);
        wear(avatar, weapon);
        assertAttack(avatar, 17.808f + weaponAttack);
    }

    @Test void replacingAWeaponChangesStatsImmediately() throws Exception {
        wear(avatar, item(11101, 1, 0));
        assertAttack(avatar, 41.053f);
        wear(avatar, item(11509, 1, 0));
        assertAttack(avatar, 65.345f);
    }

    @Test void weaponPermanentPassiveIsIncluded() throws Exception {
        wear(avatar, item(11501, 1, 0));
        assertAttack(avatar, (17.808f + 47.537f) * 1.2f);
        assertEquals(0.09f, fullStats(avatar).get(30), 0.0001f);
        assertTrue(avatar.getExtraAbilityEmbryos().contains("Weapon_Sword_Legend_Falcon"));
    }

    @ParameterizedTest @CsvSource({"1,47", "21,311"})
    void artifactFlatMainStatReachesTheClient(int level, float flatAttack) throws Exception {
        wear(avatar, item(75524, level, 12001));
        assertAttack(avatar, 17.808f + flatAttack);
    }

    @Test void percentageMainStatAndRepeatedSubstatRollsAreIncluded() throws Exception {
        wear(avatar, item(11509, 1, 0));
        wear(avatar, item(75554, 21, 10004, 501064, 501064, 501204));
        assertAttack(avatar, 65.345f * (1f + 0.466f + 0.0583f * 2));
        assertEquals(0.05f + 0.0389f, fullStats(avatar).get(20), 0.0001f);
    }

    @Test void artifactSetBonusAppearsAtTwoPiecesAndDisappearsAfterUnequip() throws Exception {
        wear(avatar, item(11501, 1, 0));
        wear(avatar, item(75524, 21, 12001));
        wear(avatar, item(75544, 21, 14001));
        assertAttack(avatar, 65.345f * 1.38f + 311f);
        assertEquals(911.791f + 4780f, fullStats(avatar).get(2000), 0.001f);
        assertTrue(player.inventory.unequipItem(avatar.getGuid(), 1));
        assertAttack(avatar, 65.345f * 1.2f + 311f);
        assertEquals(911.791f, fullStats(avatar).get(2000), 0.001f);
    }

    @Test void swappingWeaponsUpdatesBothCharacters() throws Exception {
        var kaeya = avatar(10000015, AVATAR_GUID + 1);
        var sword = item(11101, 1, 0);
        var other = item(11509, 1, 0);
        wear(avatar, sword);
        wear(kaeya, other);
        wear(avatar, other);
        assertAttack(avatar, 65.345f);
        assertAttack(kaeya, kaeya.getAvatarData().getBaseAttack(1) + 23.245f);
    }

    @Test void swappingArtifactsUpdatesBothCharactersWithoutStacking() throws Exception {
        var kaeya = avatar(10000015, AVATAR_GUID + 1);
        var low = item(75524, 1, 12001);
        var high = item(75524, 21, 12001);
        wear(avatar, low);
        wear(kaeya, high);
        wear(avatar, high);
        assertAttack(avatar, 17.808f + 311f);
        assertAttack(kaeya, kaeya.getAvatarData().getBaseAttack(1) + 47f);
    }

    @Test void removingTheArtifactRemovesOldBonusesFromTheFullMap() throws Exception {
        wear(avatar, item(75554, 21, 10004, 501204));
        assertTrue(player.inventory.unequipItem(avatar.getGuid(), 3));
        assertAttack(avatar, 17.808f);
        assertFalse(fullStats(avatar).containsKey(6));
        assertEquals(0.05f, fullStats(avatar).get(20), 0.0001f);
    }

    @Test void repeatedRecalculationsDoNotStackEquipmentBonuses() throws Exception {
        wear(avatar, item(11501, 1, 0));
        wear(avatar, item(75524, 21, 12001, 501064));
        for (int i = 0; i < 5; i++) avatar.recalcStats();
        assertAttack(avatar, 65.345f * 1.2583f + 311f);
    }

    @Test void incrementalNotificationPreservesOtherStatsAndExplicitZeroes() throws Exception {
        wear(avatar, item(11509, 1, 0));
        var previous = fullStats(avatar);
        var patch = decodeStats(new PacketAvatarFightPropUpdateNotify(avatar, Map.of(2001, 0f, 20, 0.25f)),
                "MBGLLGNGMAH", 26090, 9, 11, avatar.getGuid());
        assertEquals(Map.of(2001, 0f, 20, 0.25f), patch);
        var client = new HashMap<>(previous);
        client.putAll(patch);
        assertEquals(previous.get(2000), client.get(2000));
        assertEquals(0f, client.get(2001));
    }
}
