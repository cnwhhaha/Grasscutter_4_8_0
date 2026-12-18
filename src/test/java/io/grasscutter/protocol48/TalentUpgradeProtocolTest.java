package io.grasscutter.protocol48;

import static emu.grasscutter.game.props.FightProperty.FIGHT_PROP_MAX_HP;
import static emu.grasscutter.game.props.PlayerProperty.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.ProudSkillData;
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
class TalentUpgradeProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final long GUID = 0x1234567800000059L;
    private static final int[] AVATARS = {10000005, 10000015, 10000021, 10000042, 10000089, 10000096};

    static {
        try (var input = TalentUpgradeProtocolTest.class.getResourceAsStream(
                "/protocol48/talents-gadgets-4.8.pb")) {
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
                "/protocol48/talent-upgrade-resources-4.8.json"), StandardCharsets.UTF_8)) {
            var tables = JSON.fromJson(input, JsonObject.class);
            for (var type : List.of(AvatarData.class, AvatarPromoteData.class, AvatarCurveData.class,
                    AvatarLevelData.class, ItemData.class, AvatarSkillData.class, ProudSkillData.class, AvatarSkillDepotData.class)) loadTable(type, tables.getAsJsonArray(type.getSimpleName()));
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
        handler.registerPacketHandler(HandlerAvatarSkillUpgradeReq.class);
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

    private void selectAvatar(int id) throws Exception {
        avatar = new TestAvatar(player, GameData.getAvatarDataMap().get(id));
        player.avatars.getAvatars().clear();
        player.avatars.getAvatars().put(id, avatar);
        avatar.recalcStats();
        var depot = GameData.getAvatarSkillDepotDataMap().get(avatar.data.getSkillDepotId());
        set(avatar, Avatar.class, "skillDepotId", depot.getId()); set(avatar, Avatar.class, "skillDepot", depot);
        depot.getSkillsAndEnergySkill().forEach(skill -> avatar.getSkillLevelMap().put(skill,1));
        avatar.setPromoteLevel(6); avatar.saves = 0;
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

    private int skill() { return avatar.getSkillLevelMap().keySet().stream().filter(id -> GameData.getAvatarSkillDataMap().get(id).getProudSkillGroupId()>0).findFirst().orElseThrow(); }
    private ProudSkillData next(int skill) {
        return GameData.getProudSkillDataMap().get(GameData.getAvatarSkillDataMap().get(skill).getProudSkillGroupId()*100+avatar.getSkillLevelMap().get(skill)+1);
    }
    private void payFor(ProudSkillData cost) {
        if(cost.getCostItems()!=null) cost.getCostItems().stream().filter(i -> i.getId()>0 && i.getCount()>0).forEach(i -> material(i.getId(),i.getCount()));
    }
    private void upgrade(long guid,int skill,int old) { handler.handle(session,8163,new byte[0],message("JPNNMLBJCGJ",4,guid,9,old,12,skill).toByteArray()); }
    private DynamicMessage result() throws Exception { return reply(PacketAvatarSkillUpgradeRsp.class,20841,"GFILHEJFFPB"); }
    @ParameterizedTest @ValueSource(ints={10000005,10000015,10000021,10000042,10000089,10000096})
    void actualPlayableTalentsConsumeTheirRealCostsAndSendNativeLevels(int id) throws Exception {
        selectAvatar(id);
        var skills = new ArrayList<>(avatar.getSkillLevelMap().keySet()); assertFalse(skills.isEmpty());
        for(int skill:skills) {
            var cost=next(skill); assertNotNull(cost); payFor(cost); int mora=player.mora; int saves=avatar.saves; player.packets.clear();
            upgrade(GUID,skill,1); assertEquals(2,avatar.getSkillLevelMap().get(skill)); assertEquals(saves+1,avatar.saves);
            assertEquals(mora-cost.getCoinCost(),player.mora);
            for(var item:cost.getCostItems()) if(item.getId()>0) assertEquals(0,player.inventory.getItemCountById(item.getId()));
            var rsp=result(); assertEquals(0,field(rsp,8)); assertEquals(GUID,field(rsp,15)); assertEquals(skill,field(rsp,7));
            assertEquals(2,field(rsp,1)); assertEquals(1,field(rsp,13)); assertTrue(rsp.getUnknownFields().asMap().isEmpty());
            var notify=reply(PacketAvatarSkillChangeNotify.class,29763,"CGCJAOBHKGD");
            assertEquals(GUID,field(notify,12)); assertEquals(skill,field(notify,4)); assertEquals(2,field(notify,3)); assertEquals(1,field(notify,10));
            assertEquals(avatar.getSkillDepotId(),field(notify,9));
        }
    }
    @Test void missingMaterialsReplyWithoutChangingLevelOrMora() throws Exception {
        int skill=skill(),mora=player.mora; upgrade(GUID,skill,1); assertNotEquals(0,field(result(),8));
        assertEquals(1,avatar.getSkillLevelMap().get(skill)); assertEquals(mora,player.mora); assertEquals(0,avatar.saves);
    }
    @Test void missingMoraDoesNotConsumeMaterials() throws Exception {
        int skill=skill(); var cost=next(skill);payFor(cost);player.mora=0;
        var counts=new HashMap<Integer,Integer>();for(var item:cost.getCostItems())if(item.getId()>0)counts.put(item.getId(),player.inventory.getItemCountById(item.getId()));
        upgrade(GUID,skill,1);assertNotEquals(0,field(result(),8));assertEquals(1,avatar.getSkillLevelMap().get(skill));
        counts.forEach((id,n)->assertEquals(n.intValue(),player.inventory.getItemCountById(id)));
    }
    @Test void duplicateRequestDoesNotPayOrUpgradeAgain() throws Exception {
        int skill=skill();payFor(next(skill));upgrade(GUID,skill,1);int mora=player.mora;player.packets.clear();
        upgrade(GUID,skill,1);assertNotEquals(0,field(result(),8));assertEquals(2,avatar.getSkillLevelMap().get(skill));assertEquals(mora,player.mora);assertEquals(1,avatar.saves);
    }
    @Test void insufficientAscensionRepliesWithoutPayment() throws Exception {
        int skill=skill();payFor(next(skill));avatar.setPromoteLevel(0);int mora=player.mora;
        upgrade(GUID,skill,1);assertNotEquals(0,field(result(),8));assertEquals(mora,player.mora);assertEquals(1,avatar.getSkillLevelMap().get(skill));
    }
    @Test void levelTenAndForeignSkillCannotUpgrade() throws Exception {
        int skill=skill(); var levelField=Avatar.class.getDeclaredField("skillLevelMap");levelField.setAccessible(true);((Map<Integer,Integer>)levelField.get(avatar)).put(skill,10);upgrade(GUID,skill,10);assertNotEquals(0,field(result(),8));
        player.packets.clear();upgrade(GUID,999999,1);assertNotEquals(0,field(result(),8));assertFalse(avatar.getSkillLevelMap().containsKey(999999));assertEquals(0,avatar.saves);
    }
    @Test void invalidAvatarReceivesFailureReply() throws Exception { upgrade(GUID+1,skill(),1);assertNotEquals(0,field(result(),8));assertEquals(0,avatar.saves); }
}
