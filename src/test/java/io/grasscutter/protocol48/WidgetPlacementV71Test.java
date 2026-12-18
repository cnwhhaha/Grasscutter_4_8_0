package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.ability.AbilityManager;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WidgetPlacementV71Test {
    static final String SCHEMA = "widget-placement-v71-4.8.pb";

    public static class TestPlayer extends WidgetFoodCompanionProtocolTest.TestPlayer {
        TestScene scene;
        TestWorld world;
        TeamManager team;
        AbilityManager abilities;
        Position position, rotation;

        @Override
        public Scene getScene() {
            return scene;
        }

        @Override
        public World getWorld() {
            return world;
        }

        @Override
        public TeamManager getTeamManager() {
            return team;
        }

        @Override
        public AbilityManager getAbilityManager() {
            return abilities;
        }

        @Override
        public Position getPosition() {
            return position;
        }

        @Override
        public Position getRotation() {
            return rotation;
        }

        @Override
        public int getPeerId() {
            return 1;
        }
    }

    public static class TestWorld extends World {
        TestPlayer player;
        int next;

        TestWorld() {
            super(null);
        }

        @Override
        public int getNextEntityId(EntityIdType type) {
            return (4 << 24) + ++next;
        }

        @Override
        public Player getHost() {
            return player;
        }

        @Override
        public boolean isMultiplayer() {
            return false;
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            player.packets.add(packet);
        }
    }

    public static class TestScene extends Scene {
        TestPlayer player;
        Map<Integer, GameEntity> entities;

        TestScene() {
            super(null, null);
        }

        @Override
        public int getId() {
            return 3;
        }

        @Override
        public SceneType getSceneType() {
            return SceneType.SCENE_WORLD;
        }

        @Override
        public World getWorld() {
            return player.world;
        }

        @Override
        public GameEntity getEntityById(int id) {
            return entities.get(id);
        }

        @Override
        public void addEntity(GameEntity entity) {
            entities.put(entity.getId(), entity);
            player.packets.add(new PacketSceneEntityAppearNotify(entity));
        }

        @Override
        public void removeEntity(GameEntity entity, VisionTypeOuterClass.VisionType type) {
            entities.remove(entity.getId());
        }
    }

    public static class TestInventory extends Inventory {
        TestInventory(Player player) {
            super(player);
        }

        @Override
        public boolean removeItem(GameItem item, int count) {
            if (item == null || count < 1 || item.getCount() < count) return false;
            item.setCount(item.getCount() - count);
            return true;
        }
    }

    TestPlayer player;
    WidgetFoodCompanionProtocolTest.TestSession session;
    GameServerPacketHandler router;
    Map<Integer, GadgetData> gadgets;
    Map<Integer, ItemData> items;
    long now;

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        gadgets = new HashMap<>(GameData.getGadgetDataMap());
        items = new HashMap<>(GameData.getItemDataMap());
        player = allocate(TestPlayer.class);
        player.packets = new ArrayList<>();
        player.position = new Position(10, 20, 30);
        player.setSceneId(3);
        player.rotation = new Position();
        player.inventory = new TestInventory(player);
        player.abilities = new AbilityManager(player);
        player.world = allocate(TestWorld.class);
        player.world.player = player;
        player.scene = allocate(TestScene.class);
        player.scene.player = player;
        player.scene.entities = new HashMap<>();
        player.team = new TeamManager(player);
        var avatar = allocate(EntityAvatar.class);
        set(avatar, GameEntity.class, "id", 0x01000001);
        player.team.getActiveTeam().add(avatar);
        var team = allocate(EntityTeam.class);
        set(team, GameEntity.class, "id", 0x09000001);
        player.team.setEntity(team);
        session = allocate(WidgetFoodCompanionProtocolTest.TestSession.class);
        session.player = player;
        router = allocate(GameServerPacketHandler.class);
        set(
                router,
                GameServerPacketHandler.class,
                "handlers",
                new Int2ObjectOpenHashMap<PacketHandler>());
        for (var handler :
                List.of(
                        HandlerSetWidgetSlotReq.class,
                        HandlerWidgetDoBagReq.class,
                        HandlerQuickUseWidgetReq.class,
                        HandlerLaunchFireworksReq.class)) router.registerPacketHandler(handler);
        var rows =
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/GadgetExcelConfigData.json")))
                        .getAsJsonArray();
        for (var def : WidgetGadgets48.definitions()) {
            var row =
                    java.util.stream.StreamSupport.stream(rows.spliterator(), false)
                            .filter(r -> r.getAsJsonObject().get("id").getAsInt() == def.gadgetId())
                            .findFirst()
                            .orElseThrow();
            var data = new Gson().fromJson(row, GadgetData.class);
            assertEquals(def.jsonName(), data.getJsonName());
            GameData.getGadgetDataMap().put(def.gadgetId(), data);
            own(def.materialId());
        }
        own(220005);
        GameData.getGadgetDataMap()
                .put(
                        70500004,
                        new Gson()
                                .fromJson(
                                        "{\"id\":70500004,\"jsonName\":\"SceneObj_Toys_PortableTeleport\",\"type\":\"Gadget\"}",
                                        GadgetData.class));
        now = 10000;
        try {
            set(player, Player.class, "widgetGadgets48", new WidgetGadgets48(player, () -> now));
        } catch (NoSuchFieldException ignored) {
            // Allow the preserved v70 JAR to reproduce the native entry-point failures.
        }
    }

    @AfterEach
    void cleanup() {
        GameData.getGadgetDataMap().clear();
        GameData.getGadgetDataMap().putAll(gadgets);
        GameData.getItemDataMap().clear();
        GameData.getItemDataMap().putAll(items);
    }

    void own(int material) {
        var data =
                new Gson()
                        .fromJson(
                                "{\"id\":"
                                        + material
                                        + ",\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_WIDGET\",\"stackLimit\":9999}",
                                ItemData.class);
        GameData.getItemDataMap().put(material, data);
        player.inventory.getItems().put((long) material, new GameItem(data, 3));
    }

    DynamicMessage raw(String name, Object... fields) throws Exception {
        var descriptor = schema(SCHEMA).findMessageTypeByName(name);
        var result = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2) {
            var field = descriptor.findFieldByNumber((int) fields[i]);
            Object value = fields[i + 1];
            if (field.getJavaType() == Descriptors.FieldDescriptor.JavaType.ENUM)
                value = field.getEnumType().findValueByNumber((int) value);
            result.setField(field, value);
        }
        return result.build();
    }

    void bag(int material) throws Exception {
        var location = raw("LGHOCLDKEEC", 4, raw("BNLPFBMPCMG", 1, 10f, 2, 20f, 3, 31f));
        var creator = raw("LFIAPNCAMDM", 3, location, 14, 2);
        router.handle(
                session, 24229, new byte[0], raw("HHBJCMMJBHK", 5, material, 2016, creator).toByteArray());
    }

    void equip(int material, boolean attach) throws Exception {
        router.handle(
                session,
                25570,
                new byte[0],
                raw("AACHGMPHMJA", 4, attach ? 0 : 1, 7, material).toByteArray());
    }

    Message nativePacket(Class<?> type, String raw, int opcode) throws Exception {
        var packet = player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var converted = Protocol48.outbound(packet);
        assertNotNull(converted, "Packet was dropped by the 4.8 bridge");
        assertEquals(opcode, converted.getOpcode());
        return DynamicMessage.parseFrom(schema(SCHEMA).findMessageTypeByName(raw), converted.getData());
    }

    @ParameterizedTest
    @ValueSource(
            ints = {
                220014, 220015, 220016, 220023, 220038, 220045, 220062, 220072, 220074, 220084, 220096
            })
    void everyEquippedCompanionPublishesItsTeamAbilityAndNativeAttach(int material) throws Exception {
        own(material);
        player.setWidgetId(220008);
        equip(material, true);
        var notify =
                nativePacket(PacketWidgetUseAttachAbilityGroupChangeNotify.class, "NJKCMNMJPLC", 3987);
        assertEquals(material, field(notify, 6));
        assertEquals(true, field(notify, 12));
        assertEquals(220008, player.getWidgetId());
        var names =
                JsonParser.parseString(
                                Files.readString(Path.of("src/main/resources/proto48/widget-companions.json")))
                        .getAsJsonObject();
        int hash =
                emu.grasscutter.utils.Utils.abilityHash(names.get(String.valueOf(material)).getAsString());
        var abilities =
                AbilityChangeNotifyOuterClass.AbilityChangeNotify.parseFrom(
                        player.packets.stream()
                                .filter(PacketAbilityChangeNotify.class::isInstance)
                                .reduce((a, b) -> b)
                                .orElseThrow()
                                .getData());
        assertTrue(
                abilities.getAbilityControlBlock().getAbilityEmbryoListList().stream()
                        .anyMatch(e -> e.getAbilityNameHash() == hash));
    }

    @Test
    void replacingAndDetachingCompanionRemovesTheOldEffectAndSceneEnterRestoresCurrent()
            throws Exception {
        own(220014);
        own(220023);
        equip(220014, true);
        player.packets.clear();
        equip(220023, true);
        var attached =
                player.packets.stream()
                        .filter(PacketWidgetUseAttachAbilityGroupChangeNotify.class::isInstance)
                        .map(
                                p -> {
                                    try {
                                        return WidgetUseAttachAbilityGroupChangeNotifyOuterClass
                                                .WidgetUseAttachAbilityGroupChangeNotify.parseFrom(p.getData());
                                    } catch (Exception e) {
                                        throw new RuntimeException(e);
                                    }
                                })
                        .toList();
        assertEquals(2, attached.size());
        assertEquals(220014, attached.get(0).getMaterialId());
        assertFalse(attached.get(0).getIsAttach());
        assertEquals(220023, attached.get(1).getMaterialId());
        assertTrue(attached.get(1).getIsAttach());
        player.packets.clear();
        WidgetCompanion48.enteredScene(player);
        assertEquals(
                220023,
                field(
                        nativePacket(PacketWidgetUseAttachAbilityGroupChangeNotify.class, "NJKCMNMJPLC", 3987),
                        6));
        equip(220023, false);
        assertFalse(
                (boolean)
                        field(
                                nativePacket(
                                        PacketWidgetUseAttachAbilityGroupChangeNotify.class, "NJKCMNMJPLC", 3987),
                                12));
        assertEquals(0, player.getAttachedWidgetId());
    }

    @ParameterizedTest
    @ValueSource(
            ints = {
                220006, 220017, 220021, 220024, 220026, 220042, 220047, 220064, 220080, 220088, 220098
            })
    void everyPlaceableWidgetCreatesAnOwnedGadgetAndSendsNativeEntityIds(int material)
            throws Exception {
        bag(material);
        assertEquals(1, player.scene.entities.size());
        var entity = player.scene.entities.values().iterator().next();
        assertInstanceOf(EntityGadget.class, entity);
        assertFalse(entity instanceof EntityVehicle);
        assertEquals(10, entity.getPosition().getX());
        assertNotEquals(0, entity.getPosition().getZ());
        var gadget = entity.toProto().getGadget();
        assertEquals(0x01000001, gadget.getOwnerEntityId());
        assertFalse(gadget.hasVehicleInfo());
        assertEquals(0, gadget.getBornTypeValue());
        var appear =
                nativePacket(
                        PacketSceneEntityAppearNotify.class,
                        "LHNIPONJCPF",
                        Protocol48.opcode("SceneEntityAppearNotify"));
        var nativeEntity = (Message) ((List<?>) field(appear, 8)).get(0);
        var nativeGadget = (Message) field(nativeEntity, 13);
        assertEquals(0x01000001, field(nativeGadget, 4));
        assertEquals(0, ((Descriptors.EnumValueDescriptor) field(nativeGadget, 5)).getNumber());
        assertEquals(53, field(nativeGadget, 7));
        assertFalse(nativeGadget.hasField(nativeGadget.getDescriptorForType().findFieldByNumber(46)));
        var data =
                (Message) field(nativePacket(PacketWidgetGadgetDataNotify.class, "GBPGBMPLHCH", 6431), 2);
        assertEquals(List.of(entity.getId()), field(data, 5));
        assertEquals(gadget.getGadgetId(), field(data, 11));
        assertEquals(
                material == 220006 || material == 220017 ? 2 : 3,
                player.inventory.getFirstItem(material).getCount());
    }

    @Test
    void rootAndCreatorLocationsAreBothAcceptedAndMalformedPlacementDoesNotSpendItems()
            throws Exception {
        var pos = raw("BNLPFBMPCMG", 1, 12f, 2, 20f, 3, 32f);
        var location = raw("LGHOCLDKEEC", 4, pos);
        // Use the archived descriptor's named position field rather than an assumed equal tag.
        var positionField =
                schema(SCHEMA).findMessageTypeByName("LGHOCLDKEEC").getFields().stream()
                        .filter(f -> f.getJavaType() == Descriptors.FieldDescriptor.JavaType.MESSAGE)
                        .findFirst()
                        .orElseThrow();
        location =
                DynamicMessage.newBuilder(location.getDescriptorForType())
                        .setField(positionField, pos)
                        .build();
        router.handle(
                session, 24229, new byte[0], raw("HHBJCMMJBHK", 5, 220006, 29, location).toByteArray());
        assertEquals(12, player.getWidgetGadgets48().find(220006).getPosition().getX());
        var bad = raw("BNLPFBMPCMG", 1, Float.NaN);
        var badLocation =
                DynamicMessage.newBuilder(location.getDescriptorForType())
                        .setField(positionField, bad)
                        .build();
        router.handle(
                session, 24229, new byte[0], raw("HHBJCMMJBHK", 5, 220006, 29, badLocation).toByteArray());
        assertEquals(2, player.inventory.getFirstItem(220006).getCount());
        assertEquals(1, player.scene.entities.size());
    }

    @Test
    void retractRequiresOwnershipAndExpirationAndLeavingRemoveBothEntityAndWidgetData()
            throws Exception {
        bag(220017);
        int entity = player.getWidgetGadgets48().find(220017).getId();
        var foreign = raw("LFIAPNCAMDM", 7, entity + 1, 14, 1);
        router.handle(
                session, 24229, new byte[0], raw("HHBJCMMJBHK", 5, 220017, 2016, foreign).toByteArray());
        assertNotNull(player.scene.getEntityById(entity));
        now += 6000;
        player.getWidgetGadgets48().tick();
        assertTrue(player.scene.entities.isEmpty());
        assertTrue(player.getWidgetGadgets48().data().isEmpty());
        bag(220047);
        player.getWidgetGadgets48().clear(player.scene);
        assertTrue(player.scene.entities.isEmpty());
        assertTrue(player.getWidgetGadgets48().data().isEmpty());
    }

    @Test
    void missingItemsAndUnknownMaterialsNeverAcknowledgeAPlacementThatDidNotHappen()
            throws Exception {
        player.inventory.getItems().remove(220047L);
        bag(220047);
        assertTrue(player.scene.entities.isEmpty());
        var reply =
                player.packets.stream()
                        .filter(PacketWidgetDoBagRsp.class::isInstance)
                        .reduce((a, b) -> b)
                        .orElseThrow();
        assertEquals(
                601, WidgetDoBagRspOuterClass.WidgetDoBagRsp.parseFrom(reply.getData()).getRetcode());
        bag(999999);
        assertTrue(player.scene.entities.isEmpty());
        reply =
                player.packets.stream()
                        .filter(PacketWidgetDoBagRsp.class::isInstance)
                        .reduce((a, b) -> b)
                        .orElseThrow();
        assertNotEquals(
                0, WidgetDoBagRspOuterClass.WidgetDoBagRsp.parseFrom(reply.getData()).getRetcode());
    }

    @Test
    void launchingFireworksUsesThePlacedLauncherAndPublishesItsNativeMetadata() throws Exception {
        bag(220047);
        var scheme = raw("CBJPGIANCCA", 9, 1, 13, List.of(220100));
        router.handle(session, 28359, new byte[0], raw("BFHINJHEGLF", 3, scheme).toByteArray());
        assertNotNull(player.getWidgetGadgets48().find(220047));
        var notify = nativePacket(PacketWidgetGadgetAllDataNotify.class, "GLIEILKOEJP", 23557);
        assertEquals(1, ((List<?>) field(notify, 10)).size());
        assertEquals(
                1,
                field(
                        nativePacket(
                                PacketFireworksLaunchDataNotify.class,
                                "CNICBNNGMNH",
                                Protocol48.opcode("FireworksLaunchDataNotify")),
                        8));
    }

    @Test
    void nativeLaunchSelectionIdentifiesTheChosenScheme() throws Exception {
        player.packets.add(
                new PacketFireworksLaunchDataNotify(
                        FireworksLaunchSchemeDataOuterClass.FireworksLaunchSchemeData.newBuilder()
                                .setSchemeId(1)
                                .addFireworksIdList(220100)
                                .build()));
        var message = nativePacket(PacketFireworksLaunchDataNotify.class, "CNICBNNGMNH", 20647);
        assertEquals(1, field(message, 8));
    }

    @ParameterizedTest
    @ValueSource(
            ints = {
                220005, 220006, 220017, 220021, 220024, 220026, 220042, 220047, 220064, 220080, 220088,
                220098
            })
    void shortcutPlacementUsesTheSamePlacementAndSendsARealNativeResponse(int material)
            throws Exception {
        player.setWidgetId(material);
        var location = raw("LGHOCLDKEEC", 4, raw("BNLPFBMPCMG", 1, 10f, 2, 20f, 3, 31f));
        router.handle(session, 27030, new byte[0], raw("JPNOMFCJILO", 795, location).toByteArray());
        var response = nativePacket(PacketQuickUseWidgetRsp.class, "HEBKOJEGKBI", 22542);
        assertEquals(0, field(response, 5));
        assertEquals(material, field(response, 10));
        assertEquals(1, player.scene.entities.size());
        assertEquals(
                material == 220005 || material == 220006 || material == 220017 ? 2 : 3,
                player.inventory.getFirstItem(material).getCount());
    }

    @Test
    void creatorReplacementRetractAndQuickLocationUseTheRequestedPosition() throws Exception {
        var location = raw("LGHOCLDKEEC", 4, raw("BNLPFBMPCMG", 1, 12f, 2, 20f, 3, 32f));
        var creator = raw("LFIAPNCAMDM", 3, location, 14, 2);
        bag(220047);
        int old = player.getWidgetGadgets48().find(220047).getId();
        router.handle(
                session, 24229, new byte[0], raw("HHBJCMMJBHK", 5, 220047, 2016, creator).toByteArray());
        var entity = player.getWidgetGadgets48().find(220047);
        assertEquals(12, entity.getPosition().getX());
        assertNull(player.scene.getEntityById(old));
        assertEquals(1, player.scene.entities.size());
        creator = raw("LFIAPNCAMDM", 7, entity.getId(), 14, 1);
        router.handle(
                session, 24229, new byte[0], raw("HHBJCMMJBHK", 5, 220047, 2016, creator).toByteArray());
        assertTrue(player.scene.entities.isEmpty());
        player.setWidgetId(220021);
        router.handle(session, 27030, new byte[0], raw("JPNOMFCJILO", 795, location).toByteArray());
        assertEquals(12, player.getWidgetGadgets48().find(220021).getPosition().getX());
    }
}
