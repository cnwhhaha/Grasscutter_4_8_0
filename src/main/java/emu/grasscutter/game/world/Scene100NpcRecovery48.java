package emu.grasscutter.game.world;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.binout.SceneNpcBornEntry;
import emu.grasscutter.scripts.ScriptLoader;
import emu.grasscutter.utils.FileUtils;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.luaj.vm2.LuaValue;

/** Client-owned NPC display recovery for scene 100's missing server groups in sandbox mode. */
public final class Scene100NpcRecovery48 {
    private Scene100NpcRecovery48() {}

    public static boolean allows(int sceneId, SceneNpcBornEntry entry) {
        if (sceneId != 100
                || GAME_OPTIONS.questing.enabled
                || entry == null
                || entry.getSuiteIdList() == null
                || entry.getSuiteIdList().size() != 1) return false;
        // A real group script always takes precedence, even when its group is not loaded yet.
        if (Files.exists(
                FileUtils.getScriptPath("Scene/100/scene100_group" + entry.getGroupId() + ".lua")))
            return false;
        var selector = Rules.SELECTOR;
        if (!selector.isfunction()) return false;
        var result =
                selector.call(
                        LuaValue.valueOf(entry.getId()),
                        LuaValue.valueOf(entry.getConfigId()),
                        LuaValue.valueOf(entry.getGroupId()));
        return result.isint()
                && result.toint() > 0
                && entry.getSuiteIdList().get(0) != null
                && result.toint() == entry.getSuiteIdList().get(0);
    }

    private static final class Rules {
        private static final LuaValue SELECTOR = load();

        private static LuaValue load() {
            try (var stream =
                    Scene100NpcRecovery48.class.getResourceAsStream("/proto48/scene100-npc-recovery.lua")) {
                if (stream == null || ScriptLoader.getEngine() == null) return LuaValue.NIL;
                var bindings = ScriptLoader.getEngine().createBindings();
                var script =
                        ScriptLoader.getEngine().compile(new InputStreamReader(stream, StandardCharsets.UTF_8));
                ScriptLoader.eval(script, bindings);
                var selector = bindings.get("GetClientNpcSuite");
                return selector instanceof LuaValue value ? value : LuaValue.NIL;
            } catch (Exception exception) {
                Grasscutter.getLogger().error("Could not load scene 100 NPC recovery rules", exception);
                return LuaValue.NIL;
            }
        }
    }
}
