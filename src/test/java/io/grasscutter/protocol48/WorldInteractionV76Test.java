package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.config.Configuration;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.*;
import emu.grasscutter.data.common.*;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.*;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.utils.JsonUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class WorldInteractionV76Test {
    static final String SCHEMA = "world-interaction-v76.pb";
    static final Gson SAVE_JSON =
            new GsonBuilder()
                    .setExclusionStrategies(
                            new ExclusionStrategy() {
                                @Override
                                public boolean shouldSkipField(FieldAttributes field) {
                                    return field.getAnnotation(dev.morphia.annotations.Transient.class) != null;
                                }

                                @Override
                                public boolean shouldSkipClass(Class<?> type) {
                                    return false;
                                }
                            })
                    .create();

    public static class TestPlayer extends Player {
        TestWorld world;
        TestScene scene;
        PlayerProgress progress;
        TestInventory inventory;
        Position position;
        List<BasePacket> packets;
        int saves;
        Map<Integer, Set<Integer>> points, areas;

        @Override
        public int getUid() {
            return 123;
        }

        @Override
        public World getWorld() {
            return world;
        }

        @Override
        public Scene getScene() {
            return scene;
        }

        @Override
        public int getSceneId() {
            return scene.sceneId;
        }

        @Override
        public PlayerProgress getPlayerProgress() {
            return progress;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        @Override
        public Position getPosition() {
            return position;
        }

        @Override
        public Set<Integer> getUnlockedScenePoints(int id) {
            return points.computeIfAbsent(id, k -> new HashSet<>());
        }

        @Override
        public Set<Integer> getUnlockedSceneAreas(int id) {
            return areas.computeIfAbsent(id, k -> new HashSet<>());
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public void save() {
            saves++;
        }
    }

    public static class TestWorld extends World {
        TestPlayer host;
        int next;

        TestWorld() {
            super(null);
        }

        @Override
        public Player getHost() {
            return host;
        }

        @Override
        public int getHostPeerId() {
            return 1;
        }

        @Override
        public int getNextEntityId(EntityIdType type) {
            return (4 << 24) + ++next;
        }
    }

    public static class TestManager extends SceneScriptManager {
        SceneGroupInstance instance;

        TestManager() {
            super(null);
        }

        @Override
        public SceneGroupInstance getGroupInstanceById(int id) {
            return instance;
        }
    }

    public static class TestScene extends Scene {
        TestWorld world;
        TestManager manager;
        int sceneId = 3;
        Map<Integer, GameEntity> entities;
        List<BasePacket> packets;

        TestScene() {
            super(null, null);
        }

        @Override
        public int getId() {
            return sceneId;
        }

        @Override
        public World getWorld() {
            return world;
        }

        @Override
        public SceneScriptManager getScriptManager() {
            return manager;
        }

        @Override
        public Map<Integer, GameEntity> getEntities() {
            return entities;
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            packets.add(packet);
        }
    }

    public static class TestTab implements InventoryTab {
        Map<Integer, GameItem> items;
        int capacity = 10000;

        @Override
        public GameItem getItemById(int id) {
            return items.get(id);
        }

        @Override
        public void onAddItem(GameItem item) {}

        @Override
        public void onRemoveItem(GameItem item) {}

        @Override
        public int getSize() {
            return items.size();
        }

        @Override
        public int getMaxCapacity() {
            return capacity;
        }

        @Override
        public int getItemCountById(int id) {
            return items.containsKey(id) ? items.get(id).getCount() : 0;
        }
    }

    public static class TestInventory extends Inventory {
        TestTab tab;
        Map<Integer, Integer> granted;
        boolean failPayment;

        TestInventory() {
            super(null);
        }

        @Override
        public GameItem getItemById(int id) {
            return tab.items.get(id);
        }

        @Override
        public InventoryTab getInventoryTabByItemId(int id) {
            return tab;
        }

        @Override
        public InventoryTab getInventoryTab(ItemType type) {
            return tab;
        }

        @Override
        public boolean removeItem(GameItem item, int count) {
            if (failPayment || item == null || item.getCount() < count) return false;
            item.setCount(item.getCount() - count);
            return true;
        }

        @Override
        public void addItemParamDatas(Collection<ItemParamData> items, ActionReason reason) {
            items.forEach(x -> granted.merge(x.getId(), x.getCount(), Integer::sum));
        }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;

        TestSession() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public SessionState getState() {
            return SessionState.ACTIVE;
        }

        @Override
        public void send(BasePacket packet) {
            player.sendPacket(packet);
        }
    }

    TestPlayer player;
    TestSession session;
    GameServerPacketHandler router;
    Map<Integer, ItemData> savedItems;
    Map<Integer, GadgetData> savedGadgets;
    Map<Integer, ScenePointEntry> savedPoints;
    SceneNpcBornData savedNpc;
    boolean questing;

    @BeforeEach
    void setup() throws Exception {
        if (ScriptLoader.getEngine() == null) ScriptLoader.init();
        questing = Configuration.GAME_OPTIONS.questing.enabled;
        Configuration.GAME_OPTIONS.questing.enabled = false;
        savedItems = new HashMap<>(GameData.getItemDataMap());
        savedGadgets = new HashMap<>(GameData.getGadgetDataMap());
        savedPoints = new HashMap<>(GameData.getScenePointEntryMap());
        savedNpc = GameData.getSceneNpcBornData().get(3);
        player = allocate(TestPlayer.class);
        player.world = allocate(TestWorld.class);
        player.world.host = player;
        player.scene = allocate(TestScene.class);
        player.scene.sceneId = 3;
        player.scene.world = player.world;
        player.scene.entities = new HashMap<>();
        player.scene.packets = new ArrayList<>();
        player.scene.manager = allocate(TestManager.class);
        set(player.scene, Scene.class, "scriptManager", player.scene.manager);
        set(player.scene, Scene.class, "npcBornEntrySet", new HashSet<SceneNpcBornEntry>());
        player.progress = new PlayerProgress();
        player.position = new Position(3466.625f, 459.104f, 3668.075f);
        player.points = new HashMap<>();
        player.areas = new HashMap<>();
        player.packets = new ArrayList<>();
        player.inventory = allocate(TestInventory.class);
        player.inventory.tab = new TestTab();
        player.inventory.tab.items = new HashMap<>();
        player.inventory.granted = new HashMap<>();
        Set<Integer> needed = new HashSet<>(Set.of(302));
        FountainOffering48.levels().forEach(r -> r.rewards().forEach(x -> needed.add(x.getId())));
        for (var table : List.of("Material", "HomeWorldFurniture"))
            for (var data :
                    JsonUtils.loadToList(
                            Path.of("resources/ExcelBinOutput/" + table + "ExcelConfigData.json"),
                            ItemData.class))
                if (needed.contains(data.getId())) GameData.getItemDataMap().put(data.getId(), data);
        // The 4.8 cost item is a normal material stack.
        var sigil =
                new Gson()
                        .fromJson(
                                "{\"id\":302,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_EXCHANGE\",\"stackLimit\":99999}",
                                ItemData.class);
        GameData.getItemDataMap().put(302, sigil);
        player.inventory.tab.items.put(302, new GameItem(sigil, 300));
        for (var data :
                JsonUtils.loadToList(
                        Path.of("resources/ExcelBinOutput/GadgetExcelConfigData.json"), GadgetData.class))
            if (data.getId() == 70330637) GameData.getGadgetDataMap().put(data.getId(), data);
        var fountain =
                new EntityGadget(player.scene, 70330637, player.position.clone(), new Position());
        fountain.setGroupId(133402086);
        fountain.setConfigId(86001);
        fountain.buildContent();
        player.scene.entities.put(fountain.getId(), fountain);
        session = allocate(TestSession.class);
        session.player = player;
        router = allocate(GameServerPacketHandler.class);
        set(
                router,
                GameServerPacketHandler.class,
                "handlers",
                new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerOfferingInteractReq.class);
        router.registerPacketHandler(HandlerPlayerOfferingReq.class);
        router.registerPacketHandler(HandlerTakeOfferingLevelRewardReq.class);
    }

    @AfterEach
    void cleanup() {
        GameData.getItemDataMap().clear();
        GameData.getItemDataMap().putAll(savedItems);
        GameData.getGadgetDataMap().clear();
        GameData.getGadgetDataMap().putAll(savedGadgets);
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointEntryMap().putAll(savedPoints);
        if (savedNpc == null) GameData.getSceneNpcBornData().remove(3);
        else GameData.getSceneNpcBornData().put(3, savedNpc);
        Configuration.GAME_OPTIONS.questing.enabled = questing;
    }

    void request(String type, int opcode, int... fields) throws Exception {
        router.handle(
                session, opcode, new byte[0], message(SCHEMA, type, fields).build().toByteArray());
    }

    DynamicMessage response(String nativeType, int opcode) throws Exception {
        for (int i = player.packets.size() - 1; i >= 0; i--) {
            var wire = Protocol48.outbound(player.packets.get(i));
            if (wire != null && wire.getOpcode() == opcode)
                return DynamicMessage.parseFrom(
                        schema(SCHEMA).findMessageTypeByName(nativeType), wire.getData());
        }
        fail("Missing native response " + opcode);
        return null;
    }

    @Test
    void fountainEntityCarriesOfferingIdAndTheInteractionFlag() throws Exception {
        var gadget = (EntityGadget) player.scene.entities.values().iterator().next();
        var data = gadget.toProto().getGadget();
        assertTrue(data.getIsEnableInteract());
        assertTrue(data.hasOfferingInfo());
        assertEquals(7, data.getOfferingInfo().getOfferingId());
        var raw = Protocol48.outbound("SceneGadgetInfo", data.toByteArray());
        var fields = UnknownFieldSet.parseFrom(raw);
        assertFalse(fields.getField(44).getLengthDelimitedList().isEmpty());
        var offering =
                DynamicMessage.parseFrom(
                        schema(SCHEMA).findMessageTypeByName("AEBHNKLPPBI"),
                        fields.getField(44).getLengthDelimitedList().get(0));
        assertEquals(7, field(offering, 1));
    }

    @Test
    void nativeInteractOpensTheFountainWithoutDeletingItOrChargingSigils() throws Exception {
        request("GAMKFPIPJOE", 9632, 5, 7);
        var rsp = response("MFLMMPNGGAC", 6582);
        assertEquals(0, field(rsp, 6));
        assertEquals(7, field((Message) field(rsp, 4), 2));
        assertEquals(300, player.inventory.tab.items.get(302).getCount());
        assertEquals(1, player.scene.entities.size());
    }

    @Test
    void nativeOfferingPaysThirtySigilsAndPersistsOneLevel() throws Exception {
        request("IFBJGCKMMAM", 6790, 8, 7);
        assertEquals(1, player.progress.getFontaineOfferingLevel());
        assertEquals(270, player.inventory.tab.items.get(302).getCount());
        assertEquals(0, field(response("MOAHBPBLABG", 20130), 11));
        assertTrue(player.saves > 0);
        var saved = SAVE_JSON.toJson(player.progress);
        var restored = SAVE_JSON.fromJson(saved, PlayerProgress.class);
        assertEquals(1, restored.getFontaineOfferingLevel());
    }

    @Test
    void failedPaymentCannotGiveAFreeOfferingLevel() throws Exception {
        player.inventory.failPayment = true;
        request("IFBJGCKMMAM", 6790, 8, 7);
        assertEquals(0, player.progress.getFontaineOfferingLevel());
        assertEquals(300, player.inventory.tab.items.get(302).getCount());
        assertNotEquals(0, field(response("MOAHBPBLABG", 20130), 11));
    }

    @Test
    void insufficientSigilsAndMaximumLevelDoNotConsume() throws Exception {
        player.inventory.tab.items.get(302).setCount(29);
        request("IFBJGCKMMAM", 6790, 8, 7);
        assertEquals(0, player.progress.getFontaineOfferingLevel());
        player.inventory.tab.items.get(302).setCount(300);
        player.progress.setFontaineOfferingLevel(50);
        request("IFBJGCKMMAM", 6790, 8, 7);
        assertEquals(300, player.inventory.tab.items.get(302).getCount());
    }

    @Test
    void distantForeignAndUnknownOfferingRequestsCannotCharge() throws Exception {
        player.position = new Position();
        request("IFBJGCKMMAM", 6790, 8, 7);
        assertEquals(0, player.progress.getFontaineOfferingLevel());
        request("GAMKFPIPJOE", 9632, 5, 2);
        assertNotEquals(0, field(response("MFLMMPNGGAC", 6582), 6));
    }

    @Test
    void levelRewardIsGrantedOnceAndClaimSurvivesSerialization() throws Exception {
        player.progress.setFontaineOfferingLevel(1);
        request("DDKFPLOFEOL", 22410, 13, 7, 15, 1);
        assertEquals(0, field(response("JHOMEMOFBLH", 27634), 2));
        assertEquals(1, field(response("JHOMEMOFBLH", 27634), 8));
        assertFalse(player.inventory.granted.isEmpty());
        var once = new HashMap<>(player.inventory.granted);
        request("DDKFPLOFEOL", 22410, 13, 7, 15, 1);
        assertEquals(once, player.inventory.granted);
        assertNotEquals(0, field(response("JHOMEMOFBLH", 27634), 2));
        var restored = SAVE_JSON.fromJson(SAVE_JSON.toJson(player.progress), PlayerProgress.class);
        assertEquals(Set.of(1), restored.getFontaineOfferingRewards());
    }

    @Test
    void allFiftyRewardsResolveAndAreGrantedExactlyOnce() throws Exception {
        player.progress.setFontaineOfferingLevel(50);
        var expected = new HashMap<Integer, Integer>();
        for (var level : FountainOffering48.levels()) {
            level.rewards().forEach(r -> expected.merge(r.getId(), r.getCount(), Integer::sum));
            request("DDKFPLOFEOL", 22410, 13, 7, 15, level.level());
            assertEquals(0, field(response("JHOMEMOFBLH", 27634), 2), "Level " + level.level());
        }
        assertEquals(expected, player.inventory.granted);
        assertEquals(50, player.progress.getFontaineOfferingRewards().size());
    }

    @Test
    void offeringProgressSurvivesTheRealMorphiaCodecAndOldSavesDefaultToZero() {
        try (var client =
                com.mongodb.client.MongoClients.create(
                        "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100")) {
            var mapper =
                    dev.morphia.Morphia.createDatastore(client, "offering_v76_codec_test").getMapper();
            mapper.map(PlayerProgress.class);
            var old = mapper.fromDocument(PlayerProgress.class, new org.bson.Document());
            assertEquals(0, old.getFontaineOfferingLevel());
            assertFalse(old.isFontaineOfferingInteracted());
            assertTrue(old.getFontaineOfferingRewards().isEmpty());
            player.progress.setFontaineOfferingLevel(17);
            player.progress.setFontaineOfferingInteracted(true);
            player.progress.getFontaineOfferingRewards().addAll(Set.of(1, 3, 17));
            var restored = mapper.fromDocument(PlayerProgress.class, mapper.toDocument(player.progress));
            assertEquals(17, restored.getFontaineOfferingLevel());
            assertTrue(restored.isFontaineOfferingInteracted());
            assertEquals(Set.of(1, 3, 17), restored.getFontaineOfferingRewards());
        }
    }

    @Test
    void lockedRewardAndFullInventoryDoNotRecordClaims() throws Exception {
        request("DDKFPLOFEOL", 22410, 13, 7, 15, 1);
        assertTrue(player.progress.getFontaineOfferingRewards().isEmpty());
        player.progress.setFontaineOfferingLevel(1);
        player.inventory.tab.capacity = player.inventory.tab.getSize();
        request("DDKFPLOFEOL", 22410, 13, 7, 15, 1);
        assertTrue(player.progress.getFontaineOfferingRewards().isEmpty());
        assertTrue(player.inventory.granted.isEmpty());
    }

    static Stream<Integer> lateStatues() {
        return Stream.of(1290, 4905, 4906, 5900, 5901, 5902, 5903, 5904, 5905, 5906, 5907);
    }

    @ParameterizedTest
    @MethodSource("lateStatues")
    void lateStatueNpcIsActivatedOnlyAfterItsPointAndAreaAreUnlocked(int npcId) throws Exception {
        var points =
                JsonParser.parseString(
                                Files.readString(Path.of("resources/BinOutput/Scene/Point/scene3_point.json")))
                        .getAsJsonObject()
                        .getAsJsonObject("points");
        var definition =
                points.entrySet().stream()
                        .filter(
                                e ->
                                        e.getValue().getAsJsonObject().has("npcId")
                                                && e.getValue().getAsJsonObject().get("npcId").getAsInt() == npcId)
                        .findFirst()
                        .orElseThrow();
        var point = new Gson().fromJson(definition.getValue(), PointData.class);
        point.setId(Integer.parseInt(definition.getKey()));
        GameData.getScenePointEntryMap().clear();
        GameData.getScenePointEntryMap().put((3 << 16) + point.getId(), new ScenePointEntry(3, point));
        var data =
                JsonUtils.loadToClass(
                        Path.of("resources/BinOutput/Scene/SceneNpcBorn/scene3_npcborn.json"),
                        SceneNpcBornData.class);
        var npc =
                data.getBornPosList().stream()
                        .filter(e -> e.getConfigId() == npcId)
                        .findFirst()
                        .orElseThrow();
        data.setBornPosList(List.of(npc));
        data.setIndex(
                SceneIndexManager.buildIndex(3, data.getBornPosList(), e -> e.getPos().toPoint()));
        GameData.getSceneNpcBornData().put(3, data);
        player.position = npc.getPos().clone();
        player.getUnlockedScenePoints(3).add(point.getId());
        player.scene.loadNpcForPlayerEnter(player);
        assertTrue(player.scene.packets.isEmpty());
        player.getUnlockedSceneAreas(3).add(point.getAreaId());
        Configuration.GAME_OPTIONS.questing.enabled = true;
        player.scene.loadNpcForPlayerEnter(player);
        assertTrue(player.scene.packets.isEmpty());
        Configuration.GAME_OPTIONS.questing.enabled = false;
        player.scene.loadNpcForPlayerEnter(player);
        assertEquals(1, player.scene.packets.size());
        var wire = Protocol48.outbound(player.scene.packets.get(0));
        assertNotNull(wire);
        assertEquals(25964, wire.getOpcode());
        player.scene.loadNpcForPlayerEnter(player);
        assertEquals(1, player.scene.packets.size());
    }

    @Test
    void staticRecoveryLinksFountainButPreservesExistingAuthoredGroups() throws Exception {
        var block = new SceneBlock();
        block.id = 3402;
        block.sceneId = 3;
        block.load(3, ScriptLoader.getEngine().createBindings());
        assertTrue(block.isLoaded());
        assertTrue(block.groups.containsKey(133402086));
        var original = block.groups.get(133402086);
        assertEquals(0, StaticSceneRecovery48.addMissingGroups(block));
        assertSame(original, block.groups.get(133402086));
        assertNotNull(original.load(3).getBindings());
        assertEquals(70330637, original.gadgets.get(86001).gadget_id);
    }

    @Test
    void fullStaticManifestReferencesReal4_8DefinitionsAndLoadsEveryGroup() throws Exception {
        var report =
                JsonParser.parseString(
                                Files.readString(
                                        Path.of("src/main/resources/proto48/static-scene-groups-v76.json")))
                        .getAsJsonObject()
                        .getAsJsonArray("groups");
        int gadgets = 0, monsters = 0;
        var scene = ScriptLoader.getSceneMeta(3);
        Set<Integer> ids = new HashSet<>();
        for (var entry : report) {
            var row = entry.getAsJsonObject();
            int id = row.get("groupId").getAsInt();
            assertTrue(
                    scene.blocks.containsKey(row.get("blockId").getAsInt()), "Unreachable group " + id);
            assertTrue(ids.add(id));
            var group = SceneGroup.of(id).load(3);
            assertNotNull(group.init_config);
            assertEquals(1, group.init_config.suite);
            assertEquals(1, group.suites.size());
            assertTrue(group.triggers.isEmpty());
            assertTrue(group.regions.isEmpty());
            assertEquals(1, group.findInitSuiteIndex(0));
            gadgets += group.gadgets.size();
            monsters += group.monsters.size();
        }
        assertEquals(861, ids.size());
        assertEquals(2049, gadgets);
        assertEquals(728, monsters);
    }
}
