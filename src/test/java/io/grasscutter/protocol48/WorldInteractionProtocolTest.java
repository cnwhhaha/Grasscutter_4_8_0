package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.config.Configuration;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.managers.mapmark.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.SceneConfig;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import sun.misc.Unsafe;

class WorldInteractionProtocolTest {
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    static {
        try (var stream = WorldInteractionProtocolTest.class.getResourceAsStream("/protocol48/world-interaction-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(stream), new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static class TestPlayer extends Player {
        List<BasePacket> packets;
        Map<String, MapMark> marks;
        MapMarksManager markManager;
        TeamManager team;
        TestStorage storage;
        TestSession session;
        TestScene scene;
        int saves;
        boolean multiplayer;
        @Override public Map<String, MapMark> getMapMarks() { return marks; }
        @Override public MapMarksManager getMapMarksManager() { return markManager; }
        @Override public TeamManager getTeamManager() { return team; }
        @Override public AvatarStorage getAvatars() { return storage; }
        @Override public GameSession getSession() { return session; }
        @Override public Scene getScene() { return scene; }
        @Override public boolean isInMultiplayer() { return multiplayer; }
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

    public static class TestStorage extends AvatarStorage {
        TestStorage(Player player) { super(player); }
        @Override public Avatar getAvatarByGuid(long guid) {
            return getAvatars().values().stream().filter(a -> a.getGuid() == guid).findFirst().orElse(null);
        }
    }

    public static class TestScriptManager extends SceneScriptManager {
        SceneConfig config;
        TestScriptManager() { super(null); }
        @Override public SceneConfig getConfig() { return config; }
    }

    public static class TestScene extends Scene {
        Map<Integer, GameEntity> testEntities;
        TestScriptManager scripts;
        List<Integer> killed;
        TestScene() { super(null, null); }
        @Override public Map<Integer, GameEntity> getEntities() { return testEntities; }
        @Override public GameEntity getEntityById(int id) { return testEntities.get(id); }
        @Override public List<Player> getPlayers() { return List.of(); }
        @Override public SceneScriptManager getScriptManager() { return scripts; }
        @Override public void onPlayerCreateGadget(EntityClientGadget gadget) { testEntities.put(gadget.getId(), gadget); }
        @Override public void killEntity(GameEntity entity) { killed.add(entity.getId()); }
        void checkDeathPlane() { super.checkPlayerRespawn(); }
    }

    private TestPlayer player;
    private GameServerPacketHandler handler;
    private int previousTeamLimit;

    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        previousTeamLimit = Configuration.GAME_OPTIONS.avatarLimits.singlePlayerTeam;
        Configuration.GAME_OPTIONS.avatarLimits.singlePlayerTeam = 4;
        player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.packets = new ArrayList<>();
        player.marks = new HashMap<>();
        player.markManager = new MapMarksManager(player);
        player.team = new TeamManager(player);
        player.storage = new TestStorage(player);
        player.session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        player.session.player = player;
        player.scene = (TestScene) MEMORY.allocateInstance(TestScene.class);
        set(player.scene, Scene.class, "players", List.of());
        player.scene.testEntities = new ConcurrentHashMap<>();
        player.scene.killed = new ArrayList<>();
        player.scene.scripts = (TestScriptManager) MEMORY.allocateInstance(TestScriptManager.class);
        player.scene.scripts.config = new SceneConfig();
        player.scene.scripts.config.die_y = 130;
        for (int i = 1; i <= 17; i++) {
            var avatar = (Avatar) MEMORY.allocateInstance(Avatar.class);
            set(avatar, Avatar.class, "avatarId", 10000000 + i);
            set(avatar, Avatar.class, "guid", 0x123456780000L + i);
            player.storage.getAvatars().put(avatar.getAvatarId(), avatar);
            if (i == 1) {
                var entity = (EntityAvatar) MEMORY.allocateInstance(EntityAvatar.class);
                set(entity, EntityAvatar.class, "avatar", avatar);
                player.team.getActiveTeam().add(entity);
                player.team.getTeams().get(1).getAvatars().add(avatar.getAvatarId());
            }
        }
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        for (var type : List.of(HandlerMarkMapReq.class, HandlerSetUpAvatarTeamReq.class, HandlerEvtCreateGadgetNotify.class))
            handler.registerPacketHandler(type);
    }

    @AfterEach void restore() { Configuration.GAME_OPTIONS.avatarLimits.singlePlayerTeam = previousTeamLimit; }

    private static DynamicMessage message(String name, Object... fields) {
        var descriptor = NATIVE.findMessageTypeByName(name);
        var result = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2)
            result.setField(descriptor.findFieldByNumber((Integer) fields[i]), fields[i + 1]);
        return result.build();
    }

    private static Object field(Message msg, int number) { return msg.getField(msg.getDescriptorForType().findFieldByNumber(number)); }

    private DynamicMessage reply(Class<?> type, int opcode, String raw) throws Exception {
        var packet = player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire, "Reply must have a 4.8 opcode and layout");
        assertEquals(opcode, wire.getOpcode());
        var msg = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), wire.getData());
        assertTrue(msg.getUnknownFields().asMap().isEmpty());
        return msg;
    }

    private static DynamicMessage point(float x, float z, String name) {
        return message("OMFGOHGKOOC", 1, 100, 2, name, 3, message("BNLPFBMPCMG", 1, x, 3, z), 8, 1007010103);
    }

    private void mark(int operation, Message point, Message old) {
        var request = DynamicMessage.newBuilder(NATIVE.findMessageTypeByName("CIGFMNGIMFO"));
        var descriptor = request.getDescriptorForType();
        request.setField(descriptor.findFieldByNumber(4), descriptor.findFieldByNumber(4).getEnumType().findValueByNumber(operation));
        if (point != null) request.setField(descriptor.findFieldByNumber(12), point);
        if (old != null) request.setField(descriptor.findFieldByNumber(6), old);
        handler.handle(player.session, 23711, new byte[0], request.build().toByteArray());
    }

    @Test void customMarkerAddRepliesWithItsLayerAndPosition() throws Exception {
        mark(0, point(364.8f, 228.8f, "mine"), null);
        assertEquals(1, player.marks.size());
        assertEquals(1, player.saves);
        var response = reply(PacketMarkMapRsp.class, 9612, "MDNCEDKIACH");
        var result = (Message) ((List<?>) field(response, 15)).get(0);
        assertEquals("mine", field(result, 2));
        assertEquals(1007010103, field(result, 8));
        assertEquals(364.8f, field((Message) field(result, 3), 1));
    }

    @Test void movingMarkerUsesOldPointAndDoesNotLeaveDuplicate() throws Exception {
        var old = point(300, 200, "old");
        mark(0, old, null);
        mark(1, point(450, 250, "new"), old);
        assertEquals(1, player.marks.size());
        assertEquals("new", player.marks.values().iterator().next().getName());
    }

    @Test void markerDeleteAndGetReturnTheSavedList() throws Exception {
        var point = point(300, 200, "pin");
        mark(0, point, null);
        mark(2, point, null);
        mark(3, null, null);
        assertTrue(player.marks.isEmpty());
        assertEquals(2, player.saves);
        assertTrue(((List<?>) field(reply(PacketMarkMapRsp.class, 9612, "MDNCEDKIACH"), 15)).isEmpty());
    }

    @ParameterizedTest @CsvSource({"538.1,false", "100,true"})
    void geoConstructUsesItsRealHeightAtTheSceneDeathPlane(float height, boolean shouldDie) {
        var notify = message("IJLOKMJGOOG", 4, 880804884, 9, 41005004,
                7, message("BNLPFBMPCMG", 1, 341.8f, 2, height, 3, 215.2f),
                6, message("BNLPFBMPCMG", 2, 100.03f), 8, 16777227);
        handler.handle(player.session, 8684, new byte[0], notify.toByteArray());
        var gadget = player.scene.getEntityById(880804884);
        assertNotNull(gadget);
        assertEquals(height, gadget.getPosition().getY(), 0.001f);
        assertEquals(341.8f, gadget.getPosition().getX(), 0.001f);
        assertEquals(100.03f, gadget.getRotation().getY(), 0.001f);
        for (int tick = 0; tick < 35; tick++) player.scene.checkDeathPlane();
        assertEquals(shouldDie, !player.scene.killed.isEmpty());
    }

    private List<Long> guids(int count) {
        var values = new ArrayList<Long>();
        for (int i = 1; i <= count; i++) values.add(0x123456780000L + i);
        return values;
    }

    private void configureTeam(int teamId, List<Long> guids) {
        var request = message("LBLCMFCPBBB", 6, guids, 13, 0x123456780001L, 14, teamId);
        handler.handle(player.session, 21020, new byte[0], request.toByteArray());
    }

    @Test void validFourAvatarTeamIsUpdatedAndAcknowledged() throws Exception {
        configureTeam(2, guids(4));
        assertEquals(4, player.team.getTeams().get(2).size());
        var response = reply(PacketSetUpAvatarTeamRsp.class, 496, "IKOPLBFCACL");
        assertEquals(0, field(response, 5));
        assertEquals(2, field(response, 10));
        assertEquals(guids(4), field(response, 6));
    }

    @ParameterizedTest @ValueSource(ints = {8, 16})
    void expandedTeamPreservesEveryGuidInTheReplyAndTeamCopy(int count) throws Exception {
        Configuration.GAME_OPTIONS.avatarLimits.singlePlayerTeam = 16;
        configureTeam(2, guids(count));
        assertEquals(count, player.team.getTeams().get(2).size());
        assertEquals(guids(count), field(reply(PacketSetUpAvatarTeamRsp.class, 496, "IKOPLBFCACL"), 6));
        var copy = new TeamInfo();
        copy.copyFrom(player.team.getTeams().get(2));
        assertEquals(player.team.getTeams().get(2).getAvatars(), copy.getAvatars());
    }

    @Test void seventeenthAvatarIsRejectedWithoutChangingTheTeam() throws Exception {
        Configuration.GAME_OPTIONS.avatarLimits.singlePlayerTeam = 16;
        configureTeam(2, guids(16));
        var before = List.copyOf(player.team.getTeams().get(2).getAvatars());
        player.packets.clear();
        configureTeam(2, guids(17));
        assertEquals(Retcode.RET_TEAM_COST_EXCEED_LIMIT_VALUE,
                field(reply(PacketSetUpAvatarTeamRsp.class, 496, "IKOPLBFCACL"), 5));
        assertEquals(before, player.team.getTeams().get(2).getAvatars());
    }

    @ParameterizedTest @ValueSource(ints = {0, 5})
    void invalidTeamSizeRepliesImmediatelyAndPreservesExistingTeam(int count) throws Exception {
        var before = List.copyOf(player.team.getTeams().get(1).getAvatars());
        configureTeam(1, guids(count));
        assertNotEquals(0, field(reply(PacketSetUpAvatarTeamRsp.class, 496, "IKOPLBFCACL"), 5));
        assertEquals(before, player.team.getTeams().get(1).getAvatars());
    }

    @Test void unknownTeamIsAcknowledgedWithAnError() throws Exception {
        configureTeam(999, guids(1));
        assertEquals(Retcode.RET_CAN_NOT_FIND_TEAM_VALUE,
                field(reply(PacketSetUpAvatarTeamRsp.class, 496, "IKOPLBFCACL"), 5));
    }

    @Test void unknownAvatarIsAcknowledgedWithAnError() throws Exception {
        configureTeam(2, List.of(999999999L));
        assertEquals(Retcode.RET_CAN_NOT_FIND_AVATAR_VALUE,
                field(reply(PacketSetUpAvatarTeamRsp.class, 496, "IKOPLBFCACL"), 5));
        assertTrue(player.team.getTeams().get(2).getAvatars().isEmpty());
    }

    @Test void duplicateAvatarIsAcknowledgedWithAnError() throws Exception {
        configureTeam(2, List.of(guids(1).get(0), guids(1).get(0)));
        assertEquals(Retcode.RET_DUPLICATE_AVATAR_VALUE,
                field(reply(PacketSetUpAvatarTeamRsp.class, 496, "IKOPLBFCACL"), 5));
        assertTrue(player.team.getTeams().get(2).getAvatars().isEmpty());
    }
}
