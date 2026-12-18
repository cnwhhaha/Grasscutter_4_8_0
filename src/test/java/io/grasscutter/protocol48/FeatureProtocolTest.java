package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.Account;
import emu.grasscutter.game.gacha.*;
import emu.grasscutter.game.inventory.Inventory;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.*;
import emu.grasscutter.game.shop.*;
import emu.grasscutter.game.talk.TalkManager;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import sun.misc.Unsafe;

/** Native descriptors are frozen from raw.pb, independently of the runtime mapping. */
class FeatureProtocolTest {
    private static final Gson JSON = new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    static {
        try (var input = FeatureProtocolTest.class.getResourceAsStream("/protocol48/features-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            var f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            MEMORY = (Unsafe) f.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static class TestPlayer extends Player {
        List<BasePacket> packets;
        QuestManager quests;
        PlayerGachaInfo gacha;
        Inventory inventory;
        TalkManager talks;
        Account account;
        GameServer server;
        int saves;
        @Override public int getUid() { return 3333; }
        @Override public QuestManager getQuestManager() { return quests; }
        @Override public PlayerGachaInfo getGachaInfo() { return gacha; }
        @Override public Inventory getInventory() { return inventory; }
        @Override public TalkManager getTalkManager() { return talks; }
        @Override public Account getAccount() { return account; }
        @Override public GameServer getServer() { return server; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() { saves++; }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public GameServer getServer() { return player.server; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    public static class EmptyInventory extends Inventory {
        ItemParamData charged;
        EmptyInventory(Player p) { super(p); }
        @Override public boolean payItem(ItemParamData item) { charged = item; return false; }
    }

    private TestPlayer player;
    private TestSession session;
    private GameServerPacketHandler handler;
    private GachaSystem gacha;
    private ShopSystem shop;
    private GameServer previousServer;

    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    @BeforeAll static void initializeApplication() { assertNotNull(Grasscutter.getConfig()); }

    @BeforeEach void setup() throws Exception {
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.packets = new ArrayList<>();
        player.quests = new QuestManager(player);
        player.gacha = new PlayerGachaInfo();
        player.inventory = new EmptyInventory(player);
        player.talks = new TalkManager(player);
        player.account = new Account();
        set(player, Player.class, "shopLimit", new ArrayList<ShopLimit>());
        player.server = (GameServer) MEMORY.allocateInstance(GameServer.class);
        gacha = (GachaSystem) MEMORY.allocateInstance(GachaSystem.class);
        set(gacha, GachaSystem.class, "gachaBanners", new Int2ObjectOpenHashMap<GachaBanner>());
        set(player.server, GameServer.class, "gachaSystem", gacha);
        shop = (ShopSystem) MEMORY.allocateInstance(ShopSystem.class);
        set(shop, ShopSystem.class, "shopData", new Int2ObjectOpenHashMap<List<ShopInfo>>());
        set(player.server, GameServer.class, "shopSystem", shop);
        previousServer = Grasscutter.getGameServer();
        set(null, Grasscutter.class, "gameServer", player.server);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = player;
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        for (var cls : List.of(HandlerGetShopmallDataReq.class, HandlerGetShopReq.class,
                HandlerBuyGoodsReq.class, HandlerGetGachaInfoReq.class, HandlerDoGachaReq.class,
                HandlerGachaWishReq.class, HandlerNpcTalkReq.class))
            handler.registerPacketHandler(cls);
    }

    @AfterEach void restoreApplication() throws Exception {
        set(null, Grasscutter.class, "gameServer", previousServer);
    }

    private static DynamicMessage message(String raw, Object... fields) {
        var descriptor = NATIVE.findMessageTypeByName(raw);
        var b = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2)
            b.setField(descriptor.findFieldByNumber((Integer) fields[i]), fields[i + 1]);
        return b.build();
    }

    private static Object field(Message msg, int tag) {
        return msg.getField(msg.getDescriptorForType().findFieldByNumber(tag));
    }

    private static List<?> list(Message msg, int tag) { return (List<?>) field(msg, tag); }

    private static Message one(Message msg, int tag) { return (Message) list(msg, tag).get(0); }

    private void request(String name, int opcode, String raw, Object... fields) {
        assertEquals(opcode, Protocol48.opcode(name));
        handler.handle(session, opcode, new byte[0], message(raw, fields).toByteArray());
    }

    private static DynamicMessage wire(BasePacket original, int opcode, String raw) throws Exception {
        var converted = Protocol48.outbound(original);
        assertNotNull(converted);
        assertEquals(opcode, converted.getOpcode());
        var result = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), converted.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    private DynamicMessage reply(Class<?> type, int opcode, String raw) throws Exception {
        return wire(player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow(), opcode, raw);
    }

    private GachaBanner banner(String type, int id) {
        var b = JSON.fromJson("{\"bannerType\":\"" + type + "\",\"scheduleId\":" + id
                + ",\"prefabPath\":\"GachaShowPanel_A022\",\"sortId\":3,"
                + "\"rateUpItems5\":[11501,12501],\"rateUpItems4\":[11401],\"gachaTimesLimit\":20}", GachaBanner.class);
        b.onLoad();
        gacha.getGachaBanners().put(id, b);
        return b;
    }

    private ShopInfo goods() {
        return JSON.fromJson("{\"goodsId\":900001,\"goodsItem\":{\"id\":104003,\"count\":5},"
                + "\"scoin\":1000,\"hcoin\":50,\"mcoin\":2,\"buyLimit\":10,\"minLevel\":20,"
                + "\"beginTime\":1,\"endTime\":1924992000,\"refreshType\":\"SHOP_REFRESH_DAILY\","
                + "\"shopRefreshParam\":1,\"costItemList\":[{\"id\":221,\"count\":3}]}", ShopInfo.class);
    }

    @Test void mallButtonRequestAnswersWithShopTabs() throws Exception {
        request("GetShopmallDataReq", 28582, "ALEPEEFKHDL");
        var response = reply(PacketGetShopmallDataRsp.class, 1302, "AGCHEJJADJL");
        assertEquals(List.of(900, 1052, 902, 1001, 903), field(response, 13));
        assertEquals(0, field(response, 2));
    }

    @Test void shopRequestReturnsGoodsIdsPricesLimitsAndRefresh() throws Exception {
        shop.getShopData().put(900, List.of(goods()));
        request("GetShopReq", 7059, "BDGABCGINLK", 8, 900);
        var response = reply(PacketGetShopRsp.class, 5718, "PBCCAKOKCON");
        var s = (Message) field(response, 13);
        assertEquals(900, field(s, 7));
        assertEquals(10, field(s, 2));
        var item = one(s, 14);
        assertEquals(900001, field(item, 9));
        assertEquals(1000, field(item, 1));
        assertEquals(50, field(item, 13));
        assertEquals(2, field(item, 14));
        assertEquals(10, field(item, 11));
        assertEquals(20, field(item, 2));
        assertTrue((Integer) field(item, 3) > 0);
        assertEquals(1, list(item, 10).size());
        assertTrue(player.saves > 0);
    }

    @Test void goodsPurchaseRetainsItemIdShopAndQuantity() throws Exception {
        var item = message("NKAOOIPGAOJ", 9, 900001, 11, 10);
        var bytes = Protocol48.inbound("BuyGoodsReq",
                message("ODMGCPFKACK", 5, item, 6, 900, 9, 2).toByteArray());
        var req = BuyGoodsReqOuterClass.BuyGoodsReq.parseFrom(bytes);
        assertEquals(900001, req.getGoods().getGoodsId());
        assertEquals(10, req.getGoods().getBuyLimit());
        assertEquals(900, req.getShopType());
        assertEquals(2, req.getBuyCount());
        var response = wire(new PacketBuyGoodsRsp(900, 2, req.getGoods()), 4700, "JOOJOJECBFL");
        assertEquals(900001, field(one(response, 5), 9));
        assertEquals(2, field(one(response, 5), 12));
    }

    @Test void gachaButtonRequestReturnsUsableBannerAndCurrency() throws Exception {
        banner("STANDARD", 200);
        request("GetGachaInfoReq", 23369, "FGKIJIDPNDE");
        var response = reply(PacketGetGachaInfoRsp.class, 23563, "OMEEDCCPDOG");
        assertEquals(12345, field(response, 7));
        var info = one(response, 2);
        assertEquals(200, field(info, 4));
        assertEquals(200, field(info, 12));
        assertEquals(224, field(info, 5));
        assertEquals(224, field(info, 8));
        assertEquals(1, field(info, 11));
        assertEquals(10, field(info, 13));
        assertEquals(20, field(info, 2));
        assertEquals(20, field(info, 15));
        assertEquals("GachaShowPanel_A022", field(info, 6));
        assertEquals("UI_Tab_GachaShowPanel_A022", field(info, 9));
        assertEquals(3, field(info, 14));
        assertEquals(List.of(11501, 12501), field(info, 97));
        assertEquals(List.of(11401), field(info, 1212));
    }

    @Test void capturedWishEntryRequestReturnsBanners() throws Exception {
        banner("STANDARD", 893);
        // Captured when entering the cloud scene: FGKIJIDPNDE has an empty body.
        // NCEDBDGFJDA.KGNFKHFHELC sends it via metadata usage 0xe693570.
        handler.handle(session, 23369, new byte[0], message("FGKIJIDPNDE").toByteArray());
        var response = reply(PacketGetGachaInfoRsp.class, 23563, "OMEEDCCPDOG");
        assertEquals(893, field(one(response, 2), 4));
        assertEquals("GachaShowPanel_A022", field(one(response, 2), 6));
    }

    @Test void defaultBannerTableLoadsAndAnswersTheWishEntry() throws Exception {
        gacha.load();
        assertFalse(gacha.getGachaBanners().isEmpty());
        assertTrue(gacha.getGachaBanners().containsKey(893));
        assertTrue(gacha.getGachaBanners().containsKey(803));
        handler.handle(session, 23369, new byte[0], new byte[0]);
        var response = reply(PacketGetGachaInfoRsp.class, 23563, "OMEEDCCPDOG");
        var banners = list(response, 2);
        assertFalse(banners.isEmpty());
        for (var value : banners) {
            var info = (Message) value;
            assertFalse(((String) field(info, 6)).isEmpty());
            assertTrue((Integer) field(info, 11) > 0);
            assertTrue((Integer) field(info, 13) > 0);
        }
        var beginner = banners.stream().map(Message.class::cast)
                .filter(info -> field(info, 4).equals(803)).findFirst().orElseThrow();
        assertEquals(8, field(beginner, 13));
        assertEquals(20, field(beginner, 2));
    }

    @Test void wishEntryAlsoReceivesTheRequestedPaimonShop() throws Exception {
        // The same entry path calls DKNIMEJFHHM.FBLGBIJCEGD(SHOP_TYPE_PAIMON).
        shop.getShopData().put(1001, List.of(goods()));
        handler.handle(session, 7059, new byte[0], message("BDGABCGINLK", 8, 1001).toByteArray());
        var response = reply(PacketGetShopRsp.class, 5718, "PBCCAKOKCON");
        var result = (Message) field(response, 13);
        assertEquals(1001, field(result, 7));
        assertEquals(900001, field(one(result, 14), 9));
    }

    @ParameterizedTest @ValueSource(ints = {1, 10})
    void pullsReachTheRealCurrencyCheckAndReturnInsufficientFunds(int times) throws Exception {
        var b = banner("STANDARD", 200);
        request("DoGachaReq", 29671, "ILFNBMNMDGG", 4, 12345, 10, "test", 11, 200, 12, times, 15, 200);
        var inv = (EmptyInventory) player.inventory;
        assertNotNull(inv.charged);
        assertEquals(b.getCost(times).getId(), inv.charged.getId());
        assertEquals(times, inv.charged.getCount());
        var response = reply(PacketDoGachaRsp.class, 26493, "KJBCFACFPBF");
        assertEquals(RetcodeOuterClass.Retcode.RET_GACHA_COST_ITEM_NOT_ENOUGH_VALUE, field(response, 14));
        assertEquals(0, player.gacha.getStandardBanner().getTotalPulls());
        assertTrue(list(response, 12).isEmpty());
    }

    @ParameterizedTest @ValueSource(ints = {0, 2, 11})
    void invalidPullCountsStillReturnAnError(int times) throws Exception {
        request("DoGachaReq", 29671, "ILFNBMNMDGG", 11, 200, 12, times, 15, 200);
        assertEquals(RetcodeOuterClass.Retcode.RET_GACHA_INVALID_TIMES_VALUE,
                field(reply(PacketDoGachaRsp.class, 26493, "KJBCFACFPBF"), 14));
        assertNull(((EmptyInventory) player.inventory).charged);
    }

    @ParameterizedTest @ValueSource(ints = {1, 10})
    void successfulPullResponseIncludesResultsAndNextPullCosts(int times) throws Exception {
        var b = banner("WEAPON", 300);
        var info = player.gacha.getBannerInfo(b);
        info.setWishItemId(11501);
        info.addTotalPulls(times);
        var reward = GachaItemOuterClass.GachaItem.newBuilder().setGachaItem(
                ItemParamOuterClass.ItemParam.newBuilder().setItemId(11301).setCount(1)).build();
        var result = wire(new PacketDoGachaRsp(b, Collections.nCopies(times, reward), info), 26493, "KJBCFACFPBF");
        assertEquals(300, field(result, 1));
        assertEquals(302, field(result, 15));
        assertEquals(times, field(result, 9));
        assertEquals(times, list(result, 12).size());
        assertEquals(223, field(result, 10));
        assertEquals(223, field(result, 5));
        assertEquals(1, field(result, 13));
        assertEquals(10, field(result, 11));
        assertEquals(20 - times, field(result, 2));
        assertEquals(20, field(result, 7));
        assertEquals(12345, field(result, 3));
        assertEquals(11501, field(result, 4));
        assertEquals(2, field(result, 6));
        assertFalse(((Message) field(one(result, 12), 13)).getAllFields().isEmpty());
    }

    @Test void epitomizedPathSelectionIsReadAndAcknowledged() throws Exception {
        banner("WEAPON", 300);
        request("GachaWishReq", 21603, "PMCDLODCCNP", 10, 300, 12, 302, 14, 11501);
        assertEquals(11501, player.gacha.getEventWeaponBanner().getWishItemId());
        var response = reply(PacketGachaWishRsp.class, 7206, "FOIIMGKIFOD");
        assertEquals(300, field(response, 6));
        assertEquals(302, field(response, 14));
        assertEquals(11501, field(response, 11));
        assertEquals(2, field(response, 12));
    }

    private GameQuest quest() throws Exception {
        // The user's manually added quest, in the same state produced by GameQuest.start().
        var data = JSON.fromJson("{\"subId\":4016202,\"mainId\":40162,\"finishCond\":[],\"failCond\":[]}", QuestData.class);
        var main = new GameMainQuest();
        set(main, GameMainQuest.class, "parentQuestId", 40162);
        set(main, GameMainQuest.class, "owner", player);
        set(main, GameMainQuest.class, "state", ParentQuestState.PARENT_QUEST_STATE_NONE);
        set(main, GameMainQuest.class, "questVars", new int[]{0, 1, 0, 0, 0});
        var q = new GameQuest(main, data);
        q.setState(QuestState.QUEST_STATE_UNFINISHED);
        q.setAcceptTime(1700000000);
        q.setStartTime(1700000000);
        set(main, GameMainQuest.class, "childQuests", new HashMap<>(Map.of(4016202, q)));
        player.quests.getMainQuests().put(40162, main);
        return q;
    }

    private static void checkQuest(Message q) {
        assertEquals(4016202, field(q, 1));
        assertEquals(2, field(q, 2));
        assertEquals(40162, field(q, 6));
    }

    @Test void questAddedByCommandIsDeliveredAsAnIncrementalUpdate() throws Exception {
        var q = quest();
        checkQuest(one(wire(new PacketQuestListUpdateNotify(q), 22545, "AEKCIJLFILB"), 4));
    }

    @Test void existingQuestsAreIncludedInLoginAndUnstartedOnesAreExcluded() throws Exception {
        player.setUnlockedScenePoints(new HashMap<>());
        player.setUnlockedSceneAreas(new HashMap<>());
        var q = quest();
        var result = wire(new PacketQuestListNotify(player), 9266, "EGBDJGCKJFE");
        assertEquals(1, list(result, 11).size());
        checkQuest(one(result, 11));
        q.setState(QuestState.QUEST_STATE_UNSTARTED);
        assertTrue(list(wire(new PacketQuestListNotify(player), 9266, "EGBDJGCKJFE"), 11).isEmpty());
    }

    @Test void parentQuestInitialAndIncrementalNotificationsRetainChildrenAndVariables() throws Exception {
        var q = quest();
        var initial = wire(new PacketFinishedParentQuestNotify(player), 2779, "HHPFFOKAJFO");
        assertEquals(40162, field(one(initial, 7), 2));
        var update = wire(new PacketFinishedParentQuestUpdateNotify(q.getMainQuest()), 8625, "AEOLCGMNHHF");
        var main = one(update, 13);
        assertEquals(40162, field(main, 2));
        assertEquals(List.of(0, 1, 0, 0, 0), field(main, 11));
        assertEquals(1, list(main, 3).size());
    }

    @Test void serverConditionsAddToTheClientSetInsteadOfRemovingFromIt() throws Exception {
        var q = quest();
        var result = wire(new PacketServerCondMeetQuestListUpdateNotify(List.of(q)), 20072, "NNHFBCKGBAK");
        assertEquals(List.of(4016202), field(result, 9));
        assertTrue(list(result, 3).isEmpty());
    }

    @ParameterizedTest @CsvSource({"0,0,0", "12345,401620201,67890", "45678,123456,0"})
    void ordinaryDialogueRepliesImmediatelyWithTheCurrentTalkId(int entity, int talk, int npc) throws Exception {
        // With no configured action, use the real TalkManager path and capture its immediate reply.
        var savedTalks = new HashMap<>(GameData.getTalkConfigDataMap());
        GameData.getTalkConfigDataMap().clear();
        try {
            assertTimeout(Duration.ofSeconds(2), () -> request("NpcTalkReq", 4726, "HLNCMAGGBIG",
                    7, entity, 8, talk, 13, npc));
            var response = reply(PacketNpcTalkRsp.class, 5675, "HPMNJEDHAHL");
            assertEquals(talk, field(response, 3));
            assertEquals(entity, field(response, 4));
            assertEquals(npc, field(response, 7));
            assertEquals(0, field(response, 1));
        } finally {
            GameData.getTalkConfigDataMap().putAll(savedTalks);
        }
    }
}
