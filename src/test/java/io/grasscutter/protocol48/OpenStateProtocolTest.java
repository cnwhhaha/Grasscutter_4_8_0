package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.command.commands.UnlockAllCommand;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.OpenStateData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.player.PlayerProgress;
import emu.grasscutter.game.player.PlayerProgressManager;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketOpenStateChangeNotify;
import emu.grasscutter.server.packet.send.PacketOpenStateUpdateNotify;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class OpenStateProtocolTest {
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Unsafe MEMORY;
    private List<OpenStateData> originalStates;
    private Set<Integer> originalDefaults;
    private boolean originalResinUsage;

    static {
        try (var input =
                OpenStateProtocolTest.class.getResourceAsStream("/protocol48/openstate-4.8.pb")) {
            // Original client descriptors, extracted independently of the runtime conversion rules.
            NATIVE =
                    Descriptors.FileDescriptor.buildFrom(
                            DescriptorProtos.FileDescriptorProto.parseFrom(input),
                            new Descriptors.FileDescriptor[0]);
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    @BeforeEach
    void prepareStates() {
        assertNotNull(emu.grasscutter.Grasscutter.getConfig());
        originalResinUsage = GAME_OPTIONS.resinOptions.resinUsage;
        originalStates = new ArrayList<>(GameData.getOpenStateList());
        originalDefaults = new HashSet<>(PlayerProgressManager.DEFAULT_OPEN_STATES);
        GameData.getOpenStateList().clear();
        for (int id : new int[] {1, 31, 45, 48, 99, 1404}) {
            new Gson().fromJson("{\"id\":" + id + "}", OpenStateData.class).onLoad();
        }
        PlayerProgressManager.DEFAULT_OPEN_STATES.clear();
        PlayerProgressManager.DEFAULT_OPEN_STATES.add(1);
        GAME_OPTIONS.resinOptions.resinUsage = true;
    }

    @AfterEach
    void restoreStates() {
        GAME_OPTIONS.resinOptions.resinUsage = originalResinUsage;
        GameData.getOpenStateList().clear();
        GameData.getOpenStateList().addAll(originalStates);
        PlayerProgressManager.DEFAULT_OPEN_STATES.clear();
        PlayerProgressManager.DEFAULT_OPEN_STATES.addAll(originalDefaults);
    }

    // Override persistence and delivery so command tests never touch the real database or sessions.
    public static class TestPlayer extends Player {
        @Override
        public int getLevel() {
            return 1;
        }

        Map<Integer, Integer> states;
        Map<Integer, Integer> saved;
        List<BasePacket> packets;
        PlayerProgressManager progress;
        PlayerProgress progressData;
        int saves;

        @Override
        public Map<Integer, Integer> getOpenStates() {
            return states;
        }

        @Override
        public PlayerProgressManager getProgressManager() {
            return progress;
        }

        @Override
        public PlayerProgress getPlayerProgress() {
            return progressData;
        }

        @Override
        public Map<Integer, Set<Integer>> getSceneTags() { return Map.of(); }

        @Override
        public String getNickname() {
            return "unlockall-test";
        }

        @Override
        public void save() {
            saved = new HashMap<>(states);
            saves++;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            assertEquals(states, saved, "Persist the state before reporting success to the client");
            packets.add(packet);
        }
    }

    private static TestPlayer player(Map<Integer, Integer> saved) throws Exception {
        var player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.states = new HashMap<>(saved);
        player.packets = new ArrayList<>();
        player.progressData = new PlayerProgress();
        player.setUnlockedScenePoints(new HashMap<>());
        player.setUnlockedSceneAreas(new HashMap<>());
        player.progress = new PlayerProgressManager(player);
        return player;
    }

    private static Map<Integer, Integer> decode(BasePacket packet, int opcode, String raw)
            throws Exception {
        var converted = Protocol48.outbound(packet);
        assertNotNull(converted, "The game session must not discard the open-state notification");
        assertEquals(opcode, converted.getOpcode());
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), converted.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        var states = new HashMap<Integer, Integer>();
        var map = message.getDescriptorForType().findFieldByNumber(11);
        for (var entry : (List<?>) message.getField(map)) {
            var value = (Message) entry;
            assertTrue(value.getUnknownFields().asMap().isEmpty());
            states.put(
                    (Integer) value.getField(value.getDescriptorForType().findFieldByNumber(1)),
                    (Integer) value.getField(value.getDescriptorForType().findFieldByNumber(2)));
        }
        return states;
    }

    private static Map<Integer, Integer> change(BasePacket packet) throws Exception {
        return decode(packet, 27422, "DDBAKABBLOI");
    }

    private static Map<Integer, Integer> snapshot(Player player) throws Exception {
        return decode(new PacketOpenStateUpdateNotify(player), 7645, "DFLJNLJIFEM");
    }

    @Test
    void singleStateChangeUsesTheClientCommandAndMapLayout() throws Exception {
        assertEquals(Map.of(31, 1), change(new PacketOpenStateChangeNotify(31, 1)));
    }

    @Test
    void mapChangePreservesClosedStatesAndFullUint32Values() throws Exception {
        var states = Map.of(1, 1, 31, 0, 1404, 7, -1, -1);
        assertEquals(states, change(new PacketOpenStateChangeNotify(states)));
    }

    @Test
    void emptyChangeRemainsAValidClientNotification() throws Exception {
        assertTrue(change(new PacketOpenStateChangeNotify(Map.of())).isEmpty());
    }

    @Test
    void loginSnapshotPreservesSavedClosuresAndUsesDefaultsOnlyWhenAbsent() throws Exception {
        var player = player(Map.of(31, 1, 99, 0));
        assertEquals(Map.of(1, 1, 31, 1, 99, 0), snapshot(player));
        player.states.put(1, 0);
        assertEquals(Map.of(1, 0, 31, 1, 99, 0), snapshot(player));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void commandAndReloginRespectTheConfiguredResinVisibility(boolean resin) throws Exception {
        GAME_OPTIONS.resinOptions.resinUsage = resin;
        var player = player(Map.of());
        new UnlockAllCommand().execute(null, player, List.of());
        var live = change(player.packets.get(0));
        assertEquals(resin ? 1 : 0, live.get(45));
        assertEquals(live, snapshot(player(player.saved)));
    }

    @Test
    void commandUnlocksPersistsAndNotifiesWithoutEnablingTheRegionRestriction() throws Exception {
        var player = player(Map.of(31, 0, 99, 7, 48, 0, 9999, 1));
        new UnlockAllCommand().execute(null, player, List.of());
        assertEquals(1, player.saves);
        assertEquals(Map.of(1, 1, 31, 1, 45, 1, 48, 0, 99, 7, 1404, 1, 9999, 1), player.saved);
        assertEquals(
                1, player.packets.stream().filter(PacketOpenStateChangeNotify.class::isInstance).count());
        assertEquals(Map.of(1, 1, 31, 1, 45, 1, 99, 7, 1404, 1), change(player.packets.get(0)));
        var relogin = snapshot(player(player.saved));
        assertEquals(1, relogin.get(31));
        assertEquals(0, relogin.get(48));
        assertEquals(7, relogin.get(99));
    }

    @Test
    void repeatedCommandResendsThePreviouslyUnlockedStates() throws Exception {
        var player = player(Map.of());
        var command = new UnlockAllCommand();
        command.execute(null, player, List.of());
        var original = new HashMap<>(player.saved);
        command.execute(null, player, List.of());
        assertEquals(original, player.saved);
        assertEquals(2, player.saves);
        var changes =
                player.packets.stream().filter(PacketOpenStateChangeNotify.class::isInstance).toList();
        assertEquals(2, changes.size());
        var first = change(changes.get(0));
        assertFalse(first.isEmpty());
        assertFalse(first.containsKey(48));
        assertEquals(first, change(changes.get(1)));
    }

    @Test
    void accountSavedByTheOldCommandRecoversBothOnLoginAndOnRetry() throws Exception {
        var saved = Map.of(1, 1, 31, 1, 45, 1, 99, 1, 1404, 1);
        var player = player(saved);
        assertEquals(saved, snapshot(player));
        new UnlockAllCommand().execute(null, player, List.of());
        assertEquals(saved, change(player.packets.get(0)));
        assertEquals(saved, player.saved);
    }
}
