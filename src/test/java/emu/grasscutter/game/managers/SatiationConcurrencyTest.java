package emu.grasscutter.game.managers;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.avatar.AvatarStorage;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.server.game.GameSession;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class SatiationConcurrencyTest {
    private Player player;
    private SavedAvatar avatar;
    private SatiationManager satiation;
    private RecordingSession session;

    private static class SavedAvatar extends Avatar {
        @Override
        public void save() {}
    }

    private static class RecordingSession extends GameSession {
        final List<BasePacket> packets = new CopyOnWriteArrayList<>();

        RecordingSession() {
            super(null);
        }

        @Override
        public void send(BasePacket packet) {
            packets.add(packet);
        }
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(((Unsafe) field.get(null)).allocateInstance(type));
    }

    private void setPlayerField(String name, Object value) throws Exception {
        var field = Player.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(player, value);
    }

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        player = allocate(Player.class);
        avatar = new SavedAvatar();
        var storage = new AvatarStorage(player);
        storage.getAvatars().put(10000005, avatar);
        setPlayerField("avatars", storage);
        session = new RecordingSession();
        player.setSession(session);
        player.setWorld(allocate(World.class));
        satiation = new SatiationManager(player);
    }

    @Test
    void eatingWhilePlayerTickHoldsPlayerLockDoesNotDeadlock() throws Exception {
        var tickHoldingPlayer = new CountDownLatch(1);
        var continueTick = new CountDownLatch(1);
        var foodThread = new AtomicReference<Thread>();
        var executor =
                Executors.newFixedThreadPool(
                        2,
                        task -> {
                            var thread = new Thread(task, "satiation-regression");
                            thread.setDaemon(true);
                            return thread;
                        });
        try {
            var tick =
                    executor.submit(
                            () -> {
                                synchronized (player) { // Player.onTick owns this monitor in production.
                                    tickHoldingPlayer.countDown();
                                    assertTrue(continueTick.await(5, TimeUnit.SECONDS));
                                    satiation.reduceSatiation();
                                }
                                return null;
                            });
            assertTrue(tickHoldingPlayer.await(3, TimeUnit.SECONDS));
            var food =
                    executor.submit(
                            () -> {
                                foodThread.set(Thread.currentThread());
                                return satiation.addSatiation(avatar, 10, 108001);
                            });

            // Force the observed production interleaving before allowing the tick to continue.
            var bean = ManagementFactory.getThreadMXBean();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            boolean waitingForPlayer = false;
            while (System.nanoTime() < deadline) {
                var thread = foodThread.get();
                var info = thread == null ? null : bean.getThreadInfo(thread.getId());
                if (info != null
                        && info.getThreadState() == Thread.State.BLOCKED
                        && info.getLockInfo() != null
                        && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(player)) {
                    waitingForPlayer = true;
                    break;
                }
                Thread.sleep(5);
            }
            assertTrue(waitingForPlayer, "Food use should wait for the running player tick");
            continueTick.countDown();
            tick.get(3, TimeUnit.SECONDS);
            assertTrue(food.get(3, TimeUnit.SECONDS));
            assertEquals(1000, avatar.getSatiation());
            assertEquals(4, session.packets.size());
        } finally {
            continueTick.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void foodAndTickRetainSatiationAndPenaltyBehavior() {
        assertTrue(satiation.addSatiation(avatar, 10, 108001));
        satiation.reduceSatiation();
        assertEquals(970, avatar.getSatiation());

        avatar.setSatiationPenalty(3000);
        satiation.reduceSatiation();
        assertEquals(2900, avatar.getSatiationPenalty());
        assertEquals(970, avatar.getSatiation());

        satiation.removeSatiationDirectly(avatar, 2000);
        assertEquals(0, avatar.getSatiation());
        assertEquals(0, avatar.getSatiationPenalty());

        avatar.setSatiation(10000);
        assertFalse(satiation.addSatiation(avatar, 10, 108001));
        assertEquals(10000, avatar.getSatiation());
    }
}
