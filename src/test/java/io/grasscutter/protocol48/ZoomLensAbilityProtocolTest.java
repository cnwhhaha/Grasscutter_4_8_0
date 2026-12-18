package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AbilityControlBlockOuterClass.AbilityControlBlock;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerChangeWidgetBackgroundActiveStateReq;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class ZoomLensAbilityProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final JsonObject RESOURCES;
    private static final String LENS;
    private static final int LENS_HASH;
    private static final int TEAM_ID = 0x09000031;
    static {
        try (var proto = ZoomLensAbilityProtocolTest.class.getResourceAsStream("/protocol48/zoom-lens-ability-4.8.pb");
             var resource = new InputStreamReader(ZoomLensAbilityProtocolTest.class.getResourceAsStream(
                     "/protocol48/zoom-lens-ability-resources-4.8.json"), StandardCharsets.UTF_8)) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(proto),
                    new Descriptors.FileDescriptor[0]);
            RESOURCES = JSON.fromJson(resource, JsonObject.class);
            LENS = RESOURCES.getAsJsonObject("team_ability").get("abilityName").getAsString();
            LENS_HASH = Utils.abilityHash(LENS);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static class TestPlayer extends Player {
        Set<Integer> active;
        Set<Integer> saved;
        TeamManager team;
        Inventory inventory;
        List<BasePacket> packets;
        int saves;
        @Override public Set<Integer> getBackgroundActiveWidgetList() { return active; }
        @Override public TeamManager getTeamManager() { return team; }
        @Override public Inventory getInventory() { return inventory; }
        @Override public void save() { saved = new HashSet<>(active); saves++; }
        @Override public void sendPacket(BasePacket packet) {
            assertEquals(active, saved, "Persist the background state before syncing abilities");
            packets.add(packet);
        }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    private TestPlayer player;
    private TestSession session;
    private GameServerPacketHandler router;

    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.active = new HashSet<>();
        player.saved = Set.of();
        player.packets = new ArrayList<>();
        player.inventory = new Inventory(player);
        var item = new GameItem();
        item.setItemId(220093);
        item.setCount(1);
        player.inventory.getItems().put(1, item);
        player.setWidgetId(220008);
        player.team = new TeamManager(player);
        var entity = (EntityTeam) MEMORY.allocateInstance(EntityTeam.class);
        var id = GameEntity.class.getDeclaredField("id");
        id.setAccessible(true);
        id.setInt(entity, TEAM_ID);
        player.team.setEntity(entity);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var handlers = GameServerPacketHandler.class.getDeclaredField("handlers");
        handlers.setAccessible(true);
        handlers.set(router, new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerChangeWidgetBackgroundActiveStateReq.class);
    }

    private void request(boolean active) {
        var type = NATIVE.findMessageTypeByName("NHCPKKOJBDE");
        var data = DynamicMessage.newBuilder(type)
                .setField(type.findFieldByNumber(7), 220093)
                .setField(type.findFieldByNumber(8), active).build();
        router.handle(session, 4806, new byte[0], data.toByteArray());
    }

    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }

    private static List<Message> embryos(Message block) {
        return ((List<?>) field(block, 1)).stream().map(value -> (Message) value).toList();
    }

    private Message abilityNotification() throws Exception {
        var packets = player.packets.stream().filter(p -> p instanceof PacketAbilityChangeNotify).toList();
        assertEquals(1, packets.size(), "The active team must receive a live ability update");
        var wire = Protocol48.outbound(packets.get(0));
        assertEquals(81, wire.getOpcode());
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("MBABEFKJIEM"), wire.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        assertEquals(TEAM_ID, field(message, 1));
        return (Message) field(message, 7);
    }

    private static List<Integer> hashes(AbilityControlBlock block) {
        return block.getAbilityEmbryoListList().stream().map(value -> value.getAbilityNameHash()).toList();
    }

    @Test void originalResourcesConnectTheTeamLensGlobalToCharlottesPhotoMode() {
        var lens = RESOURCES.getAsJsonObject("team_ability");
        assertTrue(lens.get("isDynamicAbility").getAsBoolean());
        var mixin = lens.getAsJsonArray("abilityMixins").get(0).getAsJsonObject();
        assertEquals("WidgetUseableMixin", mixin.get("$type").getAsString());
        assertEquals(220093, mixin.get("targetWidgetMaterialId").getAsInt());
        for (String event : List.of("onActive", "onDisable")) {
            var action = mixin.getAsJsonArray(event).get(0).getAsJsonObject();
            assertEquals("_Widget_ZoomLens_Active", action.get("key").getAsString());
            assertEquals(event.equals("onActive") ? 1 : 0, action.get("ratio").getAsInt());
        }
        var removed = lens.getAsJsonArray("onRemoved").get(0).getAsJsonObject();
        assertEquals("_Widget_ZoomLens_Active", removed.get("key").getAsString());
        assertEquals(0, removed.get("ratio").getAsInt());
        var modifiers = RESOURCES.getAsJsonObject("charlotte_mode").getAsJsonObject("modifiers");
        var check = modifiers.getAsJsonObject("Avatar_Charlotte_ElementalArt_WidgetMode_Check")
                .getAsJsonArray("onAdded").get(1).getAsJsonObject();
        var predicate = check.getAsJsonArray("predicates").get(0).getAsJsonObject();
        assertEquals("Team", predicate.get("target").getAsString());
        assertEquals("_Widget_ZoomLens_Active", predicate.get("key").getAsString());
        assertEquals("Art_WidgetMode", check.get("intID").getAsString());
        assertEquals(1, check.get("ratio").getAsInt());
        assertTrue(modifiers.getAsJsonObject("Avatar_Charlotte_ElementalArt_Loop_WidgetMode")
                .toString().contains("ZoomLensPage"));
    }

    @Test void sceneTeamBlockIncludesTheDynamicLensAbilityForAnEnabledLens() {
        player.active.add(220093);
        assertTrue(hashes(player.team.getAbilityControlBlock()).contains(LENS_HASH),
                "Scene initialization must load the dynamic team ability that sets the camera-mode global");
    }

    @Test void nativeActivationAddsTheTeamAbilityBeforeReportingSuccess() throws Exception {
        var initial = hashes(player.team.getAbilityControlBlock());
        request(true);
        var block = abilityNotification();
        var list = embryos(block);
        assertEquals(initial, list.subList(0, initial.size()).stream().map(e -> (Integer) field(e, 2)).toList());
        assertEquals(initial.size() + 1, list.size());
        assertEquals(LENS_HASH, field(list.get(list.size() - 1), 2));
        assertEquals(3, player.packets.size());
        assertInstanceOf(PacketAllWidgetBackgroundActiveStateNotify.class, player.packets.get(0));
        assertInstanceOf(PacketChangeWidgetBackgroundActiveStateRsp.class, player.packets.get(2));
        assertEquals(220008, player.getWidgetId());
        assertEquals(1, player.inventory.getFirstItem(220093).getCount());
    }

    @Test void disablingRemovesTheAbilityAndPreservesOtherTeamAbilities() throws Exception {
        player.team.getTeamAbilityEmbryos().add("Test_Scene_Team_Ability");
        var initial = hashes(player.team.getAbilityControlBlock());
        request(true);
        player.packets.clear();
        request(false);
        var block = abilityNotification();
        assertEquals(initial, embryos(block).stream().map(e -> (Integer) field(e, 2)).toList());
        assertFalse(hashes(player.team.getAbilityControlBlock()).contains(LENS_HASH));
    }

    @Test void repeatedEnablingDoesNotDuplicateTheAbilityOrChangeItsId() throws Exception {
        request(true);
        var first = player.team.getAbilityControlBlock();
        player.packets.clear();
        request(true);
        assertEquals(first, player.team.getAbilityControlBlock());
        assertEquals(1, hashes(first).stream().filter(hash -> hash == LENS_HASH).count());
        assertEquals(1, player.saves);
        assertEquals(first.getAbilityEmbryoListCount(), embryos(abilityNotification()).size());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void reloadingTheTeamRestoresThePersistedLensMode(boolean active) {
        request(active);
        player.active = new HashSet<>(player.saved);
        player.team = new TeamManager(player);
        assertEquals(active, hashes(player.team.getAbilityControlBlock()).contains(LENS_HASH));
    }

    @Test void aLensAlreadyIncludedByTheSceneIsNotAddedTwice() {
        player.active.add(220093);
        player.team.getTeamAbilityEmbryos().add(LENS);
        assertEquals(1, hashes(player.team.getAbilityControlBlock()).stream().filter(h -> h == LENS_HASH).count());
    }

    @Test void missingLensDoesNotAttachTheAbilityOrSendAnAbilityChange() {
        player.inventory.getItems().clear();
        request(true);
        assertFalse(hashes(player.team.getAbilityControlBlock()).contains(LENS_HASH));
        assertEquals(0, player.packets.stream().filter(p -> p instanceof PacketAbilityChangeNotify).count());
    }

    @Test void activationBeforeTheTeamEntityExistsIsIncludedInTheNextSceneBlock() {
        player.team.setEntity(null);
        request(true);
        assertEquals(2, player.packets.size());
        assertTrue(hashes(new TeamManager(player).getAbilityControlBlock()).contains(LENS_HASH));
    }
}
