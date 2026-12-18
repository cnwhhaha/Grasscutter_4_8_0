package emu.grasscutter.scripts;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.luaj.vm2.*;
import org.luaj.vm2.lib.VarArgFunction;
import org.luaj.vm2.lib.jse.CoerceJavaToLua;
import org.luaj.vm2.lib.jse.JsePlatform;

class TreeControllerTest {
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void hitDropsTheFirstAttachedFruitAndAnEmptyTreeIsSafe(int fruitCount) throws Exception {
        var globals = JsePlatform.standardGlobals();
        var fruits =
                CoerceJavaToLua.coerce(IntStream.rangeClosed(1, fruitCount).map(i -> 100 + i).toArray());
        var calls = new ArrayList<List<Integer>>();
        var lib = new LuaTable();
        lib.set(
                "GetGatherConfigIdList",
                new VarArgFunction() {
                    @Override
                    public Varargs invoke(Varargs args) {
                        return fruits;
                    }
                });
        lib.set(
                "SetGadgetStateByConfigId",
                new VarArgFunction() {
                    @Override
                    public Varargs invoke(Varargs args) {
                        calls.add(List.of(args.arg(2).checkint(), args.arg(3).checkint()));
                        return LuaValue.ZERO;
                    }
                });
        globals.set("ScriptLib", lib);
        var states = new LuaTable();
        states.set("GatherDrop", 1);
        globals.set("GadgetState", states);
        globals.load(Files.readString(Path.of("resources/Scripts/Gadget/tree.lua"))).call();
        globals
                .get("OnBeHurt")
                .invoke(new LuaValue[] {LuaValue.NIL, LuaValue.valueOf(7), LuaValue.ZERO, LuaValue.TRUE});
        assertEquals(fruitCount == 0 ? List.of() : List.of(List.of(101, 1)), calls);
    }
}
