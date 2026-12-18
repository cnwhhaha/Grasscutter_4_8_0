package emu.grasscutter.scripts;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.scripts.data.SceneGroup;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.luaj.vm2.*;
import org.luaj.vm2.lib.jse.*;
import sun.misc.Unsafe;

class GroupTempValueTest {
    private ScriptLib lib;
    private SceneScriptManager manager;
    private final LuaTable options = new LuaTable();

    private static SceneScriptManager manager() throws Exception {
        // Avoid starting a scene loader or connecting a database in these runtime-state tests.
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var instance = (SceneScriptManager) ((Unsafe) field.get(null)).allocateInstance(SceneScriptManager.class);
        for (var name : new String[] {"groupTempVariables", "sceneGroups", "sceneGroupsInstances", "cachedSceneGroupsInstances"}) {
            var map = SceneScriptManager.class.getDeclaredField(name);
            map.setAccessible(true);
            map.set(instance, new ConcurrentHashMap<>());
        }
        return instance;
    }

    @BeforeEach void setup() throws Exception {
        manager = manager();
        lib = new ScriptLib();
        lib.setSceneScriptManager(manager);
        lib.setCurrentGroup(SceneGroup.of(101));
    }

    @Test void valuesRoundTripAndSupportPositiveAndNegativeChanges() {
        assertEquals(0, lib.GetGroupTempValue("turning_num", options));
        assertEquals(0, lib.SetGroupTempValue("turning_num", 4, options));
        assertEquals(0, lib.ChangeGroupTempValue("turning_num", -1, options));
        assertEquals(3, lib.GetGroupTempValue("turning_num", options));
        assertEquals(0, lib.ChangeGroupTempValue("ready_count", 1, options));
        assertEquals(1, lib.GetGroupTempValue("ready_count", options));
    }

    @Test void explicitGroupAndZeroGroupFollowLuaOptions() {
        lib.SetGroupTempValue("count", 7, options);
        var other = new LuaTable();
        other.set("group_id", 202);
        assertEquals(0, lib.GetGroupTempValue("count", other));
        lib.SetGroupTempValue("count", 9, other);
        lib.setCurrentGroup(SceneGroup.of(202));
        assertEquals(9, lib.GetGroupTempValue("count", options));
        other.set("group_id", 0);
        assertEquals(9, lib.GetGroupTempValue("count", other));
        lib.setCurrentGroup(SceneGroup.of(101));
        assertEquals(7, lib.GetGroupTempValue("count", options));
    }

    @Test void sameGroupInAnotherSceneHasIndependentState() throws Exception {
        lib.SetGroupTempValue("count", 7, options);
        lib.setSceneScriptManager(manager());
        assertEquals(0, lib.GetGroupTempValue("count", options));
        lib.SetGroupTempValue("count", 9, options);
        lib.setSceneScriptManager(manager);
        assertEquals(7, lib.GetGroupTempValue("count", options));
    }

    @Test void unloadingClearsOnlyThatGroupsTemporaryState() {
        lib.SetGroupTempValue("count", 7, options);
        var other = new LuaTable();
        other.set("group_id", 202);
        lib.SetGroupTempValue("count", 9, other);
        manager.unregisterGroup(SceneGroup.of(101));
        assertEquals(0, lib.GetGroupTempValue("count", options));
        assertEquals(9, lib.GetGroupTempValue("count", other));
    }

    @Test void missingContextReturnsFailureWithoutCreatingSharedGroupZeroState() {
        lib.removeCurrentGroup();
        assertEquals(-1, lib.SetGroupTempValue("count", 7, options));
        assertEquals(-1, lib.ChangeGroupTempValue("count", 1, options));
        assertEquals(0, lib.GetGroupTempValue("count", options));
        options.set("group_id", 202);
        assertEquals(0, lib.SetGroupTempValue("count", 9, options));
        lib.removeSceneScriptManager();
        assertEquals(-1, lib.SetGroupTempValue("count", 7, options));
    }

    @Test void concurrentAbilityReadyCallbacksDoNotLoseIncrements() throws Exception {
        var executor = Executors.newFixedThreadPool(4);
        try {
            var tasks = new java.util.ArrayList<Future<?>>();
            for (int i = 0; i < 4; i++) tasks.add(executor.submit(() -> {
                var worker = new ScriptLib();
                worker.setSceneScriptManager(manager);
                worker.setCurrentGroup(SceneGroup.of(101));
                for (int j = 0; j < 1000; j++) worker.ChangeGroupTempValue("ready_count", 1, new LuaTable());
            }));
            for (var task : tasks) task.get(10, TimeUnit.SECONDS);
            assertEquals(4000, lib.GetGroupTempValue("ready_count", options));
        } finally { executor.shutdownNow(); }
    }

    @Test void constellationReadyLuaCanCallApiAndWaitForAllGadgets() {
        var globals = JsePlatform.standardGlobals();
        var context = CoerceJavaToLua.coerce(lib);
        globals.set("ScriptLib", context);
        // Reproduce the failing callback from Common/V2_8/ConstellationMachine.lua.
        globals.load("""
            connections = 0
            function SLC_Constellation_AbilityReady(context)
                ScriptLib.ChangeGroupTempValue(context, "ready_count", 1, {})
                local ready = ScriptLib.GetGroupTempValue(context, "ready_count", {})
                local total = ScriptLib.GetGroupTempValue(context, "total", {})
                if ready >= total then connections = connections + 1 end
                return 0
            end
            """).call();
        lib.SetGroupTempValue("total", 2, options);
        globals.get("SLC_Constellation_AbilityReady").call(context);
        assertEquals(1, lib.GetGroupTempValue("ready_count", options));
        assertEquals(0, globals.get("connections").toint());
        globals.get("SLC_Constellation_AbilityReady").call(context);
        assertEquals(2, lib.GetGroupTempValue("ready_count", options));
        assertEquals(1, globals.get("connections").toint());
    }
}
