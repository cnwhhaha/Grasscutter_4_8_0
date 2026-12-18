package emu.grasscutter.game.friends;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.proto.DealAddFriendResultTypeOuterClass.DealAddFriendResultType;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.util.List;

public class FriendsList extends BasePlayerManager {
    // Cross-player friendship operations touch two lists. A shared reentrant lock prevents
    // reciprocal requests from each holding one player's monitor while waiting for the other.
    private static final Object FRIENDS_OPERATION_LOCK = new Object();

    private final Int2ObjectMap<Friendship> friends;
    private final Int2ObjectMap<Friendship> pendingFriends;

    private volatile boolean loaded = false;

    public FriendsList(Player player) {
        super(player);
        this.friends = new Int2ObjectOpenHashMap<Friendship>();
        this.pendingFriends = new Int2ObjectOpenHashMap<Friendship>();
    }

    public boolean hasLoaded() {
        return loaded;
    }

    public Int2ObjectMap<Friendship> getFriends() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return friends;
        }
    }

    public Int2ObjectMap<Friendship> getPendingFriends() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.pendingFriends;
        }
    }

    public boolean isFriendsWith(int uid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.getFriends().containsKey(uid);
        }
    }

    private Friendship getFriendshipById(int id) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            Friendship friendship = this.getFriends().get(id);
            if (friendship == null) {
                friendship = this.getPendingFriendById(id);
            }
            return friendship;
        }
    }

    private Friendship getFriendById(int id) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.getFriends().get(id);
        }
    }

    private Friendship getPendingFriendById(int id) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.getPendingFriends().get(id);
        }
    }

    public void addFriend(Friendship friendship) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            getFriends().put(friendship.getFriendId(), friendship);
        }
    }

    public void addPendingFriend(Friendship friendship) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            getPendingFriends().put(friendship.getFriendId(), friendship);
        }
    }

    public void handleFriendRequest(int targetUid, DealAddFriendResultType result) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            // Check if player has sent friend request
            Friendship myFriendship = this.getPendingFriendById(targetUid);
            if (myFriendship == null) {
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(
                                        targetUid, result, Retcode.RET_PLAYER_NOT_ASK_FRIEND_VALUE));
                return;
            }

            // Make sure asker cant do anything
            if (myFriendship.getAskerId() == this.getPlayer().getUid()) {
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(
                                        targetUid, result, Retcode.RET_PLAYER_NOT_ASK_FRIEND_VALUE));
                return;
            }

            Player target = getPlayer().getServer().getPlayerByUid(targetUid, true);
            if (target == null) {
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(targetUid, result, Retcode.RET_PLAYER_NOT_EXIST_VALUE));
                return; // Should never happen
            }

            // Get target's friendship
            Friendship theirFriendship = null;
            if (target.isOnline()) {
                target.getFriendsList().loadFromDatabase();
                theirFriendship = target.getFriendsList().getPendingFriendById(this.getPlayer().getUid());
            } else {
                theirFriendship = getReverseFriendship(myFriendship);
            }

            if (theirFriendship == null) {
                // They dont have us on their friends list anymore, rip
                this.getPendingFriends().remove(targetUid);
                myFriendship.delete();
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(
                                        targetUid, result, Retcode.RET_PLAYER_NOT_ASK_FRIEND_VALUE));
                return;
            }

            // Handle
            if (result == DealAddFriendResultType.DEAL_ADD_FRIEND_RESULT_TYPE_ACCEPT) { // Request accepted
                myFriendship.setIsFriend(true);
                theirFriendship.setIsFriend(true);

                this.getPendingFriends().remove(targetUid);
                this.addFriend(myFriendship);

                if (target.isOnline()) {
                    target.getFriendsList().getPendingFriends().remove(this.getPlayer().getUid());
                    target.getFriendsList().addFriend(theirFriendship);
                }

                myFriendship.save();
                theirFriendship.save();
            } else { // Request declined
                // Delete from my pending friends
                this.getPendingFriends().remove(targetUid);
                myFriendship.delete();
                // Delete from target uid
                if (target.isOnline()) {
                    target.getFriendsList().getPendingFriends().remove(this.getPlayer().getUid());
                }
                theirFriendship.delete();
            }

            // Packet
            this.getPlayer().sendPacket(new PacketDealAddFriendRsp(targetUid, result));
            getPlayer().sendPacket(new PacketGetPlayerFriendListRsp(getPlayer()));
            getPlayer().sendPacket(new PacketGetPlayerAskFriendListRsp(getPlayer()));
            if (target.isOnline()) {
                target.sendPacket(new PacketGetPlayerFriendListRsp(target));
            }
        }
    }

    public void deleteFriend(int targetUid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            Friendship myFriendship = this.getFriendById(targetUid);
            if (myFriendship == null) {
                return;
            }

            this.getFriends().remove(targetUid);
            myFriendship.delete();

            Friendship theirFriendship = null;
            Player friend = myFriendship.getFriendProfile().getPlayer();
            if (friend != null) {
                // Friend online
                theirFriendship = friend.getFriendsList().getFriendById(this.getPlayer().getUid());
                if (theirFriendship != null) {
                    friend.getFriendsList().getFriends().remove(theirFriendship.getFriendId());
                    theirFriendship.delete();
                    friend.sendPacket(new PacketDeleteFriendNotify(theirFriendship.getFriendId()));
                }
            } else {
                // Friend offline
                theirFriendship = DatabaseHelper.getReverseFriendship(myFriendship);
                if (theirFriendship != null) {
                    theirFriendship.delete();
                }
            }

            // Packet
            this.getPlayer().sendPacket(new PacketDeleteFriendRsp(targetUid));
        }
    }

    public void sendFriendRequest(int targetUid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            Player target = getPlayer().getServer().getPlayerByUid(targetUid, true);
            Grasscutter.getLogger().info(
                    "[Social48] FRIEND uid={} target={} exists={} online={} pending={} friends={}",
                    getPlayer().getUid(), targetUid, target != null, target != null && target.isOnline(),
                    getPendingFriends().containsKey(targetUid), isFriendsWith(targetUid));

            if (target == null || target == this.getPlayer()) {
                getPlayer()
                        .sendPacket(
                                new PacketAskAddFriendRsp(
                                        targetUid,
                                        target == null
                                                ? Retcode.RET_PLAYER_NOT_EXIST_VALUE
                                                : Retcode.RET_CANNOT_ADD_SELF_FRIEND_VALUE));
                return;
            }

            // Check if friend already exists
            if (this.getPendingFriends().containsKey(targetUid)
                    || this.getFriends().containsKey(targetUid)) {
                getPlayer()
                        .sendPacket(
                                new PacketAskAddFriendRsp(
                                        targetUid,
                                        isFriendsWith(targetUid)
                                                ? Retcode.RET_PLAYER_ALREADY_IS_FRIEND_VALUE
                                                : Retcode.RET_ALREADY_SENT_ADD_REQUEST_VALUE));
                return;
            }

            if (target.isOnline()) target.getFriendsList().loadFromDatabase();

            // Create friendships
            Friendship myFriendship = createFriendship(getPlayer(), target, getPlayer());
            Friendship theirFriendship = createFriendship(target, getPlayer(), getPlayer());

            // Add pending lists
            this.addPendingFriend(myFriendship);

            if (target.isOnline()) {
                target.getFriendsList().addPendingFriend(theirFriendship);
                target.sendPacket(new PacketAskAddFriendNotify(theirFriendship));
            }

            // Save
            myFriendship.save();
            theirFriendship.save();

            // Packets
            this.getPlayer().sendPacket(new PacketAskAddFriendRsp(targetUid));
        }
    }

    protected Friendship createFriendship(Player owner, Player friend, Player asker) {
        return new Friendship(owner, friend, asker);
    }

    protected Friendship getReverseFriendship(Friendship friendship) {
        return DatabaseHelper.getReverseFriendship(friendship);
    }

    /** Gets total amount of potential friends */
    public int getFullFriendCount() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.getPendingFriends().size() + this.getFriends().size();
        }
    }

    public void loadFromDatabase() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            if (this.hasLoaded()) {
                return;
            }

            // Get friendships from the db
            List<Friendship> friendships = getStoredFriendships();
            friendships.forEach(this::loadFriendFromDatabase);

            // Set loaded flag
            this.loaded = true;
        }
    }

    public List<Friendship> getFriendsSnapshot() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return List.copyOf(friends.values());
        }
    }

    public List<Friendship> getPendingFriendsSnapshot() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return List.copyOf(pendingFriends.values());
        }
    }

    protected List<Friendship> getStoredFriendships() {
        return DatabaseHelper.getFriends(player);
    }

    private void loadFriendFromDatabase(Friendship friendship) {
        // Set friendship owner
        friendship.setOwner(getPlayer());

        // Check if friend is online
        Player friend =
                getPlayer().getSession().getServer().getPlayerByUid(friendship.getFriendProfile().getUid());
        if (friend != null) {
            // Set friend to online mode
            friendship.setFriendProfile(friend);

            // Update our status on friend's client if theyre online
            if (friend.getFriendsList().hasLoaded()) {
                Friendship theirFriendship =
                        friend.getFriendsList().getFriendshipById(getPlayer().getUid());
                if (theirFriendship != null) {
                    // Update friend profile
                    theirFriendship.setFriendProfile(getPlayer());
                } else {
                    // They dont have us on their friends list anymore, rip
                    friendship.delete();
                    return;
                }
            }
        }

        // Finally, load to our friends list
        if (friendship.isFriend()) {
            getFriends().put(friendship.getFriendId(), friendship);
        } else {
            getPendingFriends().put(friendship.getFriendId(), friendship);
            // TODO - Hacky fix to force client to see a notification for a friendship
            if (friendship.getAskerId() != getPlayer().getUid()) {
                getPlayer().getSession().send(new PacketAskAddFriendNotify(friendship));
            }
        }
    }

    public void save() {
        // Update all our friends
        List<Friendship> friendships = DatabaseHelper.getReverseFriends(getPlayer());
        for (Friendship friend : friendships) {
            friend.setFriendProfile(this.getPlayer());
            friend.save();
        }
    }
}
