package io.grasscutter.network;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.game.GameSessionManager;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

/** Disconnects use real session lifecycle methods without a database or listening server. */
class GameSessionCloseTest {
    @BeforeAll
    static void initializeConfig() {
        assertNotNull(Grasscutter.getConfig());
    }

    private static class LogoutPlayer extends Player {
        int logouts;
        boolean failLogout;

        @Override
        public void onLogout() {
            logouts++;
            if (failLogout) throw new IllegalStateException("test logout failure");
        }
    }

    private static LogoutPlayer attachPlayer(GameSession session) throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var player = (LogoutPlayer) ((Unsafe) field.get(null)).allocateInstance(LogoutPlayer.class);
        session.setPlayer(player);
        return player;
    }

    private static class Tunnel implements GameSessionManager.KcpTunnel {
        final GameSession session;
        int closes;
        int logoutsAtClose;
        LogoutPlayer player;

        Tunnel(GameSession session) {
            this.session = session;
            session.onConnected(this);
        }

        @Override
        public InetSocketAddress getAddress() {
            return new InetSocketAddress("127.0.0.1", 12345);
        }

        @Override
        public void writeData(byte[] bytes) {}

        @Override
        public int getSrtt() {
            return 0;
        }

        @Override
        public void close() {
            closes++;
            if (player != null) logoutsAtClose = player.logouts;
            session.handleClose(); // Transport can immediately acknowledge a server close.
        }
    }

    @Test
    void closeWithoutTunnelIsSafe() {
        var session = new GameSession(null);
        assertDoesNotThrow(session::close);
        assertEquals(GameSession.SessionState.INACTIVE, session.getState());
        assertNull(session.getAddress());
    }

    @Test
    void closeAfterRemoteDisconnectIsSafe() {
        var session = new GameSession(null);
        var tunnel = new Tunnel(session);
        session.handleClose();
        assertDoesNotThrow(session::close);
        assertEquals(0, tunnel.closes);
    }

    @Test
    void repeatedRemoteCallbacksOnlySaveOnce() throws Exception {
        var session = new GameSession(null);
        new Tunnel(session);
        var player = attachPlayer(session);
        session.handleClose();
        assertDoesNotThrow(session::handleClose);
        assertEquals(1, player.logouts);
        assertEquals(GameSession.SessionState.INACTIVE, session.getState());
        assertNull(session.getAddress());
    }

    @Test
    void serverCloseSavesBeforeTransportCallbackAndOnlyOnce() throws Exception {
        var session = new GameSession(null);
        var tunnel = new Tunnel(session);
        tunnel.player = attachPlayer(session);
        session.close();
        session.close();
        session.handleClose();
        assertEquals(1, tunnel.closes);
        assertEquals(
                1, tunnel.logoutsAtClose, "Old player must be saved before the new login loads it");
        assertEquals(1, tunnel.player.logouts);
        assertNull(session.getAddress());
    }

    @Test
    void disconnectedPlayerCanBeCleanedUpWithoutTunnel() throws Exception {
        var session = new GameSession(null);
        var player = attachPlayer(session);
        assertDoesNotThrow(session::close);
        session.close();
        assertEquals(1, player.logouts);
    }

    @Test
    void logoutFailureStillReleasesTransport() throws Exception {
        var session = new GameSession(null);
        var tunnel = new Tunnel(session);
        var player = attachPlayer(session);
        player.failLogout = true;
        assertThrows(IllegalStateException.class, session::close);
        assertNull(session.getAddress());
        assertEquals(GameSession.SessionState.INACTIVE, session.getState());
        assertEquals(1, tunnel.closes);
        assertDoesNotThrow(session::handleClose);
        assertEquals(1, player.logouts);
    }
}
