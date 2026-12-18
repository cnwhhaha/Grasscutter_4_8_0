package io.grasscutter.protocol48;

import emu.grasscutter.game.world.Scene;
import emu.grasscutter.game.world.World;
import emu.grasscutter.game.props.EntityIdType;
import emu.grasscutter.game.props.SceneType;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.managers.blossom.BlossomManager;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.server.scheduler.ServerTaskScheduler;
import it.unimi.dsi.fastutil.ints.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;
import static org.junit.jupiter.api.Assertions.*;

class WorldTickConcurrencyTest {
    private static final Unsafe MEMORY;
    static {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe)field.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static void set(World world, String name, Object value) throws Exception {
        var field = World.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(world, value);
    }

    public static class LoadingScene extends Scene {
        World owner;
        CountDownLatch entered;
        CountDownLatch logoutLockedWorld;
        LoadingScene() { super(null, null); }
        @Override public int getPlayerCount() { return 1; }
        @Override public void onTick() {
            entered.countDown();
            try {
                if (!logoutLockedWorld.await(2, TimeUnit.SECONDS)) throw new AssertionError("Logout did not start");
                owner.getNextEntityId(EntityIdType.MONSTER);
            } catch (InterruptedException exception) {
                throw new AssertionError(exception);
            }
        }
    }

    public static class EmptyTickScene extends Scene {
        int finished;
        EmptyTickScene() { super(null, null); }
        @Override public SceneType getSceneType() { return SceneType.SCENE_WORLD; }
        @Override public int getSceneTimeSeconds() { return 0; }
        @Override public void checkSpawns() {}
        @Override public void checkNpcGroup() {}
        @Override public void finishLoading() { finished++; }
        @Override protected void checkPlayerRespawn() {}
    }

    public static class NoRegions extends SceneScriptManager {
        NoRegions() { super(null); }
        @Override public void checkRegions() {}
    }

    @Test void lastPlayerLeavingDuringSceneTickDoesNotAbortTheTick() throws Exception {
        var scene = (EmptyTickScene) MEMORY.allocateInstance(EmptyTickScene.class);
        var players = new CopyOnWriteArrayList<Player>();
        var player = (Player) MEMORY.allocateInstance(Player.class);
        players.add(player);
        var scheduler = new ServerTaskScheduler();
        // The world observed a nonempty scene; a task removes its last player during this tick.
        scheduler.scheduleTask(players::clear);
        var fields = Map.of(
                "players", players,
                "scheduler", scheduler,
                "scriptManager", MEMORY.allocateInstance(NoRegions.class),
                "entities", Map.of(),
                "blossomManager", new BlossomManager(scene),
                "tickCount", 1);
        for (var entry : fields.entrySet()) {
            var field = Scene.class.getDeclaredField(entry.getKey());
            field.setAccessible(true);
            field.set(scene, entry.getValue());
        }
        assertDoesNotThrow(scene::onTick);
        assertTrue(players.isEmpty());
        assertEquals(1, scene.finished, "Scene loading callbacks must still complete");
    }

    @Test void reconnectCanReadSceneWhileTickAllocatesEntityIds() throws Exception {
        // Avoid opening sockets, loading resources or connecting to a real database.
        var world = (World)MEMORY.allocateInstance(World.class);
        var scene = (LoadingScene)MEMORY.allocateInstance(LoadingScene.class);
        scene.owner = world;
        scene.entered = new CountDownLatch(1);
        scene.logoutLockedWorld = new CountDownLatch(1);
        Int2ObjectMap<Scene> scenes = Int2ObjectMaps.synchronize(new Int2ObjectOpenHashMap<>());
        scenes.put(3, scene);
        set(world, "scenes", scenes);
        set(world, "players", Collections.singletonList(null));
        set(world, "tickCount", 1);
        var executor = Executors.newFixedThreadPool(2, task -> {
            var thread = new Thread(task, "world-lock-regression");
            thread.setDaemon(true);
            return thread;
        });
        try {
            var tick = executor.submit(world::onTick);
            assertTrue(scene.entered.await(2, TimeUnit.SECONDS));
            var logout = executor.submit(() -> {
                synchronized (world) {
                    scene.logoutLockedWorld.countDown();
                    assertSame(scene, world.getSceneById(3));
                }
            });
            logout.get(3, TimeUnit.SECONDS);
            assertFalse(tick.get(3, TimeUnit.SECONDS));
        } finally {
            scene.logoutLockedWorld.countDown();
            executor.shutdownNow();
        }
    }
}
