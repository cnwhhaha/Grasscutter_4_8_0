package emu.grasscutter.game.systems;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.dungeons.enums.DungeonInvolveType;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.proto48.*;
import emu.grasscutter.net.proto48.MatchMessages48.MatchPacket;
import emu.grasscutter.server.game.*;
import java.io.IOException;
import java.util.*;
import java.util.function.LongSupplier;
import static emu.grasscutter.net.proto48.ClientPlayMessages48.*;

/** In-process queues shared by all sessions on this game server. No simulated teammates. */
public class MatchmakingSystem48 extends BaseGameSystem {
    private record Key(int type, int target, List<Integer> params) {}
    private record Ticket(Player player, Key key, long started) {}
    private static final class Group {
        final List<Ticket> players;
        final Set<Integer> agreed = new HashSet<>();
        final long deadline;
        Group(List<Ticket> players, long deadline) { this.players = players; this.deadline = deadline; }
        Ticket host() { return players.get(0); }
    }
    private final Map<Integer, Ticket> waiting = new LinkedHashMap<>();
    private final Map<Integer, Group> confirming = new HashMap<>();
    private final Map<Integer, Ticket> completed = new HashMap<>();
    private final LongSupplier clock;

    public MatchmakingSystem48(GameServer server) { this(server, System::currentTimeMillis); }
    public MatchmakingSystem48(GameServer server, LongSupplier clock) { super(server); this.clock = clock; }

    public synchronized void start(Player player, UnknownFieldSet request) throws IOException {
        tick();
        int type = integer(request, 11), dungeon = integer(request, 10), match = integer(request, 2);
        Grasscutter.getLogger().info(
                "[Match] UID {} received start type {} dungeon {} match {} scene {} load {} world players {} online {}",
                player.getUid(), type, dungeon, match, player.getSceneId(), player.getSceneLoadState(),
                player.getWorld() == null ? 0 : player.getWorld().getPlayers().size(), player.isOnline());
        var params = new ArrayList<Integer>();
        for (long value : request.getField(15).getVarintList()) {
            if (value < 0 || value > Integer.MAX_VALUE) { startReply(player, type, dungeon, match, -1); return; }
            params.add((int) value);
        }
        for (var bytes : request.getField(15).getLengthDelimitedList()) {
            var input = bytes.newCodedInput();
            while (!input.isAtEnd()) {
                long value = input.readUInt32() & 0xffff_ffffL;
                if (value > Integer.MAX_VALUE) { startReply(player, type, dungeon, match, -1); return; }
                params.add((int) value);
            }
        }
        var key = new Key(type, type == 1 ? dungeon : match, List.copyOf(params));
        boolean eligible = eligible(player), valid = eligible && validTarget(player, type, dungeon, match);
        boolean pendingConfirmation = confirming.containsKey(player.getUid());
        if (!eligible || !valid || pendingConfirmation) {
            Grasscutter.getLogger().info(
                    "[Match] UID {} rejected start: eligible {} valid target {} pending confirmation {}",
                    player.getUid(), eligible, valid, pendingConfirmation);
            startReply(player, type, dungeon, match, -1); return;
        }
        var old = waiting.get(player.getUid());
        if (old != null && !old.key.equals(key)) { startReply(player, type, dungeon, match, 10904); return; }
        var ticket = old != null ? old : new Ticket(player, key, clock.getAsLong());
        waiting.put(player.getUid(), ticket);
        completed.remove(player.getUid());
        startReply(player, type, dungeon, match, 0);
        sendInfo(ticket);
        Grasscutter.getLogger().info("[Match] UID {} queued type {} target {}", player.getUid(), type, key.target);
        var peers = waiting.values().stream().filter(t -> t.key.equals(key))
                .limit(type == 4 ? 2 : 4).sorted(Comparator.comparingInt((Ticket t) -> t.player.getWorldLevel())
                        .thenComparingLong(Ticket::started).thenComparingInt(t -> t.player.getUid())).toList();
        if (peers.size() < 2) return;
        var group = new Group(peers, clock.getAsLong() + 10000);
        for (var peer : peers) {
            waiting.remove(peer.player.getUid()); confirming.put(peer.player.getUid(), group);
        }
        for (var peer : peers) peer.player.sendPacket(success(group));
    }

    protected boolean eligible(Player player) {
        return getServer().getPlayerByUid(player.getUid()) == player && player.isOnline()
                && player.getWorld() != null && player.getScene() != null
                && player.getSceneLoadState() == Player.SceneLoadState.LOADED
                && player.getWorld().getPlayers().size() == 1;
    }

    private boolean validTarget(Player player, int type, int dungeon, int match) {
        if (type == 1) {
            var data = GameData.getDungeonDataMap().get(dungeon);
            return data != null && data.getInvolveType() != DungeonInvolveType.INVOLVE_ONLY_SINGLE
                    && player.getLevel() >= data.getLimitLevel();
        }
        return type == 4 && BirdBallDetails48.multiplayerDungeon(player, match) > 0;
    }

    private static void send(Player player, String name, UnknownFieldSet.Builder fields) {
        player.sendPacket(new MatchPacket(name, fields.build()));
    }
    private static UnknownFieldSet.Builder fields(int... values) {
        var message = UnknownFieldSet.newBuilder();
        for (int i = 0; i < values.length; i += 2) message.addField(values[i], integerField(values[i + 1]));
        return message;
    }
    private static void startReply(Player player, int type, int dungeon, int match, int retcode) {
        send(player, "PlayerStartMatchRsp", fields(1, retcode, 3, dungeon, 8, match, 11, type));
        Grasscutter.getLogger().info("[Match] UID {} start response type {} dungeon {} match {} retcode {}",
                player.getUid(), type, dungeon, match, retcode);
    }
    private static void sendInfo(Ticket ticket) {
        var fields = fields(1, ticket.key.type, 5, ticket.player.getUid(),
                6, ticket.key.type == 4 ? ticket.key.target : 0,
                14, ticket.key.type == 1 ? ticket.key.target : 0);
        var params = UnknownFieldSet.Field.newBuilder();
        ticket.key.params.forEach(params::addVarint);
        if (!ticket.key.params.isEmpty()) fields.addField(13, params.build());
        send(ticket.player, "PlayerMatchInfoNotify", fields);
    }
    private MatchPacket success(Group group) throws IOException {
        var key = group.host().key;
        var message = fields(4, key.type == 1 ? key.target : 0, 8, (int) (group.deadline / 1000),
                12, key.type, 13, group.host().player.getUid());
        if (key.type == 4) {
            var players = UnknownFieldSet.Field.newBuilder();
            for (var ticket : group.players) {
                var online = Protocol48.outbound("OnlinePlayerInfo", ticket.player.getOnlinePlayerInfo().toByteArray());
                players.addLengthDelimited(fields(13, 0).addField(15,
                        messageField(com.google.protobuf.ByteString.copyFrom(online))).build().toByteString());
            }
            var general = fields(8, key.target).addField(15, players.build()).build();
            message.addField(1, messageField(general.toByteString()));
        }
        return new MatchPacket("PlayerMatchSuccNotify", message.build());
    }

    public synchronized void cancel(Player player, int type) {
        var ticket = waiting.get(player.getUid());
        var group = confirming.get(player.getUid());
        boolean found = ticket != null && ticket.key.type == type || group != null && group.host().key.type == type;
        send(player, "PlayerCancelMatchRsp", fields(6, type, 12, found ? 0 : -1));
        if (!found) return;
        if (group != null) dismiss(group, 2);
        else { waiting.remove(player.getUid()); stop(ticket, 2, player.getUid()); }
    }

    public synchronized void confirm(Player player, int type, boolean agreed, boolean resultPhase) {
        var group = confirming.get(player.getUid());
        var done = completed.get(player.getUid());
        boolean valid = group != null && group.host().key.type == type;
        int match = valid ? group.host().key.target : done != null && done.key.type == type ? done.key.target : 0;
        int retcode = valid || done != null && done.key.type == type ? 0 : -1;
        send(player, resultPhase ? "PlayerConfirmMatchResultRsp" : "PlayerConfirmMatchRsp",
                resultPhase ? fields(4, retcode, 10, agreed ? 1 : 0, 13, type, 15, type == 4 ? match : 0)
                        : fields(14, retcode, 3, agreed ? 1 : 0, 12, type, 4, type == 4 ? match : 0));
        if (!valid) return;
        if (!agreed) { dismiss(group, 2); return; }
        if (!group.agreed.add(player.getUid())) return;
        if (type == 4) for (var peer : group.players) send(peer.player, "PlayerGeneralMatchConfirmNotify",
                fields(1, 1, 7, player.getUid(), 12, match));
        if (group.agreed.size() < group.players.size()) return;
        for (var peer : group.players) {
            confirming.remove(peer.player.getUid());
            completed.put(peer.player.getUid(), new Ticket(peer.player, peer.key, clock.getAsLong()));
            stop(peer, 1, group.host().player.getUid());
        }
        try {
            int dungeon = type == 1 ? match : BirdBallDetails48.multiplayerDungeon(group.host().player, match);
            enterMatchedDungeon(group.players.stream().map(Ticket::player).toList(), dungeon);
        } catch (Exception exception) {
            Grasscutter.getLogger().error("[Match] Could not enter matched dungeon", exception);
            for (var peer : group.players) {
                completed.remove(peer.player.getUid());
                send(peer.player, "PlayerMatchAgreedResultNotify", fields(4, 1, 12, group.host().player.getUid(), 13, type));
            }
        }
    }

    protected void enterMatchedDungeon(List<Player> players, int dungeonId) {
        var data = GameData.getDungeonDataMap().get(dungeonId);
        if (data == null || data.getStartPosition() == null) throw new IllegalStateException("Missing matched dungeon");
        var host = players.get(0);
        var world = new World(host, true);
        players.forEach(world::addPlayer);
        if (!getServer().getDungeonSystem().enterDungeon(host, 0, dungeonId, true)) {
            throw new IllegalStateException("Matched dungeon transfer rejected");
        }
        for (int i = 1; i < players.size(); i++) {
            if (!world.transferPlayerToScene(players.get(i), data.getSceneId(), data)) {
                throw new IllegalStateException("Matched guest transfer rejected");
            }
        }
    }

    private static void stop(Ticket ticket, int reason, int host) {
        send(ticket.player, "PlayerMatchStopNotify", fields(2, ticket.key.type, 9, reason, 13, host));
    }
    private void dismiss(Group group, int reason) {
        var uids = UnknownFieldSet.Field.newBuilder();
        group.players.forEach(t -> uids.addVarint(t.player.getUid()));
        for (var peer : group.players) {
            confirming.remove(peer.player.getUid());
            if (peer.key.type == 4) send(peer.player, "PlayerGeneralMatchDismissNotify",
                    fields(11, reason, 12, peer.key.target).addField(14, uids.build()));
            stop(peer, reason, group.host().player.getUid());
        }
    }
    public synchronized void tick() {
        long now = clock.getAsLong();
        for (var entry : List.copyOf(waiting.values())) {
            if (!eligible(entry.player) || now - entry.started >= 300000) {
                waiting.remove(entry.player.getUid()); stop(entry, 3, entry.player.getUid());
            }
        }
        for (var group : new HashSet<>(confirming.values())) {
            if (now >= group.deadline || group.players.stream().anyMatch(t -> !eligible(t.player))) dismiss(group, 9);
        }
        completed.values().removeIf(t -> now - t.started >= 30000);
    }
}
