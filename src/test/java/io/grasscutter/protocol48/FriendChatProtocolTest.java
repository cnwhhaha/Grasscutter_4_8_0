package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static emu.grasscutter.config.Configuration.GAME_INFO;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.*;
import emu.grasscutter.command.commands.HelpCommand;
import emu.grasscutter.game.Account;
import emu.grasscutter.game.chat.ChatSystem;
import emu.grasscutter.game.friends.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.FriendBriefOuterClass.FriendBrief;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class FriendChatProtocolTest {
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Unsafe MEMORY;
    static {
        try (var input = FriendChatProtocolTest.class.getResourceAsStream("/protocol48/friend-chat-4.8.pb")) {
            NATIVE = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    public static class BotPlayer extends Player {
        int uid;
        FriendsList friends;
        GameServer server;
        Account account;
        List<BasePacket> packets;
        @Override public int getUid() { return uid; }
        @Override public FriendsList getFriendsList() { return friends; }
        @Override public GameServer getServer() { return server; }
        @Override public Account getAccount() { return account; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
    }

    public static class BotSession extends GameSession {
        BotPlayer player;
        BotSession() { super(null); }
        @Override public Player getPlayer() { return player; }
        @Override public GameServer getServer() { return player.server; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { player.sendPacket(packet); }
    }

    public static class StoredFriend extends Friendship {
        private final int uid;
        StoredFriend(int uid) { this.uid = uid; }
        @Override public int getFriendId() { return uid; }
        @Override public FriendBrief toProto() {
            return FriendBrief.newBuilder().setUid(uid).setNickname("Existing friend").setIsGameSource(true).build();
        }
    }

    @Command(label = "botprotected", permission = "bot.test.protected", targetRequirement = Command.TargetRequirement.NONE)
    public static class ProtectedCommand implements CommandHandler {
        boolean invoked;
        @Override public void execute(Player sender, Player target, List<String> args) { invoked = true; }
    }

    private Field commandMapField;
    private Object previousCommands;
    private PermissionHandler previousPermissions;
    private String welcome;
    private int[] emotes;
    private CommandMap commands;
    private BotPlayer player;
    private BotSession session;
    private GameServerPacketHandler handler;

    @BeforeEach void setup() throws Exception {
        commandMapField = Grasscutter.class.getDeclaredField("commandMap");
        commandMapField.setAccessible(true);
        previousCommands = commandMapField.get(null);
        previousPermissions = Grasscutter.getPermissionHandler();
        commands = new CommandMap().registerCommand("help", new HelpCommand());
        commandMapField.set(null, commands);
        Grasscutter.setPermissionHandler(new DefaultPermissionHandler());
        welcome = GAME_INFO.joinOptions.welcomeMessage;
        emotes = GAME_INFO.joinOptions.welcomeEmotes;
        GAME_INFO.joinOptions.welcomeMessage = "Send /help to this command bot";
        GAME_INFO.joinOptions.welcomeEmotes = new int[0];

        // Allocate the model without opening sockets or loading the player database.
        var server = (GameServer) MEMORY.allocateInstance(GameServer.class);
        var playersField = GameServer.class.getDeclaredField("players");
        playersField.setAccessible(true);
        playersField.set(server, new java.util.concurrent.ConcurrentHashMap<Integer, Player>());
        server.setChatSystem(new ChatSystem(server));
        player = player(server, 3333);
        session = (BotSession) MEMORY.allocateInstance(BotSession.class);
        session.player = player;
        handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        var handlers = GameServerPacketHandler.class.getDeclaredField("handlers");
        handlers.setAccessible(true);
        handlers.set(handler, new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerPrivateChatReq.class);
        handler.registerPacketHandler(HandlerPullPrivateChatReq.class);
        handler.registerPacketHandler(HandlerPullRecentChatReq.class);
    }

    @AfterEach void restore() throws Exception {
        commandMapField.set(null, previousCommands);
        Grasscutter.setPermissionHandler(previousPermissions);
        GAME_INFO.joinOptions.welcomeMessage = welcome;
        GAME_INFO.joinOptions.welcomeEmotes = emotes;
    }

    private static BotPlayer player(GameServer server, int uid) throws Exception {
        var result = (BotPlayer) MEMORY.allocateInstance(BotPlayer.class);
        result.uid = uid;
        result.friends = new FriendsList(result) {
            @Override protected List<Friendship> getStoredFriendships() { return List.of(); }
        };
        result.server = server;
        result.account = new Account();
        result.account.setId(Integer.toString(uid));
        result.account.setUsername("bot-test-" + uid);
        result.account.setLocale(Locale.US);
        result.packets = new ArrayList<>();
        server.registerPlayer(result);
        return result;
    }

    private static Object field(Message message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private static DynamicMessage outbound(BasePacket packet, int opcode, String raw) throws Exception {
        var result = Protocol48.outbound(packet);
        assertNotNull(result, "Friend and chat packets must reach the 4.8 client");
        assertEquals(opcode, result.getOpcode());
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), result.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return message;
    }

    private void request(int opcode, String raw, Object... fields) throws Exception {
        var descriptor = NATIVE.findMessageTypeByName(raw);
        var message = DynamicMessage.newBuilder(descriptor);
        for (int i = 0; i < fields.length; i += 2)
            message.setField(descriptor.findFieldByNumber((Integer) fields[i]), fields[i + 1]);
        handler.handle(session, opcode, new byte[0], message.build().toByteArray());
    }

    @ParameterizedTest @ValueSource(ints = {3333, 4444})
    void allAccountsReceiveOneOnlineBotWithoutADatabaseFriendship(int uid) throws Exception {
        var owner = player(player.server, uid);
        for (int refresh = 0; refresh < 2; refresh++) {
            var reply = outbound(new PacketGetPlayerFriendListRsp(owner), 3022, "FBGIFADHFLK");
            var friends = (List<?>) field(reply, 11);
            assertEquals(1, friends.size());
            var bot = (Message) friends.get(0);
            assertEquals(99, field(bot, 1));
            assertEquals(GAME_INFO.serverAccount.nickName, field(bot, 2));
            assertEquals(GAME_INFO.serverAccount.signature, field(bot, 6));
            assertEquals(1, ((Descriptors.EnumValueDescriptor) field(bot, 7)).getNumber());
            assertEquals(true, field(bot, 25));
            assertEquals(GAME_INFO.serverAccount.avatarId, field((Message) field(bot, 24), 1));
        }
        assertTrue(owner.friends.getFriends().isEmpty());
    }

    @Test void existingFriendsRemainAndALegacyUid99EntryIsNotDuplicated() throws Exception {
        player.friends.addFriend(new StoredFriend(4567));
        player.friends.addFriend(new StoredFriend(99));
        var response = outbound(new PacketGetPlayerFriendListRsp(player), 3022, "FBGIFADHFLK");
        var friends = (List<?>) field(response, 11);
        assertEquals(List.of(99, 4567), friends.stream().map(f -> field((Message) f, 1)).toList());
    }

    @Test void friendListHandlerUsesTheSameDefaultBotSnapshot() throws Exception {
        new HandlerGetPlayerFriendListReq().handle(session, new byte[0], new byte[0]);
        assertEquals(1, ((List<?>) field(outbound(player.packets.get(0), 3022, "FBGIFADHFLK"), 11)).size());
    }

    @Test void privateHelpRunsTheRealCommandAndReturnsBotRepliesToTheSender() throws Exception {
        request(21068, "BPGAJPFMJDC", 7, 99, 3, "/help");
        assertTrue(player.packets.size() > 1);
        var sent = (Message) field(outbound(player.packets.get(0), 6371, "APBNMLOENLG"), 13);
        assertEquals(3333, field(sent, 15));
        assertEquals(99, field(sent, 9));
        assertEquals("/help", field(sent, 688));
        for (var packet : player.packets.subList(1, player.packets.size())) {
            var reply = (Message) field(outbound(packet, 6371, "APBNMLOENLG"), 13);
            assertEquals(99, field(reply, 15));
            assertEquals(3333, field(reply, 9));
            assertFalse(((String) field(reply, 688)).isEmpty());
        }
    }

    @Test void messagingTheBotDoesNotBypassCommandPermissions() throws Exception {
        var protectedCommand = new ProtectedCommand();
        commands.registerCommand("botprotected", protectedCommand);
        player.account.clearPermission();
        player.account.addPermission("-bot.test.protected");
        request(21068, "BPGAJPFMJDC", 7, 99, 3, "/botprotected");
        assertFalse(protectedCommand.invoked);
        assertEquals(2, player.packets.size());
        var reply = (Message) field(outbound(player.packets.get(1), 6371, "APBNMLOENLG"), 13);
        assertEquals(99, field(reply, 15));
        player.account.clearPermission();
        player.account.addPermission("bot.test.protected");
        request(21068, "BPGAJPFMJDC", 7, 99, 3, "!botprotected");
        assertTrue(protectedCommand.invoked);
    }

    @Test void emojiMessagesKeepTheBotAsRecipient() throws Exception {
        request(21068, "BPGAJPFMJDC", 7, 99, 6, 1);
        assertEquals(1, player.packets.size());
        var message = (Message) field(outbound(player.packets.get(0), 6371, "APBNMLOENLG"), 13);
        assertEquals(99, field(message, 9));
        assertEquals(1, field(message, 768));
    }

    @Test void openingBotChatReturnsBothCommandsAndTheirReplies() throws Exception {
        request(21068, "BPGAJPFMJDC", 7, 99, 3, "/help");
        int count = player.packets.size();
        player.packets.clear();
        request(3497, "BLPFELPEDGG", 2, 99, 11, 50, 13, 0);
        var response = outbound(player.packets.get(0), 6747, "BABANHJGCIJ");
        var messages = (List<?>) field(response, 6);
        assertEquals(count, messages.size());
        assertEquals(99, field((Message) messages.get(0), 9));
        assertEquals(3333, field((Message) messages.get(1), 9));
        assertEquals(0, field(response, 9));
    }

    @Test void recentChatsInitializeTheBotConversation() throws Exception {
        request(29472, "GLGOLEHEHMF", 6, 0, 11, 20);
        assertEquals(2, player.packets.size());
        var response = outbound(player.packets.get(1), 907, "IAAPNEMFJDM");
        var history = (List<?>) field(response, 11);
        assertEquals(1, history.size());
        assertEquals(99, field((Message) history.get(0), 15));
        assertEquals(3333, field((Message) history.get(0), 9));
    }

    @Test void noWelcomeMessageStillReturnsAnEmptyRecentChatList() throws Exception {
        GAME_INFO.joinOptions.welcomeMessage = "";
        request(29472, "GLGOLEHEHMF", 6, 0, 11, 20);
        assertEquals(1, player.packets.size());
        assertEquals(List.of(), field(outbound(player.packets.get(0), 907, "IAAPNEMFJDM"), 11));
    }

    @Test void logoutClearsOnlyThatPlayersConversation() throws Exception {
        player.server.getChatSystem().sendPrivateMessageFromServer(3333, "old reply");
        var other = player(player.server, 4444);
        player.server.getChatSystem().sendPrivateMessageFromServer(4444, "other reply");
        player.server.getChatSystem().clearHistoryOnLogout(player);
        player.packets.clear();
        player.server.getChatSystem().handlePullPrivateChatReq(player, 99);
        assertEquals(List.of(), field(outbound(player.packets.get(0), 6747, "BABANHJGCIJ"), 6));
        other.packets.clear();
        player.server.getChatSystem().handlePullPrivateChatReq(other, 99);
        assertEquals(1, ((List<?>) field(outbound(other.packets.get(0), 6747, "BABANHJGCIJ"), 6)).size());
    }
}
