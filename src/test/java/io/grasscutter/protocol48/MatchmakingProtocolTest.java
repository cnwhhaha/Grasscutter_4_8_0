package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.dungeon.DungeonData;
import emu.grasscutter.game.activity.ActivityManager;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.systems.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.OnlinePlayerInfoOuterClass.OnlinePlayerInfo;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.*;

class MatchmakingProtocolTest {
    static final String SCHEMA = "matchmaking-4.8.pb";
    public static class TestPlayer extends Player {
        List<BasePacket> packets; TestActivities activities; boolean available; int rank;
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public int getLevel() { return rank; }
        @Override public int getWorldLevel() { return 0; }
        @Override public ActivityManager getActivityManager() { return activities; }
        @Override public OnlinePlayerInfo getOnlinePlayerInfo() {
            return OnlinePlayerInfo.newBuilder().setUid(getUid()).setNickname("match-test-" + getUid()).build();
        }
    }
    public static class TestActivities extends ActivityManager {
        boolean active; int day;
        TestActivities() { super(null); }
        @Override public boolean isActivityActive(int id) { return active && id == 5200; }
        @Override public boolean isActivityOpen(int id) { return active && id == 5200; }
        @Override public int getOpenDay(int id) { return day; }
    }
    public static class TestSession extends GameSession {
        TestPlayer player; GameServer server;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public GameServer getServer() { return server; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }
    public static class TestMultiplayer extends MultiplayerSystem {
        MatchmakingSystem48 matches;
        TestMultiplayer() { super(null); }
        @Override public MatchmakingSystem48 getMatchmaking48() { return matches; }
    }
    static class Matching extends MatchmakingSystem48 {
        int enters, dungeon; List<Player> matched;
        Matching(GameServer server, AtomicLong clock) { super(server, clock::get); }
        @Override protected boolean eligible(Player player) {
            return getServer().getPlayerByUid(player.getUid()) == player && ((TestPlayer) player).available;
        }
        @Override protected void enterMatchedDungeon(List<Player> players, int dungeon) {
            enters++; this.matched = players; this.dungeon = dungeon;
        }
    }
    GameServer server; Map<Integer,Player> online; Matching matching; GameServerPacketHandler router; AtomicLong clock;
    TestPlayer a, b; Map<Integer,DungeonData> oldDungeons;
    @BeforeEach void setup() throws Exception {
        oldDungeons = new HashMap<>(GameData.getDungeonDataMap()); GameData.getDungeonDataMap().clear();
        var gson = new Gson();
        for (int id : new int[]{100, 101}) GameData.getDungeonDataMap().put(id, gson.fromJson(
                "{\"id\":" + id + ",\"limitLevel\":20,\"involveType\":\"INVOLVE_SINGLE_MULTIPLE\"}", DungeonData.class));
        server = allocate(GameServer.class); online = new HashMap<>();
        set(server,GameServer.class,"players",online);
        var mp = allocate(TestMultiplayer.class); clock = new AtomicLong(1795000000000L);
        set(server,GameServer.class,"multiplayerSystem",mp);
        matching = new Matching(server, clock); mp.matches = matching;
        router = allocate(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        for (var type : List.of(HandlerPlayerStartMatchReq.class, HandlerPlayerCancelMatchReq.class,
                HandlerPlayerConfirmMatchReq.class, HandlerPlayerConfirmMatchResultReq.class)) router.registerPacketHandler(type);
        a = player(3333); b = player(4444);
    }
    TestPlayer player(int uid) throws Exception {
        var player = allocate(TestPlayer.class); player.setUid(uid); player.rank = 60;
        player.packets = new ArrayList<>(); player.available = true;
        player.activities = allocate(TestActivities.class); player.activities.active = true; player.activities.day = 4;
        online.put(uid, player); return player;
    }
    @AfterEach void restore() { GameData.getDungeonDataMap().clear(); GameData.getDungeonDataMap().putAll(oldDungeons); }
    void route(TestPlayer player, int cmd, Message message) throws Exception {
        var session = allocate(TestSession.class); session.player = player; session.server = server;
        router.handle(session, cmd, new byte[0], message.toByteArray());
    }
    void start(TestPlayer player, int type, int target) throws Exception {
        route(player, 20874, message(SCHEMA, "MBHPOJILLHE", 11, type, type == 1 ? 10 : 2, target).build());
    }
    void confirm(TestPlayer player, int type, boolean agree, boolean second) throws Exception {
        route(player, second ? 22370 : 21862, message(SCHEMA, second ? "DILFOKHEMAF" : "FICANPGFKNA",
                second ? 10 : 13, type, second ? 4 : 2, agree ? 1 : 0).build());
    }
    void cancel(TestPlayer player, int type) throws Exception {
        route(player, 3176, message(SCHEMA, "GKILFPNCBBA", 8, type).build());
    }
    Message reply(TestPlayer player, int cmd, String type) throws Exception {
        var packet = player.packets.stream().filter(p -> p.getOpcode() == cmd).reduce((x,y) -> y).orElseThrow();
        var wire = Protocol48.outbound(packet); assertNotNull(wire);
        var decoded = parse(SCHEMA, type, wire.getData());
        assertTrue(decoded.getUnknownFields().asMap().isEmpty()); return decoded;
    }
    long count(TestPlayer player, int cmd) { return player.packets.stream().filter(p -> p.getOpcode() == cmd).count(); }

    @Test void aSinglePlayerGetsARealQueueAndCanCancelIt() throws Exception {
        start(a, 1, 100);
        assertEquals(0, field(reply(a,20153,"NHNKNHALGDI"),1));
        assertEquals(100, field(reply(a,1931,"OPGJCFENJJB"),14));
        assertEquals(0, count(a,2733));
        cancel(a,1);
        assertEquals(0, field(reply(a,9759,"NDAEICCLMNL"),12));
        assertEquals(2, ((Descriptors.EnumValueDescriptor) field(reply(a,22349,"FMOIHIBOCCK"),9)).getNumber());
    }
    @Test void twoMatchingDungeonPlayersMustBothConfirmBeforeEntering() throws Exception {
        start(a,1,100); start(b,1,100);
        assertEquals(100, field(reply(a,2733,"IAGFOJHOHKN"),4));
        assertEquals(a.getUid(), field(reply(b,2733,"IAGFOJHOHKN"),13));
        confirm(a,1,true,false); assertEquals(0,matching.enters);
        confirm(b,1,true,true); assertEquals(1,matching.enters);
        assertEquals(100,matching.dungeon); assertEquals(List.of(a,b),matching.matched);
        assertEquals(0,field(reply(a,24524,"JCMACEKDBEJ"),14));
        assertEquals(0,field(reply(b,25116,"DEEBPCICPLC"),4));
    }
    @Test void differentDungeonsDoNotMatch() throws Exception {
        start(a,1,100); start(b,1,101); assertEquals(0,count(a,2733)); assertEquals(0,count(b,2733));
    }
    @Test void unsupportedModesUnknownDungeonsAndInsufficientRankReturnErrors() throws Exception {
        start(a,2,100); assertNotEquals(0,field(reply(a,20153,"NHNKNHALGDI"),1));
        start(a,1,999999); assertNotEquals(0,field(reply(a,20153,"NHNKNHALGDI"),1));
        a.rank=1; start(a,1,100); assertNotEquals(0,field(reply(a,20153,"NHNKNHALGDI"),1));
    }
    @Test void repeatingStartDoesNotDuplicateQueueEntries() throws Exception {
        start(a,1,100); start(a,1,100); assertEquals(0,count(a,2733));
        start(b,1,100); assertEquals(1,count(a,2733));
    }
    @Test void switchingTargetsDoesNotReplaceTheActiveQueue() throws Exception {
        start(a,1,100); start(a,1,101);
        assertNotEquals(0,field(reply(a,20153,"NHNKNHALGDI"),1));
        start(b,1,100); assertEquals(1,count(a,2733));
    }
    @Test void rejectingConfirmationDismissesEveryoneWithoutEntering() throws Exception {
        start(a,1,100); start(b,1,100); confirm(a,1,false,false);
        assertEquals(1,count(b,22349)); assertEquals(0,matching.enters);
        start(a,1,101); start(b,1,101); assertEquals(2,count(a,2733));
    }
    @Test void repeatedConfirmationCannotEnterTwice() throws Exception {
        start(a,1,100); start(b,1,100);
        confirm(a,1,true,false); confirm(a,1,true,false); assertEquals(0,matching.enters);
        confirm(b,1,true,true); confirm(b,1,true,true); assertEquals(1,matching.enters);
        assertEquals(0,field(reply(b,25116,"DEEBPCICPLC"),4));
    }
    @Test void confirmationWithoutAPendingMatchReturnsAnError() throws Exception {
        confirm(a,1,true,false); assertNotEquals(0,field(reply(a,24524,"JCMACEKDBEJ"),14));
        assertEquals(0,matching.enters);
    }
    @Test void confirmationTimeoutDismissesTheMatch() throws Exception {
        start(a,1,100); start(b,1,100); clock.addAndGet(10001); matching.tick();
        assertEquals(1,count(a,22349)); assertEquals(1,count(b,22349)); assertEquals(0,matching.enters);
    }
    @Test void disconnectedPlayersAreRemovedFromTheQueue() throws Exception {
        start(a,1,100); online.remove(a.getUid()); matching.tick(); start(b,1,100);
        assertEquals(0,count(b,2733));
    }
    @Test void disconnectedPlayersDismissPendingConfirmations() throws Exception {
        start(a,1,100); start(b,1,100); online.remove(b.getUid()); matching.tick();
        assertEquals(1,count(a,22349)); assertEquals(0,matching.enters);
    }
    @Test void queueTimeoutAllowsStartingAgain() throws Exception {
        start(a,1,100); clock.addAndGet(300001); matching.tick(); start(a,1,101);
        assertEquals(0,field(reply(a,20153,"NHNKNHALGDI"),1));
    }
    @Test void birdBallUsesTheRealTwoPlayerMatchAndDungeonConfiguration() throws Exception {
        start(a,4,1015); start(b,4,1015);
        var result=reply(a,2733,"IAGFOJHOHKN"); var info=(Message)field(result,1);
        assertEquals(1015,field(info,8));
        assertEquals(2,((List<?>)field(info,15)).size());
        confirm(a,4,true,false); confirm(b,4,true,true);
        assertEquals(9260,matching.dungeon); assertEquals(1,matching.enters);
        assertEquals(2,count(a,21714));
        var confirmation=reply(a,21714,"AFIEFDCOMNM");
        assertEquals(b.getUid(),field(confirmation,7)); assertEquals(true,field(confirmation,1));
    }
    @Test void birdBallRespectsOpenDaysAndActivityAvailability() throws Exception {
        a.activities.day=1; start(a,4,1018); assertNotEquals(0,field(reply(a,20153,"NHNKNHALGDI"),1));
        a.activities.day=4; a.activities.active=false; start(a,4,1015);
        assertNotEquals(0,field(reply(a,20153,"NHNKNHALGDI"),1));
    }
    @Test void birdBallCancelDuringConfirmationSendsTheNativeDismissMessage() throws Exception {
        start(a,4,1015); start(b,4,1015); cancel(a,4);
        assertEquals(1,count(b,7521)); assertEquals(0,matching.enters);
        assertEquals(1015,field(reply(b,7521,"JGHPPOEICDM"),12));
    }
}
