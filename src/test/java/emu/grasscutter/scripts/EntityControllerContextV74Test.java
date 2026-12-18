package emu.grasscutter.scripts;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.props.ElementType;
import emu.grasscutter.game.world.*;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.scripts.data.controller.EntityController;
import io.netty.util.concurrent.FastThreadLocal;
import java.util.*;
import java.util.concurrent.*;
import javax.script.SimpleBindings;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.luaj.vm2.*;
import org.luaj.vm2.lib.VarArgFunction;
import org.luaj.vm2.lib.jse.JsePlatform;
import sun.misc.Unsafe;

class EntityControllerContextV74Test {
    public static class TestScene extends Scene {
        TestManager manager;
        TestGadget gadget;
        boolean killed;

        TestScene() {
            super(null, null);
        }

        @Override
        public SceneScriptManager getScriptManager() {
            return manager;
        }

        @Override
        public GameEntity getEntityByConfigId(int config, int group) {
            return gadget.getConfigId() == config && gadget.getGroupId() == group ? gadget : null;
        }

        @Override
        public void killEntity(GameEntity entity, int attacker) {
            assertSame(gadget, entity);
            killed = true;
        }
    }

    public static class TestManager extends SceneScriptManager {
        TestScene scene;
        SceneGroup group;

        TestManager() {
            super(null);
        }

        @Override
        public Scene getScene() {
            return scene;
        }

        @Override
        public SceneGroup getGroupById(int id) {
            return group != null && group.id == id ? group : null;
        }

        @Override
        public SceneGroupInstance getGroupInstanceById(int id) {
            return null;
        }
    }

    public static class TestGadget extends EntityGadget {
        TestScene scene;
        boolean enabled;

        TestGadget() {
            super(null, 0, null, null);
        }

        @Override
        public Scene getScene() {
            return scene;
        }

        @Override
        public int getEntityTypeId() {
            return 70510012;
        }

        @Override
        public Position getPosition() {
            return new Position();
        }

        @Override
        public void setInteractEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        @Override
        public String toString() {
            return "TestGadget(" + getGroupId() + ")";
        }
    }

    ScriptLib lib;
    TestGadget gadget;

    private static <T> T allocate(Class<T> type) throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(((Unsafe) field.get(null)).allocateInstance(type));
    }

    private static TestGadget gadget(int group) throws Exception {
        var entity = allocate(TestGadget.class);
        entity.setGroupId(group);
        entity.setConfigId(12);
        entity.scene = allocate(TestScene.class);
        entity.scene.gadget = entity;
        entity.scene.manager = allocate(TestManager.class);
        entity.scene.manager.scene = entity.scene;
        entity.scene.manager.group = SceneGroup.of(group);
        return entity;
    }

    private Object local(String name) throws Exception {
        var field = ScriptLib.class.getDeclaredField(name);
        field.setAccessible(true);
        return ((FastThreadLocal<?>) field.get(lib)).getIfExists();
    }

    private EntityController controller(String name, LuaValue function) {
        var bindings = new SimpleBindings();
        bindings.put(name, function);
        return new EntityController(null, bindings);
    }

    private EntityController lua(String source, String name) {
        var globals = JsePlatform.standardGlobals();
        globals.set("ScriptLib", ScriptLoader.getScriptLibLua());
        globals.load(source).call();
        return controller(name, globals.get(name));
    }

    private void assertContext(TestGadget expected) throws Exception {
        assertSame(expected, lib.getCurrentEntity().orElseThrow());
        assertSame(expected.scene.manager, lib.getSceneScriptManager());
        assertSame(expected.scene.manager.group, lib.getCurrentGroup().orElseThrow());
        assertNull(local("callParams"));
    }

    private void assertClean() throws Exception {
        for (var name : List.of("sceneScriptManager", "currentGroup", "currentEntity", "callParams"))
            assertNull(local(name), name);
    }

    @BeforeEach
    void setup() throws Exception {
        if (ScriptLoader.getEngine() == null) ScriptLoader.init();
        lib = ScriptLoader.getScriptLib();
        gadget = gadget(133001080);
        clear();
    }

    @AfterEach
    void clear() throws Exception {
        if (lib == null) return;
        for (var name : List.of("sceneScriptManager", "currentGroup", "currentEntity", "callParams")) {
            var field = ScriptLib.class.getDeclaredField(name);
            field.setAccessible(true);
            ((FastThreadLocal<?>) field.get(lib)).remove();
        }
    }

    @Test
    void elementRockCanDisableAndEnableInteractionOnAnAbilityWorker() throws Exception {
        // The same ScriptLib calls as Gadget/ElementRock.lua line 9 in the production log.
        var controller =
                lua(
                        String.join(
                                "\n",
                                "function OnClientExecuteReq(context, param1, param2, param3)",
                                "    local config = ScriptLib.GetContextGadgetConfigId(context)",
                                "    local group = ScriptLib.GetContextGroupId(context)",
                                "    return ScriptLib.SetGadgetEnableInteract(context, group, config, param1 == 1) + 1",
                                "end"),
                        "OnClientExecuteReq");
        var executor = Executors.newSingleThreadExecutor();
        try {
            executor
                    .submit(
                            () -> {
                                assertEquals(1, controller.onClientExecuteRequest(gadget, 0, 0, 0));
                                assertFalse(gadget.enabled);
                                assertEquals(1, controller.onClientExecuteRequest(gadget, 1, 0, 0));
                                assertTrue(gadget.enabled);
                                assertClean();
                                return null;
                            })
                    .get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void waterHitCanRemoveThePlantInItsOwnGroup() {
        var controller =
                lua(
                        String.join(
                                "\n",
                                "function OnBeHurt(context, element_type, strike_type, is_host)",
                                "    if element_type == 2 then",
                                "        return ScriptLib.KillEntityByConfigId(context, {",
                                "            config_id = ScriptLib.GetContextGadgetConfigId(context) })",
                                "    end",
                                "end"),
                        "OnBeHurt");
        controller.onBeHurt(gadget, ElementType.Water, true);
        assertTrue(gadget.scene.killed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OnClientExecuteReq", "OnBeHurt", "OnDie", "OnTimer"})
    void allCallbackEntrypointsBindAndClearContext(String name) throws Exception {
        var controller =
                controller(
                        name,
                        new VarArgFunction() {
                            @Override
                            public Varargs invoke(Varargs args) {
                                try {
                                    assertContext(gadget);
                                } catch (Exception e) {
                                    throw new AssertionError(e);
                                }
                                assertSame(ScriptLoader.getScriptLibLua(), args.arg1());
                                return LuaValue.ONE;
                            }
                        });
        switch (name) {
            case "OnBeHurt" -> controller.onBeHurt(gadget, ElementType.Fire, true);
            case "OnDie" -> controller.onDie(gadget, ElementType.Fire);
            case "OnTimer" -> controller.onTimer(gadget, 123);
            default -> assertEquals(1, controller.onClientExecuteRequest(gadget, 1, 2, 3));
        }
        assertClean();
    }

    @Test
    void nestedCallbackRestoresOuterSceneGroupEntityAndTriggerParameters() throws Exception {
        var inner = gadget(202);
        var outerParams = new ScriptArgs(99, 1);
        lib.setSceneScriptManager(gadget.scene.manager);
        lib.setCurrentGroup(gadget.scene.manager.group);
        lib.setCurrentEntity(gadget);
        lib.setCurrentCallParams(outerParams);
        var callback =
                controller(
                        "OnClientExecuteReq",
                        new VarArgFunction() {
                            @Override
                            public Varargs invoke(Varargs args) {
                                try {
                                    assertContext(inner);
                                } catch (Exception e) {
                                    throw new AssertionError(e);
                                }
                                return LuaValue.ONE;
                            }
                        });
        assertEquals(1, callback.onClientExecuteRequest(inner, 0, 0, 0));
        assertSame(gadget.scene.manager, lib.getSceneScriptManager());
        assertSame(gadget.scene.manager.group, lib.getCurrentGroup().orElseThrow());
        assertSame(gadget, lib.getCurrentEntity().orElseThrow());
        assertSame(outerParams, local("callParams"));
    }

    @Test
    void luaFailureDoesNotLeakEntityOrSceneToTheNextCallback() throws Exception {
        var failing =
                lua(
                        "function OnClientExecuteReq(context) error('expected regression failure') end",
                        "OnClientExecuteReq");
        assertEquals(0, failing.onClientExecuteRequest(gadget, 0, 0, 0));
        assertClean();
    }

    @Test
    void javaFailureAlsoRestoresContext() throws Exception {
        var failing =
                controller(
                        "OnClientExecuteReq",
                        new VarArgFunction() {
                            @Override
                            public Varargs invoke(Varargs args) {
                                throw new IllegalStateException("test");
                            }
                        });
        assertThrows(
                IllegalStateException.class, () -> failing.onClientExecuteRequest(gadget, 0, 0, 0));
        assertClean();
    }

    @Test
    void missingCallbackDoesNotChangeAnExistingContext() throws Exception {
        lib.setCurrentEntity(gadget);
        new EntityController(null, new SimpleBindings()).onTimer(gadget, 0);
        assertSame(gadget, lib.getCurrentEntity().orElseThrow());
        assertNull(local("sceneScriptManager"));
    }
}
