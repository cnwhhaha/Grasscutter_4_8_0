package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.commands.GiveCommand;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.avatar.*;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.home.GameHome;
import emu.grasscutter.game.home.CosmeticsTestHome;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.systems.InventorySystem;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.AvatarInfoOuterClass.AvatarInfo;
import emu.grasscutter.net.proto.SceneAvatarInfoOuterClass.SceneAvatarInfo;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import sun.misc.Unsafe;

/** Original 4.8 wire schemas with actual give, inventory, unlock and appearance handlers. */
class CosmeticsProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final JsonObject RESOURCES;
    private static final long GUID = 0x1234567800000015L;

    static {
        try (var descriptor = CosmeticsProtocolTest.class.getResourceAsStream("/protocol48/cosmetics-4.8.pb");
                var resources = new InputStreamReader(CosmeticsProtocolTest.class.getResourceAsStream(
                        "/protocol48/cosmetics-resources-4.8.json"), StandardCharsets.UTF_8)) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(descriptor),
                    new Descriptors.FileDescriptor[0]);
            RESOURCES = JSON.fromJson(resources, JsonObject.class);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    private static class OwnedState {
        Set<Integer> flyCloakList;
        Set<Integer> costumeList;
    }

    public static class TestPlayer extends Player {
        Set<Integer> wings;
        Set<Integer> costumes;
        List<BasePacket> packets;
        AvatarStorage avatars;
        TeamManager team;
        Inventory inventory;
        GameServer server;
        TestWorld world;
        CosmeticsTestHome home;
        int saves;
        String persisted;
        @Override public int getUid() { return 10001; }
        @Override public Set<Integer> getFlyCloakList() { return wings; }
        @Override public Set<Integer> getCostumeList() { return costumes; }
        @Override public AvatarStorage getAvatars() { return avatars; }
        @Override public TeamManager getTeamManager() { return team; }
        @Override public Inventory getInventory() { return inventory; }
        @Override public GameServer getServer() { return server; }
        @Override public World getWorld() { return world; }
        @Override public GameHome getHome() { return home; }
        @Override public boolean isInMultiplayer() { return false; }
        @Override public boolean hasSentLoginPackets() { return true; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() {
            var state = new OwnedState();
            state.flyCloakList = wings;
            state.costumeList = costumes;
            persisted = JSON.toJson(state);
            saves++;
        }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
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
        TestEntity entity;
        int avatarId = 10000003;
        long guid = GUID;
        int saves;
        @Override public long getGuid() { return guid; }
        @Override public int getAvatarId() { return avatarId; }
        @Override public EntityAvatar getAsEntity() { return entity; }
        @Override public void save() { saves++; }
        @Override public AvatarInfo toProto() {
            return AvatarInfo.newBuilder().setAvatarId(getAvatarId()).setGuid(getGuid())
                    .setCostumeId(getCostume()).setWearingFlycloakId(getFlyCloak()).build();
        }
    }

    public static class TestEntity extends EntityAvatar {
        TestAvatar avatar;
        TestEntity() { super(null); }
        @Override public Avatar getAvatar() { return avatar; }
        @Override public SceneEntityInfo toProto() {
            return SceneEntityInfo.newBuilder().setEntityId(1001).setAvatar(SceneAvatarInfo.newBuilder()
                    .setGuid(avatar.getGuid()).setAvatarId(avatar.getAvatarId()).setCostumeId(avatar.getCostume())
                    .setWearingFlycloakId(avatar.getFlyCloak())).build();
        }
    }

    public static class TestWorld extends World {
        TestPlayer player;
        TestWorld() { super((Player) null); }
        @Override public void broadcastPacket(BasePacket packet) { player.sendPacket(packet); }
    }

    private final Map<Class<?>, Map<Integer, ?>> resourcesBefore = new LinkedHashMap<>();
    private Map<Integer, AvatarCostumeData> costumeItemsBefore;
    private TestPlayer player;
    private TestAvatar avatar;
    private TestSession session;
    private GameServerPacketHandler handler;

    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        costumeItemsBefore = new HashMap<>(GameData.getAvatarCostumeDataItemIdMap());
        GameData.getAvatarCostumeDataItemIdMap().clear();
        for (var type : List.of(ItemData.class, AvatarCostumeData.class, AvatarFlycloakData.class))
            loadTable(type, RESOURCES.getAsJsonArray(type.getSimpleName()));
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.wings = new HashSet<>();
        player.costumes = new HashSet<>();
        player.packets = new ArrayList<>();
        player.avatars = new TestStorage(player);
        player.inventory = new Inventory(player);
        player.team = new TeamManager(player);
        player.server = (GameServer) MEMORY.allocateInstance(GameServer.class);
        set(player.server, GameServer.class, "inventorySystem", new InventorySystem(player.server));
        player.world = (TestWorld) MEMORY.allocateInstance(TestWorld.class);
        player.world.player = player;
        player.home = new CosmeticsTestHome();
        avatar = new TestAvatar();
        avatar.entity = (TestEntity) MEMORY.allocateInstance(TestEntity.class);
        avatar.entity.avatar = avatar;
        player.avatars.getAvatars().put(avatar.getAvatarId(), avatar);
        player.team.getTeams().get(1).getAvatars().add(avatar.getAvatarId());
        player.team.getActiveTeam().add(avatar.entity);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerAvatarWearFlycloakReq.class);
        handler.registerPacketHandler(HandlerAvatarChangeCostumeReq.class);
    }

    @SuppressWarnings("unchecked")
    private <T extends GameResource> void loadTable(Class<T> type, JsonArray rows) {
        var map = (Int2ObjectMap<T>) GameData.getMapByResourceDef(type);
        resourcesBefore.put(type, new HashMap<>(map));
        map.clear();
        for (var row : rows) {
            var value = JSON.fromJson(row, type);
            value.onLoad();
            map.put(value.getId(), value);
        }
    }

    @AfterEach @SuppressWarnings({"rawtypes", "unchecked"})
    void restoreResources() {
        resourcesBefore.forEach((type, saved) -> {
            var map = (Int2ObjectMap) GameData.getMapByResourceDef(type);
            map.clear(); map.putAll(saved);
        });
        GameData.getAvatarCostumeDataItemIdMap().clear();
        GameData.getAvatarCostumeDataItemIdMap().putAll(costumeItemsBefore);
    }

    private static DynamicMessage message(String name, Object... fields) {
        var descriptor = NATIVE.findMessageTypeByName(name);
        var result = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2)
            result.setField(descriptor.findFieldByNumber((Integer) fields[i]), fields[i + 1]);
        return result.build();
    }

    private static Object field(DynamicMessage message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private static DynamicMessage wire(BasePacket packet, int opcode, String raw) throws Exception {
        var translated = Protocol48.outbound(packet);
        assertNotNull(translated, packet.getClass().getSimpleName() + " was dropped by the 4.8 bridge");
        assertEquals(opcode, translated.getOpcode());
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), translated.getData());
    }

    private DynamicMessage reply(Class<? extends BasePacket> type, int opcode, String raw) throws Exception {
        return wire(player.packets.stream().filter(type::isInstance).findFirst().orElseThrow(), opcode, raw);
    }

    private void give(int itemId) { new GiveCommand().execute(null, player, new ArrayList<>(List.of("" + itemId))); }
    private void wear(long guid, int id) {
        handler.handle(session, 2221, new byte[0], message("NOCAKLAIPFA", 9, guid, 10, id).toByteArray());
    }
    private void costume(long guid, int id) {
        handler.handle(session, 9704, new byte[0], message("FOPLOHMOEAH", 8, id, 15, guid).toByteArray());
    }

    static Stream<Arguments> costumeItems() {
        return StreamSupport.stream(RESOURCES.getAsJsonArray("AvatarCostumeData").spliterator(), false)
                .map(JsonElement::getAsJsonObject)
                .map(row -> Arguments.of(row.get("itemId").getAsInt(), row.get("skinId").getAsInt()));
    }

    static Stream<Integer> flycloaks() {
        return StreamSupport.stream(RESOURCES.getAsJsonArray("AvatarFlycloakData").spliterator(), false)
                .map(row -> row.getAsJsonObject().get("flycloakId").getAsInt());
    }

    @ParameterizedTest @MethodSource("costumeItems")
    void giveCostumeImmediatelySendsUnlockAndPersistsOwnership(int itemId, int costumeId) throws Exception {
        give(itemId);
        assertTrue(player.costumes.contains(costumeId));
        assertEquals(costumeId, field(reply(PacketAvatarGainCostumeNotify.class, 8597, "ANNNDBIFEPD"), 4));
        assertEquals(1, player.saves);
        assertTrue(JSON.fromJson(player.persisted, OwnedState.class).costumeList.contains(costumeId));
    }

    @ParameterizedTest @MethodSource("flycloaks")
    void giveWingImmediatelySendsUnlockAndPersistsOwnership(int id) throws Exception {
        give(id);
        assertTrue(player.wings.contains(id));
        assertEquals(id, field(reply(PacketAvatarGainFlycloakNotify.class, 8117, "LIIPCDKKCDM"), 12));
        assertEquals(1, player.saves);
        assertTrue(JSON.fromJson(player.persisted, OwnedState.class).flyCloakList.contains(id));
    }

    @Test void loginSnapshotRestoresPreviouslyGrantedSkinsAndWings() throws Exception {
        give(340001);
        give(140002);
        var persisted = JSON.fromJson(player.persisted, OwnedState.class);
        player.costumes = persisted.costumeList;
        player.wings = persisted.flyCloakList;
        var snapshot = wire(new PacketAvatarDataNotify(player), 5123, "NJLKJBEGHMF");
        assertEquals(Set.of(200301), new HashSet<>((List<?>) field(snapshot, 11)));
        assertEquals(Set.of(140002), new HashSet<>((List<?>) field(snapshot, 15)));
    }

    @Test void legacyStoredOwnershipIsSentWithoutGrantingAgain() throws Exception {
        player.costumes.addAll(Set.of(200301, 201401, 202701));
        player.wings.addAll(Set.of(140001, 140002, 140003));
        var snapshot = wire(new PacketAvatarDataNotify(player), 5123, "NJLKJBEGHMF");
        assertEquals(player.costumes, new HashSet<>((List<?>) field(snapshot, 11)));
        assertEquals(player.wings, new HashSet<>((List<?>) field(snapshot, 15)));
        assertEquals(0, player.saves);
    }

    @Test void repeatedGrantResendsTheUnlockWithoutDuplicatingOwnership() throws Exception {
        give(340001); give(140002);
        int saves = player.saves;
        player.packets.clear();
        give(340001); give(140002);
        assertEquals(Set.of(200301), player.costumes);
        assertEquals(Set.of(140002), player.wings);
        assertEquals(saves, player.saves);
        assertEquals(200301, field(reply(PacketAvatarGainCostumeNotify.class, 8597, "ANNNDBIFEPD"), 4));
        assertEquals(140002, field(reply(PacketAvatarGainFlycloakNotify.class, 8117, "LIIPCDKKCDM"), 12));
    }

    @ParameterizedTest @MethodSource("flycloaks")
    void ownedWingCanBeEquippedAndConfirmedWithItsFullAvatarGuid(int id) throws Exception {
        give(id); player.packets.clear();
        wear(GUID, id);
        assertEquals(id, avatar.getFlyCloak());
        assertEquals(1, avatar.saves);
        var result = reply(PacketAvatarWearFlycloakRsp.class, 2812, "NDLNPODGLKB");
        assertEquals(0, field(result, 4));
        assertEquals(GUID, field(result, 8));
        assertEquals(id, field(result, 9));
        var notify = reply(PacketAvatarFlycloakChangeNotify.class, 3787, "FKDFMGGLDCH");
        assertEquals(id, field(notify, 4));
        assertEquals(GUID, field(notify, 12));
    }

    private void selectAvatarId(int id) {
        player.avatars.getAvatars().remove(avatar.getAvatarId());
        avatar.avatarId = id;
        player.avatars.getAvatars().put(id, avatar);
        player.team.getTeams().get(1).getAvatars().set(0, id);
    }

    private void assertCostumeBroadcast(int costumeId) throws Exception {
        // Verified from the native costume handler reading SceneAvatarInfo.BIMBAKKEPFA at +0x7c.
        // CMD 3396 has the same shape but reads trace_effect_id at +0xa0 instead.
        var notify = reply(PacketAvatarChangeCostumeNotify.class, 20884, "GNJOACLHLGG");
        var entity = (DynamicMessage) field(notify, 6);
        var avatarField = entity.getDescriptorForType().getFields().stream()
                .filter(f -> f.getJavaType() == Descriptors.FieldDescriptor.JavaType.MESSAGE
                        && f.getMessageType().getName().equals("MFFIAIKKDFA")).findFirst().orElseThrow();
        var sceneAvatar = (DynamicMessage) entity.getField(avatarField);
        assertEquals(costumeId, field(sceneAvatar, 19));
        assertEquals(GUID, field(sceneAvatar, 3));
        assertEquals(avatar.getAvatarId(), field(sceneAvatar, 2));
    }

    @ParameterizedTest @MethodSource("costumeItems")
    void ownedCostumeAndDefaultUseTheClientModelReplacementNotification(int itemId, int costumeId) throws Exception {
        selectAvatarId(GameData.getAvatarCostumeDataMap().get(costumeId).getCharacterId());
        give(itemId); player.packets.clear();
        costume(GUID, costumeId);
        assertEquals(costumeId, avatar.getCostume());
        assertEquals(1, avatar.saves);
        assertEquals(1, player.home.changes);
        var result = reply(PacketAvatarChangeCostumeRsp.class, 28710, "HHMAFIAKPIG");
        assertEquals(GUID, field(result, 1));
        assertEquals(costumeId, field(result, 4));
        assertCostumeBroadcast(costumeId);

        player.packets.clear();
        costume(GUID, 0);
        assertEquals(0, avatar.getCostume());
        assertEquals(2, avatar.saves);
        assertEquals(0, field(reply(PacketAvatarChangeCostumeRsp.class, 28710, "HHMAFIAKPIG"), 5));
        assertCostumeBroadcast(0);
    }

    @Test void nilouCanSwapBothWaysInASixteenMemberTeam() throws Exception {
        selectAvatarId(10000070);
        for (int i = 1; i < 16; i++) {
            var other = new TestAvatar();
            other.avatarId = 10000070 + i;
            other.guid = GUID + i;
            other.entity = (TestEntity) MEMORY.allocateInstance(TestEntity.class);
            other.entity.avatar = other;
            player.avatars.getAvatars().put(other.avatarId, other);
            player.team.getTeams().get(1).getAvatars().add(other.avatarId);
            player.team.getActiveTeam().add(other.entity);
        }
        give(340017);
        for (int costumeId : new int[] {207001, 0, 207001, 0}) {
            player.packets.clear();
            costume(GUID, costumeId);
            assertEquals(costumeId, avatar.getCostume());
            assertCostumeBroadcast(costumeId);
            assertEquals(0, field(reply(PacketAvatarChangeCostumeRsp.class, 28710, "HHMAFIAKPIG"), 5));
            assertEquals(16, player.team.getActiveTeam().size());
            assertSame(avatar.entity, player.team.getCurrentAvatarEntity());
        }
    }

    @Test void missingWingOrAvatarIsRejectedWithoutChangingTheAppearance() throws Exception {
        wear(GUID, 140002);
        assertNotEquals(0, field(reply(PacketAvatarWearFlycloakRsp.class, 2812, "NDLNPODGLKB"), 4));
        give(140002); player.packets.clear();
        wear(GUID + 1, 140002);
        assertNotEquals(0, field(reply(PacketAvatarWearFlycloakRsp.class, 2812, "NDLNPODGLKB"), 4));
        assertEquals(0, avatar.getFlyCloak());
        assertEquals(0, avatar.saves);
    }

    @Test void missingCostumeIsRejectedAndDefaultCostumeRemainsAvailable() throws Exception {
        costume(GUID, 200301);
        assertNotEquals(0, field(reply(PacketAvatarChangeCostumeRsp.class, 28710, "HHMAFIAKPIG"), 5));
        player.packets.clear();
        costume(GUID, 0);
        assertEquals(0, field(reply(PacketAvatarChangeCostumeRsp.class, 28710, "HHMAFIAKPIG"), 5));
        assertEquals(0, avatar.getCostume());
    }
}
