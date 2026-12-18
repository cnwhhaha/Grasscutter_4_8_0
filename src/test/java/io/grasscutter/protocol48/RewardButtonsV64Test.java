package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.achievement.*;
import emu.grasscutter.data.excels.avatar.AvatarData;
import emu.grasscutter.data.excels.tower.TowerFloorData;
import emu.grasscutter.game.achievement.*;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.trialavatar.*;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.battlepass.BattlePassManager;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.home.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.mail.Mail;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.systems.InventorySystem;
import emu.grasscutter.game.tower.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AchievementOuterClass.Achievement.Status;
import emu.grasscutter.net.proto.BattlePassScheduleOuterClass.BattlePassSchedule;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

class RewardButtonsV64Test {
    static final String SCHEMA = "rewards-widgets-4.8.pb";
    static final Gson JSON = new Gson();
    static final long AVATAR = 0x1234567800000059L;
    static final long ITEM = 0x2345678900000010L;

    public static class TestPlayer extends Player {
        TestInventory inventory;
        AvatarStorage avatars;
        TestSession session;
        TestWorld world;
        TestScene scene;
        TestAvatar avatar;
        List<BasePacket> packets;
        Set<Integer> cards, homeRewards;
        SavedAchievementsV64 achievements;
        GameHome home;
        TestBattlePass battlepass;
        Position position, rotation;
        List<Mail> mails;
        TestActivityManager activities;
        TestTower tower;
        int saves;

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        @Override
        public AvatarStorage getAvatars() {
            return avatars;
        }

        @Override
        public GameSession getSession() {
            return session;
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
        public Position getPosition() {
            return position;
        }

        @Override
        public Position getRotation() {
            return rotation;
        }

        @Override
        public Set<Integer> getNameCardList() {
            return cards;
        }

        @Override
        public Set<Integer> getHomeRewardedLevels() {
            return homeRewards;
        }

        @Override
        public GameHome getHome() {
            return home;
        }

        @Override
        public Achievements getAchievements() {
            return achievements;
        }

        @Override
        public BattlePassManager getBattlePassManager() {
            return battlepass;
        }

        @Override
        public ActivityManager getActivityManager() {
            return activities;
        }

        @Override
        public TowerManager getTowerManager() {
            return tower;
        }

        @Override
        public Mail getMail(int id) {
            return id >= 0 && id < mails.size() ? mails.get(id) : null;
        }

        @Override
        public int getMailId(Mail mail) {
            return mails.indexOf(mail);
        }

        @Override
        public boolean replaceMailByIndex(int id, Mail mail) {
            mails.set(id, mail);
            return true;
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

    public static class TestSession extends GameSession {
        TestPlayer player;
        GameServer server;

        TestSession() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public GameServer getServer() {
            return server;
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

    static class TestItem extends GameItem {
        long guid;

        TestItem(ItemData data, int count, long guid) {
            super(data, count);
            this.guid = guid;
        }

        @Override
        public long getGuid() {
            return guid;
        }

        @Override
        public void save() {}
    }

    static class TestInventory extends Inventory {
        int granted;

        TestInventory(Player player) {
            super(player);
        }

        @Override
        public synchronized void addItems(Collection<GameItem> items, ActionReason reason) {
            for (var item : items) {
                granted += item.getCount();
                if (item.getItemId() == 210001) getPlayer().getNameCardList().add(210001);
            }
        }

        @Override
        public boolean removeItem(GameItem item, int count) {
            if (count <= 0 || item.getCount() < count) return false;
            item.setCount(item.getCount() - count);
            return true;
        }
    }

    static class TestAvatar extends Avatar {
        TestPlayer player;
        AvatarData data;
        int saves;

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public long getGuid() {
            return AVATAR;
        }

        @Override
        public EntityAvatar getAsEntity() {
            return null;
        }

        @Override
        public AvatarData getAvatarData() {
            return data;
        }

        @Override
        public void save() {
            saves++;
        }
    }

    public static class TestWorld extends World {
        boolean mp, allowTransfer;
        int transfers;

        TestWorld() {
            super(null, null);
        }

        @Override
        public boolean isMultiplayer() {
            return mp;
        }

        @Override
        public boolean transferPlayerToScene(
                Player player,
                int scene,
                emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType type,
                EnterReason reason,
                emu.grasscutter.data.excels.dungeon.DungeonData data,
                Position destination) {
            transfers++;
            assertEquals(EnterReason.AnchorPoint, reason);
            assertEquals(3, scene);
            assertEquals(12f, destination.getX());
            return allowTransfer;
        }
    }

    public static class TestScene extends Scene {
        SceneType type;
        TestWorld world;
        Map<Integer, GameEntity> entities;

        TestScene() {
            super(null, null);
        }

        @Override
        public SceneType getSceneType() {
            return type;
        }

        @Override
        public World getWorld() {
            return world;
        }

        @Override
        public void addEntity(GameEntity entity) {
            entities.put(entity.getId(), entity);
        }

        @Override
        public GameEntity getEntityById(int id) {
            return entities.get(id);
        }

        @Override
        public void removeEntity(GameEntity entity) {
            entities.remove(entity.getId());
        }
    }

    static class TestBattlePass extends BattlePassManager {
        int saves;

        @Override
        public void save() {
            saves++;
        }

        @Override
        public BattlePassSchedule getScheduleProto() {
            return BattlePassSchedule.getDefaultInstance();
        }
    }

    public static class TestActivityManager extends ActivityManager {
        SavedActivityV64 data;
        TrialAvatarActivityHandler handler;

        TestActivityManager() {
            super(null);
        }

        @Override
        public Optional<PlayerActivityData> getPlayerActivityDataByActivityType(ActivityType type) {
            return Optional.of(data);
        }

        @Override
        public Optional<ActivityHandler> getActivityHandler(ActivityType type) {
            return Optional.of(handler);
        }
    }

    public static class TestTower extends TowerManager {
        Map<Integer, TowerLevelRecord> records;

        TestTower(Player player) {
            super(player);
            records = new HashMap<>();
        }

        @Override
        public Map<Integer, TowerLevelRecord> getRecordMap() {
            return records;
        }
    }

    TestPlayer player;
    TestSession session;
    TestAvatar avatar;
    GameServerPacketHandler router;
    final Map<Class<?>, Map<Integer, ?>> saved = new LinkedHashMap<>();

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        for (var type :
                List.of(
                        ItemData.class,
                        RewardData.class,
                        AchievementData.class,
                        AchievementGoalData.class,
                        HomeWorldLevelData.class,
                        BattlePassRewardData.class,
                        TowerFloorData.class,
                        GadgetData.class)) {
            var table = GameData.getMapByResourceDef(type);
            saved.put(type, new HashMap<>(table));
            table.clear();
        }
        player = allocate(TestPlayer.class);
        player.packets = new ArrayList<>();
        player.cards = new HashSet<>();
        player.homeRewards = new HashSet<>();
        player.position = new Position(10, 20, 30);
        player.rotation = new Position();
        player.mails = new ArrayList<>();
        player.inventory = new TestInventory(player);
        avatar = new TestAvatar();
        avatar.player = player;
        player.avatar = avatar;
        avatar.setNameCardRewardId(100);
        avatar.setNameCardId(210001);
        avatar.setFetterLevel(10);
        avatar.setFightProperty(FightProperty.FIGHT_PROP_MAX_HP, 1000);
        avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 100);
        avatar.setCurrentHp(100);
        avatar.data =
                JSON.fromJson(
                        "{\"avatarPromoteRewardLevelList\":[1,3,5],\"avatarPromoteRewardIdList\":[101,102,103]}",
                        AvatarData.class);
        player.avatars =
                new AvatarStorage(player) {
                    @Override
                    public Avatar getAvatarByGuid(long guid) {
                        return guid == AVATAR ? avatar : null;
                    }
                };
        player.achievements = new SavedAchievementsV64();
        player.achievements.setPlayer(player);
        player.home = GameHome.of().level(2).build();
        player.tower = new TestTower(player);
        player.activities = allocate(TestActivityManager.class);
        player.activities.data = new SavedActivityV64();
        player.activities.handler = new TrialAvatarActivityHandler();
        player.battlepass = new TestBattlePass();
        player.battlepass.setPlayer(player);
        set(player.battlepass, BattlePassManager.class, "level", 10);
        player.scene = allocate(TestScene.class);
        player.scene.type = SceneType.SCENE_WORLD;
        player.world = allocate(TestWorld.class);
        player.world.allowTransfer = true;
        player.scene.world = player.world;
        player.scene.entities = new HashMap<>();
        // Match onLogin: an owner has a HomeWorld reference while playing in Teyvat.
        var ownedHome = allocate(HomeWorld.class);
        set(ownedHome, World.class, "players", new ArrayList<Player>());
        player.setCurHomeWorld(ownedHome);
        set(player, Player.class, "sceneId", 3);
        session = allocate(TestSession.class);
        session.player = player;
        player.session = session;
        session.server = allocate(GameServer.class);
        set(session.server, GameServer.class, "inventorySystem", new InventorySystem(session.server));
        router = allocate(GameServerPacketHandler.class);
        set(
                router,
                GameServerPacketHandler.class,
                "handlers",
                new Int2ObjectOpenHashMap<PacketHandler>());
        for (var handler :
                List.of(
                        HandlerUseItemReq.class,
                        HandlerAvatarFetterLevelRewardReq.class,
                        HandlerWidgetDoBagReq.class,
                        HandlerAnchorPointOpReq.class,
                        HandlerTakeAchievementRewardReq.class,
                        HandlerTakeAchievementGoalRewardReq.class,
                        HandlerGetMailItemReq.class,
                        HandlerGetHomeLevelUpRewardReq.class,
                        HandlerTakeBattlePassRewardReq.class,
                        HandlerAvatarPromoteGetRewardReq.class,
                        HandlerTowerGetFloorStarRewardReq.class,
                        HandlerReceivedTrialAvatarActivityRewardReq.class))
            router.registerPacketHandler(handler);
        definition(210001, 1);
        definition(9001, 100);
        definition(220005, 99);
        reward(100, 210001, 1);
        reward(101, 9001, 5);
    }

    @AfterEach
    @SuppressWarnings({"rawtypes", "unchecked"})
    void restore() {
        saved.forEach(
                (type, values) -> {
                    var map = (Int2ObjectMap) GameData.getMapByResourceDef(type);
                    map.clear();
                    map.putAll(values);
                });
    }

    ItemData definition(int id, int limit) {
        var data =
                JSON.fromJson(
                        "{\"id\":"
                                + id
                                + ",\"stackLimit\":"
                                + limit
                                + ",\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_MATERIAL\"}",
                        ItemData.class);
        data.onLoad();
        GameData.getItemDataMap().put(id, data);
        return data;
    }

    void reward(int id, int item, int count) {
        GameData.getRewardDataMap()
                .put(
                        id,
                        JSON.fromJson(
                                "{\"rewardId\":"
                                        + id
                                        + ",\"rewardItemList\":[{\"itemId\":"
                                        + item
                                        + ",\"itemCount\":"
                                        + count
                                        + "}]}",
                                RewardData.class));
    }

    void fullBag() {
        player.inventory.createInventoryTab(ItemType.ITEM_MATERIAL, new MaterialInventoryTab(0));
    }

    DynamicMessage.Builder msg(String name, int... values) throws Exception {
        return message(SCHEMA, name, values);
    }

    void longField(DynamicMessage.Builder builder, int tag, long value) {
        builder.setField(builder.getDescriptorForType().findFieldByNumber(tag), value);
    }

    void list(DynamicMessage.Builder builder, int tag, List<?> values) {
        builder.setField(builder.getDescriptorForType().findFieldByNumber(tag), values);
    }

    void route(int opcode, DynamicMessage.Builder request) {
        router.handle(session, opcode, new byte[0], request.build().toByteArray());
    }

    DynamicMessage reply(Class<? extends BasePacket> type, int opcode, String nativeName)
            throws Exception {
        var packet = player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire, type.getSimpleName() + " was dropped");
        assertEquals(opcode, wire.getOpcode());
        var result = parse(SCHEMA, nativeName, wire.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    DynamicMessage fetter(long guid, int level) throws Exception {
        var request = msg("FCBBJJHJBIK", 8, level);
        longField(request, 10, guid);
        route(4341, request);
        return reply(PacketAvatarFetterLevelRewardRsp.class, 8799, "IKMCOGIEDMP");
    }

    @Test
    void fullFriendshipClaimsAndPersistsCardOnce() throws Exception {
        var result = fetter(AVATAR, 10);
        assertEquals(0, field(result, 8));
        assertEquals(AVATAR, field(result, 14));
        assertEquals(100, field(result, 10));
        assertTrue(player.cards.contains(210001));
        assertEquals(1, player.saves);
        assertEquals(1, player.inventory.granted);
        fetter(AVATAR, 10);
        assertEquals(1, player.inventory.granted);
        var update = reply(PacketAvatarFetterDataNotify.class, 29938, "NDBDPIBBJHK");
        var entry = (Message) ((List<?>) field(update, 11)).get(0);
        assertEquals(List.of(10), field((Message) field(entry, 2), 5));
    }

    @Test
    void clientCannotClaimCardByLyingAboutFriendshipLevel() throws Exception {
        avatar.setFetterLevel(9);
        assertNotEquals(0, field(fetter(AVATAR, 10), 8));
        assertEquals(0, player.inventory.granted);
    }

    @Test
    void missingAvatarCardReplyIsAnError() throws Exception {
        assertNotEquals(0, field(fetter(1, 10), 8));
    }

    @Test
    void missingCardResourceDoesNotLoseClaim() throws Exception {
        GameData.getRewardDataMap().remove(100);
        assertNotEquals(0, field(fetter(AVATAR, 10), 8));
        assertTrue(player.cards.isEmpty());
    }

    @Test
    void fullBagDoesNotLoseCardClaim() throws Exception {
        fullBag();
        assertNotEquals(0, field(fetter(AVATAR, 10), 8));
        assertEquals(0, player.saves);
    }

    TestItem food(boolean revive) {
        var data =
                JSON.fromJson(
                        "{\"id\":108900,\"stackLimit\":100,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_FOOD\",\"useTarget\":\"ITEM_USE_TARGET_SPECIFY_"
                                + (revive ? "DEAD" : "ALIVE")
                                + "_AVATAR\",\"itemUse\":[{\"useOp\":\""
                                + (revive ? "ITEM_USE_RELIVE_AVATAR" : "ITEM_USE_ADD_CUR_HP")
                                + "\",\"useParam\":[\"200\",\"\"]}]}",
                        ItemData.class);
        data.onLoad();
        GameData.getItemDataMap().put(108900, data);
        var item = new TestItem(data, 5, ITEM);
        player.inventory.getItems().put(ITEM, item);
        return item;
    }

    DynamicMessage eat(long target, int count) throws Exception {
        var req = msg("NBJFGDJFHDA", 2, 3, 7, count);
        longField(req, 3, target);
        longField(req, 4, ITEM);
        route(8404, req);
        return reply(PacketUseItemRsp.class, 28298, "MNGDBJLNNPA");
    }

    @Test
    void nativeFoodRequestHealsReserveCharacterAndConsumesExactlyOne() throws Exception {
        var food = food(false);
        var result = eat(AVATAR, 1);
        assertEquals(0, field(result, 14));
        assertEquals(AVATAR, field(result, 3));
        assertEquals(ITEM, field(result, 6));
        assertEquals(3, field(result, 7));
        assertEquals(4, food.getCount());
        assertEquals(300, avatar.getCurrentHp());
        assertTrue(avatar.saves > 0);
    }

    @Test
    void nativeRevivalFoodRevivesReserveCharacter() throws Exception {
        var food = food(true);
        avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 0);
        avatar.setCurrentHp(0);
        assertEquals(0, field(eat(AVATAR, 1), 14));
        assertEquals(1, avatar.getCurrentHp());
        assertEquals(4, food.getCount());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 6})
    void invalidFoodCountCannotConsumeOrHeal(int count) throws Exception {
        var food = food(false);
        assertNotEquals(0, field(eat(AVATAR, count), 14));
        assertEquals(5, food.getCount());
        assertEquals(100, avatar.getCurrentHp());
    }

    @Test
    void foodMissingTargetReturnsErrorWithoutConsumption() throws Exception {
        var food = food(false);
        assertNotEquals(0, field(eat(1, 1), 14));
        assertEquals(5, food.getCount());
    }

    void achievement(int id, boolean finished) {
        GameData.getAchievementDataMap()
                .put(
                        id,
                        JSON.fromJson(
                                "{\"id\":" + id + ",\"goalId\":1,\"finishRewardId\":101,\"progress\":1}",
                                AchievementData.class));
        player
                .achievements
                .getAchievementList()
                .put(
                        id,
                        new Achievement(
                                finished ? Status.STATUS_FINISHED : Status.STATUS_UNFINISHED,
                                id,
                                1,
                                finished ? 1 : 0,
                                0));
        GameData.getAchievementGoalDataMap()
                .put(1, JSON.fromJson("{\"id\":1,\"finishRewardId\":101}", AchievementGoalData.class));
    }

    DynamicMessage claimAchievement(boolean goal, List<Integer> ids) throws Exception {
        var req = msg(goal ? "FOGAPAKIHOE" : "APIAGPIGEJN");
        list(req, goal ? 15 : 5, ids);
        route(goal ? 23289 : 24434, req);
        return goal
                ? reply(PacketTakeAchievementGoalRewardRsp.class, 20203, "PCIIADBAKIE")
                : reply(PacketTakeAchievementRewardRsp.class, 4570, "GPDDKCFOEPO");
    }

    @Test
    void nativeAchievementBatchDeduplicatesIdsAndCannotClaimAgain() throws Exception {
        achievement(10, true);
        var result = claimAchievement(false, List.of(10, 10));
        assertEquals(0, field(result, 11));
        assertEquals(5, player.inventory.granted);
        assertEquals(List.of(10), field(result, 5));
        assertEquals(1, player.saves);
        claimAchievement(false, List.of(10));
        assertEquals(5, player.inventory.granted);
    }

    @Test
    void unfinishedAchievementDoesNotGrantReward() throws Exception {
        achievement(10, false);
        assertNotEquals(0, field(claimAchievement(false, List.of(10)), 11));
        assertEquals(0, player.inventory.granted);
    }

    @Test
    void mixedInvalidAchievementBatchKeepsCompletedClaim() throws Exception {
        achievement(10, true);
        achievement(11, false);
        claimAchievement(false, List.of(10, 11));
        assertEquals(Status.STATUS_FINISHED, player.achievements.getStatus(10));
        assertEquals(0, player.inventory.granted);
    }

    @Test
    void achievementFullBagKeepsFinishedFlag() throws Exception {
        achievement(10, true);
        fullBag();
        claimAchievement(false, List.of(10));
        assertEquals(Status.STATUS_FINISHED, player.achievements.getStatus(10));
    }

    @Test
    void goalRequiresEveryUsedAchievementAndClaimsOnce() throws Exception {
        achievement(10, true);
        achievement(11, false);
        assertNotEquals(0, field(claimAchievement(true, List.of(1)), 14));
        achievement(11, true);
        assertEquals(0, field(claimAchievement(true, List.of(1, 1)), 14));
        assertEquals(List.of(1), player.achievements.getTakenGoalRewardIdList());
        assertEquals(5, player.inventory.granted);
        claimAchievement(true, List.of(1));
        assertEquals(5, player.inventory.granted);
    }

    @Test
    void missingAchievementResourceDoesNotSetTakenFlag() throws Exception {
        achievement(10, true);
        GameData.getItemDataMap().remove(9001);
        claimAchievement(false, List.of(10));
        assertEquals(Status.STATUS_FINISHED, player.achievements.getStatus(10));
    }

    DynamicMessage home(int level) throws Exception {
        route(2118, msg("LPPNIMPLFME", 11, level));
        return reply(PacketGetHomeLevelUpRewardRsp.class, 9074, "ANBMJFBLINA");
    }

    @Test
    void homeLevelRewardClaimsAndRepliesToDuplicates() throws Exception {
        GameData.getHomeWorldLevelDataMap()
                .put(2, JSON.fromJson("{\"level\":2,\"rewardId\":101}", HomeWorldLevelData.class));
        assertEquals(0, field(home(2), 4));
        assertEquals(5, player.inventory.granted);
        assertTrue(player.homeRewards.contains(2));
        assertNotEquals(0, field(home(2), 4));
        assertEquals(5, player.inventory.granted);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 3, 9999})
    void unavailableHomeLevelAlwaysRepliesWithoutGrant(int level) throws Exception {
        assertNotEquals(0, field(home(level), 4));
        assertEquals(0, player.inventory.granted);
    }

    @Test
    void homeFullBagKeepsRewardAvailable() throws Exception {
        GameData.getHomeWorldLevelDataMap()
                .put(2, JSON.fromJson("{\"level\":2,\"rewardId\":101}", HomeWorldLevelData.class));
        fullBag();
        assertNotEquals(0, field(home(2), 4));
        assertTrue(player.homeRewards.isEmpty());
    }

    Mail mail(int count, boolean expired) {
        var item = new Mail.MailItem();
        item.itemId = 9001;
        item.itemCount = count;
        item.itemLevel = 1;
        var mail =
                new Mail(
                        new Mail.MailContent(),
                        List.of(item),
                        System.currentTimeMillis() / 1000 + (expired ? -1 : 86400));
        player.mails.add(mail);
        return mail;
    }

    DynamicMessage claimMail(List<Integer> ids) throws Exception {
        var req = msg("CKKJBDGIIID");
        list(req, 10, ids);
        route(25045, req);
        return reply(PacketGetMailItemRsp.class, 28739, "DNDCAAANPKH");
    }

    @Test
    void mailAttachmentsClaimOnceAndHandleInvalidIds() throws Exception {
        var mail = mail(5, false);
        assertEquals(List.of(0), field(claimMail(List.of(0, 0, 999)), 3));
        assertTrue(mail.isAttachmentGot);
        assertEquals(1, player.saves);
        assertEquals(5, player.inventory.granted);
        claimMail(List.of(0));
        assertEquals(5, player.inventory.granted);
    }

    @Test
    void expiredMailDoesNotGrant() throws Exception {
        var mail = mail(5, true);
        claimMail(List.of(0));
        assertFalse(mail.isAttachmentGot);
        assertEquals(0, player.inventory.granted);
    }

    @Test
    void fullBagMailKeepsAllAttachmentsUnclaimed() throws Exception {
        var mail = mail(5, false);
        fullBag();
        assertNotEquals(0, field(claimMail(List.of(0)), 6));
        assertFalse(mail.isAttachmentGot);
    }

    DynamicMessage place(boolean nested) throws Exception {
        var pos = msg("BNLPFBMPCMG");
        pos.setField(pos.getDescriptorForType().findFieldByNumber(1), 12f);
        pos.setField(pos.getDescriptorForType().findFieldByNumber(2), 20f);
        pos.setField(pos.getDescriptorForType().findFieldByNumber(3), 30f);
        var location = msg("LGHOCLDKEEC");
        location.setField(location.getDescriptorForType().findFieldByNumber(4), pos.build());
        var req = msg("HHBJCMMJBHK", 5, 220005);
        if (nested) {
            var creator = msg("LFIAPNCAMDM");
            creator.setField(creator.getDescriptorForType().findFieldByNumber(3), location.build());
            req.setField(req.getDescriptorForType().findFieldByNumber(2016), creator.build());
        } else req.setField(req.getDescriptorForType().findFieldByNumber(29), location.build());
        route(24229, req);
        return reply(PacketWidgetDoBagRsp.class, 22606, "ICFKDDODPGD");
    }

    TestItem anchorItem(int count) {
        var item = new TestItem(GameData.getItemDataMap().get(220005), count, 220005);
        player.inventory.getItems().put(220005L, item);
        return item;
    }

    DynamicMessage operate(int id, int operation) throws Exception {
        route(7589, msg("ELOPKNDNFJI", 10, operation, 13, id));
        return reply(PacketAnchorPointOpRsp.class, 7455, "EACDCBBKOOC");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void portableAnchorPlacesConsumesAndSurvivesSerialization(boolean nested) throws Exception {
        var item = anchorItem(2);
        assertEquals(0, field(place(nested), 2));
        assertEquals(1, item.getCount());
        assertEquals(1, player.saves);
        var anchor = player.getPortableAnchor();
        assertNotNull(anchor);
        assertEquals(12f, anchor.getPosition().getX());
        var state = reply(PacketAnchorPointDataNotify.class, 8254, "DHFBEMGPKCM");
        var data = (Message) ((List<?>) field(state, 4)).get(0);
        assertEquals(anchor.getId(), field(data, 13));
        assertEquals(3, field(data, 6));
        player.setPortableAnchor(JSON.fromJson(JSON.toJson(anchor), PortableAnchor.class));
        assertEquals(1, player.getPortableAnchorData().size());
        assertEquals(0, field(operate(anchor.getId(), 1), 4));
        assertEquals(1, player.world.transfers);
        assertEquals(0, field(operate(anchor.getId(), 2), 4));
        assertNull(player.getPortableAnchor());
        assertEquals(1, item.getCount());
    }

    @Test
    void anchorMissingItemDoesNotCreate() throws Exception {
        assertNotEquals(0, field(place(true), 2));
        assertNull(player.getPortableAnchor());
    }

    @Test
    void anchorPlacementRejectsMultiplayerWithoutConsumption() throws Exception {
        var item = anchorItem(1);
        player.world.mp = true;
        assertNotEquals(0, field(place(true), 2));
        assertEquals(1, item.getCount());
    }

    @Test
    void anchorCannotPlaceInDungeon() throws Exception {
        var item = anchorItem(1);
        player.scene.type = SceneType.SCENE_DUNGEON;
        assertNotEquals(0, field(place(true), 2));
        assertEquals(1, item.getCount());
    }

    @Test
    void initializedHomeReferenceDoesNotBlockAnchorPlacementAndTeleport() throws Exception {
        var item = anchorItem(2);
        assertNotNull(player.getCurHomeWorld());
        assertFalse(player.getCurHomeWorld().isInHome(player));
        assertEquals(0, field(place(true), 2));
        assertEquals(1, item.getCount());
        assertEquals(0, field(operate(player.getPortableAnchor().getId(), 1), 4));
        assertEquals(1, player.world.transfers);
    }

    @Test
    void actualHomeMembershipRejectsAnchorWithoutConsuming() throws Exception {
        var item = anchorItem(2);
        player.getCurHomeWorld().getPlayers().add(player);
        assertEquals(530, field(place(true), 2));
        assertEquals(2, item.getCount());
        assertNull(player.getPortableAnchor());
        player.getCurHomeWorld().getPlayers().clear();
        assertEquals(0, field(place(true), 2));
        assertEquals(1, item.getCount());
    }

    @Test
    void actualHomeMembershipBlocksAnchorTeleport() throws Exception {
        anchorItem(1);
        place(true);
        player.getCurHomeWorld().getPlayers().add(player);
        assertEquals(553, field(operate(player.getPortableAnchor().getId(), 1), 4));
        assertEquals(0, player.world.transfers);
    }

    @Test
    void expiredOrForeignAnchorCannotTeleport() throws Exception {
        player.setPortableAnchor(new PortableAnchor(7, 3, new Position(12, 20, 30), new Position(), 1));
        assertNotEquals(0, field(operate(7, 1), 4));
        assertNotEquals(0, field(operate(8, 1), 4));
        assertEquals(0, player.world.transfers);
        assertTrue(player.getPortableAnchorData().isEmpty());
    }

    @Test
    void breakthroughRewardIsClaimableOnlyAfterConfiguredAscensionAndOnce() throws Exception {
        avatar.setPromoteLevel(1);
        var req = msg("EEBNGJNHICE", 1, 1);
        longField(req, 15, AVATAR);
        route(22936, req);
        var response = reply(PacketAvatarPromoteGetRewardRsp.class, 26776, "AIPEPPOLNNM");
        assertEquals(0, field(response, 5));
        assertEquals(5, player.inventory.granted);
        assertTrue(avatar.getRewardedPromoteLevels().contains(1));
        route(22936, req);
        assertEquals(5, player.inventory.granted);
        assertTrue(avatar.getPendingPromoteRewards().isEmpty());
    }

    @Test
    void breakthroughRewardCannotClaimFutureTier() throws Exception {
        avatar.setPromoteLevel(0);
        var req = msg("EEBNGJNHICE", 1, 1);
        longField(req, 15, AVATAR);
        route(22936, req);
        assertNotEquals(
                0, field(reply(PacketAvatarPromoteGetRewardRsp.class, 26776, "AIPEPPOLNNM"), 5));
        assertEquals(0, player.inventory.granted);
    }

    DynamicMessage battlepass(int optionIndex, int repetitions) throws Exception {
        var tag = msg("DHBNPNGLODL", 2, 1, 4, 101);
        var option = msg("MBIMONMFEDI", 6, optionIndex);
        option.setField(option.getDescriptorForType().findFieldByNumber(7), tag.build());
        var req = msg("HKMPNGJILME");
        list(req, 4, Collections.nCopies(repetitions, option.build()));
        route(23280, req);
        return reply(PacketTakeBattlePassRewardRsp.class, 6389, "EEIGCHPLPLJ");
    }

    void bpTable() {
        int id = emu.grasscutter.GameConstants.BATTLE_PASS_CURRENT_INDEX * 100 + 1;
        GameData.getBattlePassRewardDataMap()
                .put(
                        id,
                        JSON.fromJson(
                                "{\"indexId\":" + id + ",\"freeRewardIdList\":[101],\"paidRewardIdList\":[]}",
                                BattlePassRewardData.class));
    }

    @Test
    void battlepassNativeBatchCannotDuplicateRewards() throws Exception {
        bpTable();
        assertEquals(0, field(battlepass(0, 2), 2));
        assertEquals(5, player.inventory.granted);
        battlepass(0, 1);
        assertEquals(5, player.inventory.granted);
        assertEquals(1, player.battlepass.saves);
        assertEquals(1, player.saves);
    }

    @Test
    void battlepassFullBagDoesNotMarkClaimed() throws Exception {
        bpTable();
        fullBag();
        assertNotEquals(0, field(battlepass(0, 1), 2));
        assertTrue(player.battlepass.getTakenRewards().isEmpty());
    }

    @Test
    void battlepassMissingTableRepliesWithoutException() throws Exception {
        assertNotEquals(0, field(battlepass(0, 1), 2));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 3})
    void battlepassInvalidChestOptionKeepsRewardAvailable(int option) throws Exception {
        bpTable();
        var chest =
                JSON.fromJson(
                        "{\"id\":9002,\"stackLimit\":10,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_SELECTABLE_CHEST\",\"itemUse\":[{\"useOp\":\"ITEM_USE_ADD_SELECT_ITEM\",\"useParam\":[\"9001,9001\"]}]}",
                        ItemData.class);
        chest.onLoad();
        GameData.getItemDataMap().put(9002, chest);
        reward(101, 9002, 1);
        assertNotEquals(0, field(battlepass(option, 1), 2));
        assertTrue(player.battlepass.getTakenRewards().isEmpty());
        assertEquals(0, player.inventory.granted);
    }

    @Test
    void battlepassSelectedChestGivesChosenItem() throws Exception {
        bpTable();
        var chest =
                JSON.fromJson(
                        "{\"id\":9002,\"stackLimit\":10,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_SELECTABLE_CHEST\",\"itemUse\":[{\"useOp\":\"ITEM_USE_ADD_SELECT_ITEM\",\"useParam\":[\"9001,9001\"]}]}",
                        ItemData.class);
        chest.onLoad();
        GameData.getItemDataMap().put(9002, chest);
        reward(101, 9002, 1);
        assertEquals(0, field(battlepass(2, 1), 2));
        assertEquals(1, player.inventory.granted);
    }

    DynamicMessage trial(boolean passed) throws Exception {
        var state = TrialAvatarPlayerData.RewardInfoItem.create(55, 101);
        state.setPassedDungeon(passed);
        player.activities.data.setDetail(
                TrialAvatarPlayerData.of().rewardInfoList(List.of(state)).build());
        return trialClaim();
    }

    DynamicMessage trialClaim() throws Exception {
        route(29904, msg("BAAFLCGLIKG", 14, 55));
        return reply(PacketReceivedTrialAvatarActivityRewardRsp.class, 28619, "EGPDFJPMBCG");
    }

    @Test
    void trialRewardsRequireClearAndCannotRepeat() throws Exception {
        assertNotEquals(0, field(trial(false), 9));
        assertEquals(0, player.inventory.granted);
        assertEquals(0, field(trial(true), 9));
        assertEquals(5, player.inventory.granted);
        assertNotEquals(0, field(trialClaim(), 9));
        assertEquals(5, player.inventory.granted);
        assertEquals(1, player.activities.data.saves);
        assertEquals(1, player.saves);
    }

    @Test
    void trialFullBagPreservesClaimAndMenuState() throws Exception {
        fullBag();
        assertNotEquals(0, field(trial(true), 9));
        assertEquals(0, player.activities.data.saves);
        var builder = emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo.newBuilder();
        player.activities.handler.onProtoBuild(player.activities.data, builder);
        assertTrue(builder.hasTrialAvatarInfo());
        assertFalse(builder.getTrialAvatarInfo().getRewardInfoList(0).getReceivedReward());
    }

    DynamicMessage tower() throws Exception {
        route(26219, msg("HCJGOGFMCMB", 4, 1001));
        return reply(PacketTowerGetFloorStarRewardRsp.class, 24133, "JJKFAONLANH");
    }

    TowerLevelRecord towerRecord(int stars) {
        GameData.getTowerFloorDataMap()
                .put(
                        1001,
                        JSON.fromJson(
                                "{\"floorId\":1001,\"rewardIdThreeStars\":101,\"rewardIdSixStars\":101,\"rewardIdNineStars\":101}",
                                TowerFloorData.class));
        var record = new TowerLevelRecord(1001).setLevelStars(1, stars);
        player.tower.records.put(1001, record);
        return record;
    }

    @Test
    void towerClaimGrantsOnlyReachedTiersAndPersistsMask() throws Exception {
        var record = towerRecord(6);
        assertEquals(0, field(tower(), 10));
        assertEquals(10, player.inventory.granted);
        assertEquals(3, record.getFloorStarRewardProgress());
        assertNotEquals(0, field(tower(), 10));
        assertEquals(10, player.inventory.granted);
        record.setLevelStars(1, 9);
        assertEquals(0, field(tower(), 10));
        assertEquals(15, player.inventory.granted);
        assertEquals(7, record.getFloorStarRewardProgress());
        var notification = reply(PacketTowerFloorRecordChangeNotify.class, 4564, "ILJAAEHNCPO");
        var floor = (Message) ((List<?>) field(notification, 5)).get(0);
        assertEquals(7, field(floor, 15));
    }

    @Test
    void towerClaimFullBagKeepsProgress() throws Exception {
        var record = towerRecord(9);
        fullBag();
        assertNotEquals(0, field(tower(), 10));
        assertEquals(0, record.getFloorStarRewardProgress());
    }

    @Test
    void towerClaimMissingFloorAlwaysReplies() throws Exception {
        assertNotEquals(0, field(tower(), 10));
    }

    @Test
    void anchorCreatesOnePhysicalGadgetAndRemovesIt() throws Exception {
        GameData.getGadgetDataMap()
                .put(
                        70500004,
                        JSON.fromJson(
                                "{\"id\":70500004,\"type\":\"Gadget\",\"jsonName\":\"SceneObj_Toys_PortableTeleport\"}",
                                GadgetData.class));
        anchorItem(2);
        assertEquals(0, field(place(false), 2));
        assertEquals(1, player.scene.entities.size());
        var anchor = player.getPortableAnchor();
        anchor.spawn(player);
        assertEquals(1, player.scene.entities.size());
        assertEquals(0, field(operate(anchor.getId(), 2), 4));
        assertTrue(player.scene.entities.isEmpty());
    }

    @Test
    void loginWidgetStateContainsSavedAnchor() throws Exception {
        anchorItem(1);
        place(true);
        player.sendPacket(new PacketAllWidgetDataNotify(player));
        var result =
                reply(
                        PacketAllWidgetDataNotify.class,
                        Protocol48.opcode("AllWidgetDataNotify"),
                        "JNMPOGLGNAD");
        assertEquals(1, ((List<?>) field(result, 1)).size());
    }
}
