package emu.grasscutter.game.systems;

import emu.grasscutter.game.CoopRequest;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.player.Player.SceneLoadState;
import emu.grasscutter.game.props.EnterReason;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.proto.EnterTypeOuterClass.EnterType;
import emu.grasscutter.net.proto.MpSettingTypeOuterClass.MpSettingType;
import emu.grasscutter.net.proto.PlayerApplyEnterMpResultNotifyOuterClass;
import emu.grasscutter.net.proto.PlayerQuitFromMpNotifyOuterClass.PlayerQuitFromMpNotify.QuitReason;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.send.*;

public class MultiplayerSystem extends BaseGameSystem {
    private MatchmakingSystem48 matchmaking48;

    public synchronized MatchmakingSystem48 getMatchmaking48() {
        if (matchmaking48 == null) matchmaking48 = new MatchmakingSystem48(getServer());
        return matchmaking48;
    }

    public MultiplayerSystem(GameServer server) {
        super(server);
    }

    public void applyEnterMp(Player player, int targetUid) {
        Player target = getServer().getPlayerByUid(targetUid);
        if (target == null) {
            player.sendPacket(new PacketPlayerApplyEnterMpResultNotify(targetUid, "", false, PlayerApplyEnterMpResultNotifyOuterClass.PlayerApplyEnterMpResultNotify.Reason.REASON_PLAYER_CANNOT_ENTER_MP));
            return;
        }

        // Sanity checks - Dont let player join if already in multiplayer
        if (player.getWorld().isMultiplayer()) {
            return;
        }

        if (target.getMpSetting() == MpSettingType.MP_SETTING_TYPE_NO_ENTER
                || target.getWorld() == null || target.getWorld().getHost() != target) {
            player.sendPacket(new PacketPlayerApplyEnterMpResultNotify(target, false,
                    PlayerApplyEnterMpResultNotifyOuterClass.PlayerApplyEnterMpResultNotify.Reason.REASON_PLAYER_CANNOT_ENTER_MP));
            return;
        }

        /*
        if (target.getWorld().isDungeon()) {
            player.sendPacket(new PacketPlayerApplyEnterMpResultNotify(targetUid, "", false, PlayerApplyEnterMpReason.SceneCannotEnter));
            return;
        }
        */

        // Get request
        CoopRequest request = target.getCoopRequests().get(player.getUid());

        if (request != null && !request.isExpired()) {
            // Join request already exists
            return;
        }

        // Put request in
        request = new CoopRequest(player);
        target.getCoopRequests().put(player.getUid(), request);

        if (target.getMpSetting() == MpSettingType.MP_SETTING_TYPE_ENTER_FREELY) {
            if (target.getWorld().getPlayerCount() >= 4
                    || target.getWorld().getPlayers().stream().anyMatch(p -> p.getSceneLoadState() != SceneLoadState.LOADED)
                    || player.getSceneLoadState() != SceneLoadState.LOADED) {
                target.getCoopRequests().remove(player.getUid());
                player.sendPacket(new PacketPlayerApplyEnterMpResultNotify(target, false,
                        target.getWorld().getPlayerCount() >= 4
                                ? PlayerApplyEnterMpResultNotifyOuterClass.PlayerApplyEnterMpResultNotify.Reason.REASON_MAX_PLAYER
                                : PlayerApplyEnterMpResultNotifyOuterClass.PlayerApplyEnterMpResultNotify.Reason.REASON_SCENE_CANNOT_ENTER));
                return;
            }
            applyEnterMpReply(target, player.getUid(), true);
            return;
        }

        // Packet
        target.sendPacket(new PacketPlayerApplyEnterMpNotify(player));
    }

    public void applyEnterMpReply(Player hostPlayer, int applyUid, boolean isAgreed) {
        // Remove the pending request before any early return so an expired or invalid
        // request cannot be replayed.
        CoopRequest request = hostPlayer.getCoopRequests().remove(applyUid);
        if (request == null) {
            return;
        }

        Player requester = request.getRequester();
        boolean requesterOnline = requester.isOnline();
        if (request.isExpired()) {
            if (requesterOnline) {
                requester.sendPacket(
                        new PacketPlayerApplyEnterMpResultNotify(
                                hostPlayer,
                                false,
                                PlayerApplyEnterMpResultNotifyOuterClass.PlayerApplyEnterMpResultNotify.Reason.REASON_SYSTEM_JUDGE));
            }
            return;
        }

        // A pending request can outlive its requester. Logout removes the player from
        // the world, so check both the session and world before inspecting MP state.
        World requesterWorld = requesterOnline ? requester.getWorld() : null;
        if (!requesterOnline || requesterWorld == null) {
            if (requesterOnline) {
                requester.sendPacket(
                        new PacketPlayerApplyEnterMpResultNotify(
                                hostPlayer,
                                false,
                                PlayerApplyEnterMpResultNotifyOuterClass.PlayerApplyEnterMpResultNotify.Reason.REASON_PLAYER_CANNOT_ENTER_MP));
            }
            return;
        }

        // Sanity checks - Dont let the requesting player join if they are already in multiplayer
        if (requesterWorld.isMultiplayer()) {
            requester.sendPacket(new PacketPlayerApplyEnterMpResultNotify(hostPlayer, false, PlayerApplyEnterMpResultNotifyOuterClass.PlayerApplyEnterMpResultNotify.Reason.REASON_PLAYER_CANNOT_ENTER_MP));
            return;
        }

        // Response packet
        requester.sendPacket(new PacketPlayerApplyEnterMpResultNotify(hostPlayer, isAgreed, PlayerApplyEnterMpResultNotifyOuterClass.PlayerApplyEnterMpResultNotify.Reason.REASON_PLAYER_JUDGE));

        // Declined
        if (!isAgreed) {
            return;
        }

        // Success
        if (!hostPlayer.getWorld().isMultiplayer()) {
            // Player not in multiplayer, create multiplayer world
            World world = new World(hostPlayer, true);

            // Add
            world.addPlayer(hostPlayer);

            // Rejoin packet
            hostPlayer.sendPacket(new PacketPlayerEnterSceneNotify(hostPlayer, hostPlayer, EnterType.ENTER_TYPE_SELF, EnterReason.HostFromSingleToMp, hostPlayer.getScene().getId(), hostPlayer.getPosition()));
        }

        // Set scene pos and id of requester to the host player's
        requester.getPosition().set(hostPlayer.getPosition());
        requester.getRotation().set(hostPlayer.getRotation());
        requester.setSceneId(hostPlayer.getSceneId());

        // Make requester join
        hostPlayer.getWorld().addPlayer(requester);

        // Packet
        requester.sendPacket(new PacketPlayerEnterSceneNotify(requester, hostPlayer, EnterType.ENTER_TYPE_OTHER, EnterReason.TeamJoin, hostPlayer.getScene().getId(), hostPlayer.getPosition()));
    }

    public boolean leaveCoop(Player player) {
        // Make sure player is not in home
        if (player.getCurHomeWorld() != null && player.getCurHomeWorld().isInHome(player)) {
            return false;
        }

        // Make sure player's world is multiplayer
        if (player.getWorld() == null || !player.getWorld().isMultiplayer()) {
            return false;
        }

        // Make sure everyone's scene is loaded
        for (Player p : player.getWorld().getPlayers()) {
            if (p.getSceneLoadState() != SceneLoadState.LOADED) {
                return false;
            }
        }

        if (player.getWorld().getHost() == player) {
            player.sendPacket(new PacketChangeWorldToSingleModeNotify());
        } else {
            player.sendPacket(new PacketPlayerQuitFromMpNotify(QuitReason.BACK_TO_MY_WORLD));
        }

        // Create new world for player
        World world = player.getWorld().createSinglePlayerWorld(player);
        world.addPlayer(player);

        // Packet
        player.sendPacket(new PacketPlayerEnterSceneNotify(player, EnterType.ENTER_TYPE_SELF, EnterReason.TeamBack, player.getScene().getId(), player.getPosition()));

        return true;
    }

    public boolean kickPlayer(Player player, int targetUid) {
        // Make sure player's world is multiplayer and that player is owner
        if (player.getWorld() == null || !player.getWorld().isMultiplayer() || player.getWorld().getHost() != player) {
            return false;
        }

        // Get victim and sanity checks
        Player victim = player.getServer().getPlayerByUid(targetUid);

        if (victim == null || victim == player || victim.getWorld() != player.getWorld()
                || !player.getWorld().getPlayers().contains(victim)) {
            return false;
        }

        // Make sure victim's scene has loaded
        if (victim.getSceneLoadState() != SceneLoadState.LOADED) {
            return false;
        }

        // Kick
        victim.sendPacket(new PacketPlayerQuitFromMpNotify(QuitReason.KICK_BY_HOST));
        World world = player.getWorld().createSinglePlayerWorld(victim);
        world.addPlayer(victim);

        victim.sendPacket(new PacketPlayerEnterSceneNotify(victim, EnterType.ENTER_TYPE_SELF, EnterReason.TeamKick, victim.getScene().getId(), victim.getPosition()));
        return true;
    }
}
