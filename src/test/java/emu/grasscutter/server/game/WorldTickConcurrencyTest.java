package emu.grasscutter.server.game;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.world.World;
import emu.grasscutter.server.scheduler.ServerTaskScheduler;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class WorldTickConcurrencyTest {
    public static class PausedWorld extends World {
        CountDownLatch entered;
        CountDownLatch release;
        boolean remove;
        int ticks;

        PausedWorld() {
            super(null);
        }

        @Override
        public boolean onTick() {
            ticks++;
            if (entered != null) entered.countDown();
            if (release != null) {
                try {
                    if (!release.await(10, TimeUnit.SECONDS))
                        throw new AssertionError("Tick was not released");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
            }
            return remove;
        }
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(((Unsafe) field.get(null)).allocateInstance(type));
    }

    private static void set(Object object, String name, Object value) throws Exception {
        var field = GameServer.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    @Test
    void slowFirstSceneTickDoesNotBlockLoginWorldRegistration() throws Exception {
        // Initialize logging/configuration before measuring the paused tick.
        assertNotNull(Grasscutter.getConfig());
        var server = allocate(GameServer.class);
        set(server, "worlds", Collections.synchronizedSet(new HashSet<World>()));
        set(server, "players", new ConcurrentHashMap<>());
        set(server, "scheduler", new ServerTaskScheduler());
        var coldWorld = allocate(PausedWorld.class);
        coldWorld.entered = new CountDownLatch(1);
        coldWorld.release = new CountDownLatch(1);
        coldWorld.remove = true;
        var loginWorld = allocate(PausedWorld.class);
        server.registerWorld(coldWorld);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var tick = executor.submit(server::onTick);
            assertTrue(coldWorld.entered.await(3, TimeUnit.SECONDS));
            // Mirrors HomeWorld's superclass constructor during Player.onLogin.
            var registration = executor.submit(() -> server.registerWorld(loginWorld));
            registration.get(2, TimeUnit.SECONDS);
            assertEquals(0, loginWorld.ticks, "A newly registered world starts on the next tick");
            coldWorld.release.countDown();
            tick.get(3, TimeUnit.SECONDS);
            assertEquals(Set.of(loginWorld), server.getWorlds());
            server.onTick();
            assertEquals(1, loginWorld.ticks);
        } finally {
            coldWorld.release.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(3, TimeUnit.SECONDS));
        }
    }
}
