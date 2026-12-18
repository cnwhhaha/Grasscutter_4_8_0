import emu.grasscutter.scripts.*;
import emu.grasscutter.scripts.data.SceneBlock;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import org.luaj.vm2.*;

public class AuditScenes {
    public static void main(String[] args) throws Exception {
        ScriptLoader.init();
        var root=Path.of("resources/Scripts");var report=new JsonObject();var scenes=new JsonArray();
        var missingBlocks=new TreeSet<String>();var missingGroups=new TreeSet<String>();
        var missingRequires=new TreeSet<String>();var errors=new JsonArray();var referenced=new TreeSet<String>();
        var recovered=new TreeSet<String>();
        int blocks=0,groups=0;
        try(var directories=Files.list(root.resolve("Scene"))) {
            for(var dir:directories.filter(Files::isDirectory).sorted().toList()) {
                var sceneId=dir.getFileName().toString();if(!sceneId.matches("[0-9]+"))continue;
                var main=dir.resolve("scene"+sceneId+".lua");if(!Files.exists(main))continue;
                var row=new JsonObject();row.addProperty("scene",Integer.parseInt(sceneId));
                var b=ScriptLoader.getEngine().createBindings();int nb=0,ng=0,mb=0,mg=0,nr=0;
                try {
                    var compiled=ScriptLoader.getEngine().compile(Files.newBufferedReader(main));
                    ScriptLoader.eval(compiled,b);var ids=(LuaValue)b.get("blocks");
                    if(ids!=null)for(int i=1;i<=ids.length();i++) {
                        var block=dir.resolve("scene"+sceneId+"_block"+ids.get(i).toint()+".lua");nb++;blocks++;
                        if(!Files.exists(block)){missingBlocks.add(root.relativize(block).toString().replace('\\','/'));mb++;continue;}
                        var bb=ScriptLoader.getEngine().createBindings();
                        ScriptLoader.eval(ScriptLoader.getEngine().compile(Files.newBufferedReader(block)),bb);
                        var list=(LuaValue)bb.get("groups");
                        if(list!=null)for(int j=1;j<=list.length();j++) {
                            var gid=list.get(j).get("id").toint();var group=dir.resolve("scene"+sceneId+"_group"+gid+".lua");ng++;groups++;
                            var relative=root.relativize(group).toString().replace('\\','/');referenced.add(relative);
                            if(!Files.exists(group)){missingGroups.add(relative);mg++;}
                        }
                        var runtimeBlock=new SceneBlock();runtimeBlock.id=ids.get(i).toint();
                        runtimeBlock.load(Integer.parseInt(sceneId),ScriptLoader.getEngine().createBindings());
                        for(var id:runtimeBlock.groups.keySet()) {
                            var relative="Scene/"+sceneId+"/scene"+sceneId+"_group"+id+".lua";
                            if(!referenced.contains(relative) && recovered.add(relative))nr++;
                        }
                    }
                } catch(Exception e){var error=new JsonObject();error.addProperty("scene",sceneId);error.addProperty("error",e.toString());errors.add(error);}
                row.addProperty("blocks",nb);row.addProperty("groups",ng);row.addProperty("missing_blocks",mb);row.addProperty("missing_groups",mg);row.addProperty("runtime_reconnected_groups",nr);scenes.add(row);
            }
        }
        var orphans=new JsonArray();var req=Pattern.compile("(?m)^\\s*require\\s*\\(?\\s*[\"']([^\"']+)[\"']");
        try(var files=Files.walk(root)) {
            for(var file:files.filter(p->p.toString().endsWith(".lua")).toList()) {
                var relative=root.relativize(file).toString().replace('\\','/');
                if(relative.startsWith("Scene/") && relative.contains("_group") && !referenced.contains(relative))orphans.add(relative);
                if(!relative.startsWith("Scene/") && !relative.startsWith("Common/") && !relative.startsWith("Gadget/"))continue;
                var matcher=req.matcher(Files.readString(file));
                while(matcher.find())if(!Files.exists(root.resolve("Common").resolve(matcher.group(1)+".lua")))missingRequires.add("Common/"+matcher.group(1)+".lua");
            }
        }
        var gson=new GsonBuilder().setPrettyPrinting().create();report.addProperty("scene_count",scenes.size());report.addProperty("referenced_blocks",blocks);report.addProperty("referenced_groups",groups);
        report.add("scenes",scenes);report.add("missing_blocks",gson.toJsonTree(missingBlocks));report.add("missing_groups",gson.toJsonTree(missingGroups));report.add("missing_common_dependencies",gson.toJsonTree(missingRequires));report.add("orphan_group_scripts",orphans);report.add("metadata_errors",errors);
        report.add("runtime_reconnected_group_scripts",gson.toJsonTree(recovered));
        report.addProperty("runtime_reconnected_groups",recovered.size());
        report.addProperty("runtime_group_references",groups+recovered.size());
        report.addProperty("remaining_unlinked_group_scripts",orphans.size()-recovered.size());
        report.addProperty("full_scene_recovery_complete",false);
        report.addProperty("note","Original Lua references are counted separately from the v76 runtime manifest. Reconnected static definitions do not restore original gameplay triggers or missing blocks.");
        Files.writeString(Path.of(args[0]),gson.toJson(report));
        System.out.printf("Scenes %d, blocks %d, group references %d, missing blocks %d, missing groups %d, missing common %d, orphan groups %d, errors %d%n",scenes.size(),blocks,groups,missingBlocks.size(),missingGroups.size(),missingRequires.size(),orphans.size(),errors.size());
        System.out.printf("Runtime reconnected groups %d, remaining unlinked groups %d%n",recovered.size(),orphans.size()-recovered.size());
    }
}
