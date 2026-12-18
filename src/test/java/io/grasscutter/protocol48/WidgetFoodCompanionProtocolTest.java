package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.WidgetSlotTagOuterClass.WidgetSlotTag;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class WidgetFoodCompanionProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    static {
        try (var input = WidgetFoodCompanionProtocolTest.class.getResourceAsStream("/protocol48/widgets-score-photo-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }
    public static class TestPlayer extends Player {
        Inventory inventory;
        List<BasePacket> packets;
        int saves;
        @Override public Inventory getInventory() { return inventory; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() { saves++; }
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
    private Map<Integer, ItemData> oldItems;

    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        oldItems = new HashMap<>(GameData.getItemDataMap());
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.packets = new ArrayList<>(); player.inventory = new Inventory(player);
        item(220008, false); item(108001, true); item(108002, true); item(220014, false);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class); session.player = player;
        router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var field = GameServerPacketHandler.class.getDeclaredField("handlers"); field.setAccessible(true);
        field.set(router, new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerSetUpLunchBoxWidgetReq.class);
        router.registerPacketHandler(HandlerSetWidgetSlotReq.class);
        router.registerPacketHandler(HandlerWidgetDoBagReq.class);
    }
    @AfterEach void restore() {
        GameData.getItemDataMap().clear(); GameData.getItemDataMap().putAll(oldItems);
    }
    private void item(int id, boolean food) {
        var definition = JSON.fromJson("{\"id\":" + id + ",\"stackLimit\":9999,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\""
                + (food ? "MATERIAL_FOOD" : "MATERIAL_WIDGET") + "\"}", ItemData.class);
        GameData.getItemDataMap().put(id, definition);
        var item = new GameItem(definition, 10); player.inventory.getItems().put((long) id, item);
    }
    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }
    private static DynamicMessage.Builder message(String name) {
        return DynamicMessage.newBuilder(NATIVE.findMessageTypeByName(name));
    }
    private static void integer(DynamicMessage.Builder builder, int tag, int value) {
        var field = builder.getDescriptorForType().findFieldByNumber(tag);
        builder.setField(field, field.getType() == Descriptors.FieldDescriptor.Type.ENUM
                ? field.getEnumType().findValueByNumber(value) : value);
    }
    private Message wire(BasePacket packet, int opcode, String name) throws Exception {
        var converted = Protocol48.outbound(packet); assertNotNull(converted); assertEquals(opcode, converted.getOpcode());
        var result = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(name), converted.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty()); return result;
    }
    private Message last(int opcode, String name) throws Exception {
        return wire(player.packets.get(player.packets.size() - 1), opcode, name);
    }
    private Message configure(Map<Integer, Integer> values) throws Exception {
        var lunch = message("IDPHEMENPPP"); var map = lunch.getDescriptorForType().findFieldByNumber(9);
        for (var entry : values.entrySet()) {
            var element = DynamicMessage.newBuilder(map.getMessageType());
            element.setField(map.getMessageType().findFieldByNumber(1), entry.getKey());
            element.setField(map.getMessageType().findFieldByNumber(2), entry.getValue());
            lunch.addRepeatedField(map, element.build());
        }
        var req = message("MFCLMLDMELL"); req.setField(req.getDescriptorForType().findFieldByNumber(15), lunch.build());
        router.handle(session, 26965, new byte[0], req.build().toByteArray());
        return last(26489, "DENPHAJEGJB");
    }
    @Test void savesBothFoodSlotsWithoutConsumingFoodAndPublishesThemAtLogin() throws Exception {
        assertEquals(0, field(configure(Map.of(1,108001,2,108002)),2));
        assertEquals(Map.of(1,108001,2,108002), player.getLunchBoxData().getSlotMaterialMapMap());
        assertEquals(10, player.inventory.getItems().get(108001L).getCount()); assertEquals(1, player.saves);
        var login = wire(new PacketAllWidgetDataNotify(player),24640,"JNMPOGLGNAD");
        var lunch = (Message) field(login,15); assertEquals(2, ((List<?>) field(lunch,9)).size());
        configure(Map.of(1,108001,2,108002)); assertEquals(1, player.saves);
    }
    @ParameterizedTest @ValueSource(ints={-1,0,3,999})
    void rejectsSlotsOutsideTheNativeHpAndReviveSlots(int slot) throws Exception {
        assertEquals(Retcode.RET_LUNCH_BOX_DATA_ERROR.getNumber(),field(configure(Map.of(slot,108001)),2));
        assertTrue(player.getLunchBoxData().getSlotMaterialMapMap().isEmpty()); assertEquals(0,player.saves);
    }
    @Test void rejectsNonFoodUnownedFoodAndMissingNreWithoutChangingConfiguration() throws Exception {
        configure(Map.of(1,108001));
        assertNotEquals(0,field(configure(Map.of(1,220014)),2));
        assertNotEquals(0,field(configure(Map.of(1,108003)),2));
        player.inventory.getItems().remove(220008L);
        assertEquals(Retcode.RET_ITEM_NOT_EXIST.getNumber(),field(configure(Map.of(1,108002)),2));
        assertEquals(Map.of(1,108001),player.getLunchBoxData().getSlotMaterialMapMap());
    }
    @Test void zeroAndEmptyConfigurationsClearSlots() throws Exception {
        configure(Map.of(1,108001,2,108002)); configure(Map.of(1,0,2,108002));
        assertEquals(Map.of(2,108002),player.getLunchBoxData().getSlotMaterialMapMap());
        configure(Map.of()); assertTrue(player.getLunchBoxData().getSlotMaterialMapMap().isEmpty());
    }
    @Test void aLegacyPlayerHasEmptyFoodSlotsAndPrivateSavedValuesRestore() throws Exception {
        assertTrue(player.getLunchBoxData().getSlotMaterialMapMap().isEmpty());
        var field = Player.class.getDeclaredField("lunchBoxFoodMap"); field.setAccessible(true);
        field.set(player,new HashMap<>(Map.of(1,108001,2,108002)));
        assertEquals(Map.of(1,108001,2,108002),player.getLunchBoxData().getSlotMaterialMapMap());
    }
    @ParameterizedTest @ValueSource(ints={108011,108012,108013})
    void realRecoveryDishesCanBeConfiguredAlongsideARevivalDish(int id) throws Exception {
        var rows=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(
                java.nio.file.Path.of("resources/ExcelBinOutput/MaterialExcelConfigData.json"))).getAsJsonArray();
        var row=java.util.stream.StreamSupport.stream(rows.spliterator(),false)
                .filter(x->x.getAsJsonObject().get("id").getAsInt()==id).findFirst().orElseThrow();
        var definition=JSON.fromJson(row,ItemData.class);
        assertEquals(MaterialType.MATERIAL_NOTICE_ADD_HP,definition.getMaterialType());
        GameData.getItemDataMap().put(id,definition);player.inventory.getItems().put((long)id,new GameItem(definition,10));
        var reviveRow=java.util.stream.StreamSupport.stream(rows.spliterator(),false)
                .filter(x->x.getAsJsonObject().get("id").getAsInt()==108005).findFirst().orElseThrow();
        var revive=JSON.fromJson(reviveRow,ItemData.class);assertEquals(MaterialType.MATERIAL_FOOD,revive.getMaterialType());
        GameData.getItemDataMap().put(108005,revive);player.inventory.getItems().put(108005L,new GameItem(revive,10));
        assertEquals(0,field(configure(Map.of(1,108005,2,id)),2));
        assertEquals(Map.of(1,108005,2,id),player.getLunchBoxData().getSlotMaterialMapMap());
        assertEquals(10,player.inventory.getItems().get((long)id).getCount());
        assertNotNull(wire(new PacketAllWidgetDataNotify(player),24640,"JNMPOGLGNAD"));
    }
    @ParameterizedTest @ValueSource(ints={220014,220015,220016,220023,220038,220045,220062,220072,220074,220084,220096})
    void omittedTagsEquipCompanionsWithoutReplacingTheQuickUseGadget(int id) throws Exception {
        item(id,false); player.setWidgetId(220008);
        var req=message("AACHGMPHMJA"); integer(req,4,0); integer(req,7,id);
        router.handle(session,25570,new byte[0],req.build().toByteArray());
        assertEquals(id,player.getWidgetSlotMaterial(WidgetSlotTag.WIDGET_SLOT_TAG_ATTACH_AVATAR));
        assertEquals(220008,player.getWidgetId()); assertEquals(1,player.saves);
        var notify=wire(player.packets.get(0),24432,"HJICEAFKJKM");
        var slot=(Message)field(notify,12); assertEquals(id,field(slot,8));
        assertEquals(1,((Descriptors.EnumValueDescriptor)field(slot,10)).getNumber());
        var login=wire(new PacketAllWidgetDataNotify(player),24640,"JNMPOGLGNAD");
        assertEquals(2,((List<?>)field(login,10)).size());
    }
    @ParameterizedTest @ValueSource(ints={220003,220008,220026,220047,220086})
    void ordinaryToolsKeepTheirQuickUseDefault(int id) {
        assertEquals(List.of(WidgetSlotTag.WIDGET_SLOT_TAG_QUICK_USE),WidgetSlots48.defaults(id));
        assertFalse(WidgetSlots48.isCompanion(id));
    }
    @Test void bagUseAlsoReplacesTheCompanionAndAcknowledgesTheMaterial() throws Exception {
        player.setWidgetId(220008);
        var req=message("HHBJCMMJBHK"); integer(req,5,220014);
        router.handle(session,24229,new byte[0],req.build().toByteArray());
        assertEquals(220014,player.getWidgetSlotMaterial(WidgetSlotTag.WIDGET_SLOT_TAG_ATTACH_AVATAR));
        assertEquals(220008,player.getWidgetId());
        var reply=last(22606,"ICFKDDODPGD"); assertEquals(0,field(reply,2));assertEquals(220014,field(reply,10));
    }
    @Test void aMissingCompanionDoesNotChangeEitherSlot() throws Exception {
        player.inventory.getItems().remove(220014L); player.setWidgetId(220008);
        var req=message("HHBJCMMJBHK"); integer(req,5,220014);
        router.handle(session,24229,new byte[0],req.build().toByteArray());
        assertEquals(Retcode.RET_ITEM_NOT_EXIST.getNumber(),field(last(22606,"ICFKDDODPGD"),2));
        assertEquals(220008,player.getWidgetId()); assertEquals(0,player.saves);
    }
}
