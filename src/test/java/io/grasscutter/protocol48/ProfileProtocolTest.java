package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ProfilePictureData;
import emu.grasscutter.data.excels.avatar.AvatarCostumeData;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.friends.*;
import emu.grasscutter.game.inventory.Inventory;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.quest.QuestManager;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.SocialDetailOuterClass.SocialDetail;
import emu.grasscutter.net.proto48.*;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import sun.misc.Unsafe;

class ProfileProtocolTest {
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Unsafe MEMORY;
    private static final Gson JSON = new Gson();
    private static final ExclusionStrategy PROFILE_FIELDS = new ExclusionStrategy() {
        private final Set<String> fields = Set.of("nickname", "signature", "headImage", "profilePictureId",
                "nameCardId", "birthday", "showAvatarList", "showNameCardList");
        @Override public boolean shouldSkipField(FieldAttributes field) {
            return field.getDeclaringClass() == Player.class && !fields.contains(field.getName());
        }
        @Override public boolean shouldSkipClass(Class<?> type) { return false; }
    };
    private static final Gson PROFILE_JSON = new GsonBuilder().setExclusionStrategies(PROFILE_FIELDS).create();
    static {
        try (var input = ProfileProtocolTest.class.getResourceAsStream("/protocol48/profile-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    public static class ProfilePlayer extends Player {
        AvatarStorage avatars;
        Inventory inventory;
        QuestManager quests;
        FriendsList friends;
        PlayerProfile profile;
        GameServer server;
        Set<Integer> cards;
        Set<Integer> costumes;
        List<BasePacket> packets;
        List<String> saves;
        @Override public int getUid() { return 3333; }
        @Override public int getLevel() { return 60; }
        @Override public int getWorldLevel() { return 8; }
        @Override public boolean isOnline() { return true; }
        @Override public int getFinishedAchievementNum() { return 0; }
        @Override public AvatarStorage getAvatars() { return avatars; }
        @Override public Inventory getInventory() { return inventory; }
        @Override public QuestManager getQuestManager() { return quests; }
        @Override public FriendsList getFriendsList() { return friends; }
        @Override public PlayerProfile getProfile() { return profile; }
        @Override public GameServer getServer() { return server; }
        @Override public Set<Integer> getNameCardList() { return cards; }
        @Override public Set<Integer> getCostumeList() { return costumes; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() { saves.add(PROFILE_JSON.toJson(this, Player.class)); }
    }

    private static class ProfileAvatar extends Avatar {
        private final int avatarId;
        ProfileAvatar(int avatarId) { this.avatarId = avatarId; setLevel(90); }
        @Override public int getAvatarId() { return avatarId; }
    }

    public static class ProfileSession extends GameSession {
        ProfilePlayer player;
        ProfileSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public GameServer getServer() { return player.server; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    private final Map<Integer, ProfilePictureData> pictures = new HashMap<>();
    private final Map<Integer, AvatarCostumeData> costumeData = new HashMap<>();
    private ProfilePlayer player;
    private ProfileSession session;
    private GameServerPacketHandler handler;

    @BeforeAll static void initializeApplication() {
        // Initialize the application before Configuration's dependent constants, as at server startup.
        assertNotNull(Grasscutter.getConfig());
    }

    private static ProfilePlayer player() throws Exception {
        // Keep the real Player setters/profile builder; replace only database I/O and external managers.
        var p = (ProfilePlayer) MEMORY.allocateInstance(ProfilePlayer.class);
        p.packets = new ArrayList<>();
        p.saves = new ArrayList<>();
        p.cards = new HashSet<>(Set.of(210001, 210002));
        p.costumes = new HashSet<>(Set.of(202101));
        p.profile = new PlayerProfile();
        p.avatars = new AvatarStorage(p);
        for (int id : new int[]{10000005, 10000021, 10000015})
            p.avatars.getAvatars().put(id, new ProfileAvatar(id));
        p.inventory = new Inventory(p);
        p.quests = new QuestManager(p);
        p.friends = new FriendsList(p);
        p.server = (GameServer) MEMORY.allocateInstance(GameServer.class);
        var players = GameServer.class.getDeclaredField("players");
        players.setAccessible(true);
        players.set(p.server, new java.util.concurrent.ConcurrentHashMap<Integer, Player>());
        p.server.registerPlayer(p);
        p.setHeadImage(10000005);
        p.setNickname("Traveler");
        p.setSignature("");
        p.setBirthday(0, 0);
        p.setNameCardId(210001);
        p.setShowAvatarList(List.of(10000021));
        p.setShowNameCardList(List.of(210001));
        return p;
    }

    @BeforeEach void setup() throws Exception {
        pictures.putAll(GameData.getProfilePictureDataMap());
        costumeData.putAll(GameData.getAvatarCostumeDataMap());
        GameData.getProfilePictureDataMap().clear();
        try (var input = getClass().getResourceAsStream("/protocol48/profile-picture-resources-4.8.json")) {
            var resources = JSON.fromJson(new String(input.readAllBytes(), StandardCharsets.UTF_8), ProfilePictureData[].class);
            assertEquals(127, resources.length);
            for (var row : resources) GameData.getProfilePictureDataMap().put(row.getId(), row);
        }
        GameData.getAvatarCostumeDataMap().put(202101,
                JSON.fromJson("{\"skinId\":202101,\"characterId\":10000021}", AvatarCostumeData.class));
        player = player();
        session = (ProfileSession) MEMORY.allocateInstance(ProfileSession.class);
        session.player = player;
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var field = GameServerPacketHandler.class.getDeclaredField("handlers");
        field.setAccessible(true);
        field.set(handler, new Int2ObjectOpenHashMap<>());
        for (var type : List.of(HandlerGetPlayerSocialDetailReq.class, HandlerSetPlayerHeadImageReq.class,
                HandlerSetPlayerNameReq.class, HandlerSetPlayerSignatureReq.class, HandlerSetPlayerBirthdayReq.class,
                HandlerSetNameCardReq.class, HandlerGetAllUnlockNameCardReq.class, HandlerGetProfilePictureDataReq.class,
                HandlerUpdatePlayerShowNameCardListReq.class, HandlerUpdatePlayerShowAvatarListReq.class))
            handler.registerPacketHandler(type);
    }

    @AfterEach void restoreResources() {
        GameData.getProfilePictureDataMap().clear();
        GameData.getProfilePictureDataMap().putAll(pictures);
        GameData.getAvatarCostumeDataMap().clear();
        GameData.getAvatarCostumeDataMap().putAll(costumeData);
    }

    private static DynamicMessage message(String raw, Object... fields) {
        var descriptor = NATIVE.findMessageTypeByName(raw);
        var builder = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2)
            builder.setField(descriptor.findFieldByNumber((Integer) fields[i]), fields[i + 1]);
        return builder.build();
    }

    private static Object field(Message message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private void request(String name, int opcode, String raw, Object... fields) {
        assertEquals(opcode, Protocol48.opcode(name));
        handler.handle(session, opcode, new byte[0], message(raw, fields).toByteArray());
    }

    private DynamicMessage reply(Class<?> type, int opcode, String raw) throws Exception {
        var original = player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var converted = Protocol48.outbound(original);
        assertNotNull(converted);
        assertEquals(opcode, converted.getOpcode());
        var result = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), converted.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    @Test void editProfileQueryReturnsFullPersonalDetails() throws Exception {
        request("GetPlayerSocialDetailReq", 22858, "PBNMJIDHMGH", 1, 3333);
        var response = reply(PacketGetPlayerSocialDetailRsp.class, 27437, "GDBIFNCBOCG");
        assertEquals(0, field(response, 10));
        var detail = (Message) field(response, 9);
        assertEquals(3333, field(detail, 1));
        assertEquals("Traveler", field(detail, 2));
        assertEquals(210001, field(detail, 14));
        assertEquals(1, field((Message) field(detail, 25), 3));
        assertEquals(1, ((List<?>) field(detail, 22)).size());
    }

    @Test void unavailableProfileReplyPreservesTheErrorCode() throws Exception {
        player.sendPacket(new PacketGetPlayerSocialDetailRsp(null));
        assertNotEquals(0, field(reply(PacketGetPlayerSocialDetailRsp.class, 27437, "GDBIFNCBOCG"), 10));
    }

    @Test void nicknameChangeUpdatesTheProfileAndSaves() throws Exception {
        request("SetPlayerNameReq", 6348, "FNNIJOOLCCD", 12, "旅行者测试");
        assertEquals("旅行者测试", player.getNickname());
        assertEquals("旅行者测试", player.getProfile().getName());
        assertEquals(1, player.saves.size());
        assertEquals("旅行者测试", field(reply(PacketSetPlayerNameRsp.class, 3388, "MKMIMMPAMCG"), 7));
    }

    @ParameterizedTest
    @ValueSource(strings = {"新的签名 ✨", ""})
    void signatureCanBeChangedAndCleared(String value) throws Exception {
        player.setSignature("Old signature");
        request("SetPlayerSignatureReq", 3467, "OGELEPCJBGK", 15, value);
        assertEquals(value, player.getSignature());
        assertEquals(value, player.getProfile().getSignature());
        assertEquals(1, player.saves.size());
        assertEquals(value, field(reply(PacketSetPlayerSignatureRsp.class, 7425, "HIKNFPNPMBE"), 7));
    }

    @ParameterizedTest
    @CsvSource({"1,10000005", "100,10000021", "200,10000015", "101,10000021"})
    void avatarAndCostumePictureIdsAreResolvedAndSaved(int pictureId, int avatarId) throws Exception {
        request("SetPlayerHeadImageReq", 27353, "IINDCNICEOD", 11, pictureId);
        assertEquals(pictureId, player.getProfilePictureId());
        assertEquals(avatarId, player.getHeadImage());
        assertEquals(pictureId, player.getProfile().getHeadImageId());
        assertEquals(1, player.saves.size());
        var value = (Message) field(reply(PacketSetPlayerHeadImageRsp.class, 29049, "KEEDPGIHMAP"), 4);
        assertEquals(avatarId, field(value, 1));
        assertEquals(pictureId, field(value, 3));
        assertEquals(pictureId == 101 ? 202101 : 0, field(value, 2));
    }

    @Test void unknownAndLockedPortraitsCannotChangeTheStoredPicture() {
        player.costumes.clear();
        int lockedAvatar = GameData.getProfilePictureDataMap().values().stream()
                .filter(p -> "PROFILE_PICTURE_UNLOCK_BY_AVATAR".equals(p.getUnlockType()) && !p.isUnlocked(player))
                .mapToInt(ProfilePictureData::getId).findFirst().orElseThrow();
        for (int id : new int[]{999999, 101, lockedAvatar})
            request("SetPlayerHeadImageReq", 27353, "IINDCNICEOD", 11, id);
        assertEquals(0, player.getProfilePictureId());
        assertEquals(10000005, player.getHeadImage());
        assertTrue(player.saves.isEmpty());
    }

    @Test void portraitListAnswersTheNewClientRequest() throws Exception {
        request("GetProfilePictureDataReq", 23900, "HKPKGEICGEC");
        var response = reply(ProfileMessages48.PictureListPacket.class, 23999, "HNDCNCAPOIC");
        assertEquals(0, field(response, 7));
        assertEquals(List.of(1, 100, 101, 200), field(response, 12));
    }

    @ParameterizedTest
    @CsvSource({"12,31", "2,29", "11,20"})
    void birthdayMonthAndDayAreKeptDistinctAndSaved(int month, int day) throws Exception {
        request("SetPlayerBirthdayReq", 20974, "PONFLLAKIGA", 4,
                message("GGNFNHLDFIH", 1, month, 2, day));
        assertEquals(month, player.getBirthday().getMonth());
        assertEquals(day, player.getBirthday().getDay());
        assertEquals(1, player.saves.size());
        var birthday = (Message) field(reply(PacketSetPlayerBirthdayRsp.class, 236, "CINAJMIEEGN"), 3);
        assertEquals(month, field(birthday, 1));
        assertEquals(day, field(birthday, 2));
        var detail = (Message) field(reply(PacketGetPlayerSocialDetailRsp.class, 27437, "GDBIFNCBOCG"), 9);
        assertEquals(birthday, field(detail, 6));
    }

    @ParameterizedTest
    @CsvSource({"0,1", "13,1", "2,30", "4,31", "1,0"})
    void invalidBirthdaysStillReturnTheExistingError(int month, int day) throws Exception {
        request("SetPlayerBirthdayReq", 20974, "PONFLLAKIGA", 4,
                message("GGNFNHLDFIH", 1, month, 2, day));
        assertFalse(player.hasBirthday());
        assertTrue(player.saves.isEmpty());
        assertEquals(7022, field(reply(PacketSetPlayerBirthdayRsp.class, 236, "CINAJMIEEGN"), 7));
    }

    @Test void birthdayCannotBeSetTwice() throws Exception {
        player.setBirthday(20, 11);
        request("SetPlayerBirthdayReq", 20974, "PONFLLAKIGA", 4,
                message("GGNFNHLDFIH", 1, 12, 2, 31));
        assertEquals(7009, field(reply(PacketSetPlayerBirthdayRsp.class, 236, "CINAJMIEEGN"), 7));
        assertEquals(11, player.getBirthday().getMonth());
        assertTrue(player.saves.isEmpty());
    }

    @Test void ownedNamecardCanBeSelectedAndSaved() throws Exception {
        request("SetNameCardReq", 9666, "KGMNLMCONDI", 2, 210002);
        assertEquals(210002, player.getNameCardId());
        assertEquals(210002, player.getProfile().getNameCard());
        assertEquals(1, player.saves.size());
        assertEquals(210002, field(reply(PacketSetNameCardRsp.class, 26610, "FEOJNFGGPCG"), 13));
    }

    @Test void lockedNamecardCannotReplaceTheCurrentOne() {
        request("SetNameCardReq", 9666, "KGMNLMCONDI", 2, 999999);
        assertEquals(210001, player.getNameCardId());
        assertTrue(player.saves.isEmpty());
    }

    @Test void namecardListReturnsOwnedCardsAndSupportsAnEmptyList() throws Exception {
        request("GetAllUnlockNameCardReq", 1860, "CCBMKNONJFE");
        var response = reply(PacketGetAllUnlockNameCardRsp.class, 25489, "GGPELELLDJH");
        assertEquals(Set.of(210001, 210002), new HashSet<>((List<?>) field(response, 15)));
        player.cards.clear();
        request("GetAllUnlockNameCardReq", 1860, "CCBMKNONJFE");
        assertEquals(List.of(), field(reply(PacketGetAllUnlockNameCardRsp.class, 25489, "GGPELELLDJH"), 15));
    }

    @Test void namecardShowcaseCanBeEditedAndCleared() throws Exception {
        for (var ids : List.of(List.of(210002, 210001), List.<Integer>of())) {
            request("UpdatePlayerShowNameCardListReq", 50, "PKKHCFMEFPH", 4, ids);
            assertEquals(ids, player.getShowNameCardList());
            assertEquals(ids, field(reply(PacketUpdatePlayerShowNameCardListRsp.class, 1588, "NJNLAMIMIPA"), 10));
        }
        assertEquals(2, player.saves.size());
    }

    @Test void staleShowcaseAvatarDoesNotPreventOpeningProfile() throws Exception {
        player.setShowAvatarList(List.of(10000021, 999999));
        request("GetPlayerSocialDetailReq", 22858, "PBNMJIDHMGH", 1, 3333);
        var detail = (Message) field(reply(PacketGetPlayerSocialDetailRsp.class, 27437, "GDBIFNCBOCG"), 9);
        assertEquals(1, ((List<?>) field(detail, 22)).size());
    }

    @Test void savedProfileFieldsSurviveModelReloadAndAreReturnedByTheEditor() throws Exception {
        request("SetPlayerNameReq", 6348, "FNNIJOOLCCD", 12, "新昵称");
        request("SetPlayerSignatureReq", 3467, "OGELEPCJBGK", 15, "新签名");
        request("SetPlayerHeadImageReq", 27353, "IINDCNICEOD", 11, 101);
        request("SetNameCardReq", 9666, "KGMNLMCONDI", 2, 210002);
        request("SetPlayerBirthdayReq", 20974, "PONFLLAKIGA", 4, message("GGNFNHLDFIH", 1, 11, 2, 20));
        var restored = player();
        var serializer = new GsonBuilder().setExclusionStrategies(PROFILE_FIELDS).registerTypeAdapter(Player.class,
                (InstanceCreator<Player>) type -> restored).create();
        serializer.fromJson(player.saves.get(player.saves.size() - 1), Player.class);
        session.player = restored;
        player = restored;
        request("GetPlayerSocialDetailReq", 22858, "PBNMJIDHMGH", 1, 3333);
        var detail = (Message) field(reply(PacketGetPlayerSocialDetailRsp.class, 27437, "GDBIFNCBOCG"), 9);
        assertEquals("新昵称", field(detail, 2));
        assertEquals("新签名", field(detail, 5));
        assertEquals(210002, field(detail, 14));
        assertEquals(101, field((Message) field(detail, 25), 3));
        assertEquals(11, field((Message) field(detail, 6), 1));
        assertEquals(20, field((Message) field(detail, 6), 2));
    }
}
