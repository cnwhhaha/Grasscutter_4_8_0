import com.google.gson.GsonBuilder;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.Descriptors.FileDescriptor;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameServerPacketHandler;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;

/** Exports the real compiled handler registry and Java descriptors, without starting a server. */
class AuditRuntime {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Output directory required");
        Path output = Path.of(args[0]);
        Files.createDirectories(output);
        Objects.requireNonNull(Grasscutter.getConfig());
        var handler = new GameServerPacketHandler(PacketHandler.class);
        var registryField = GameServerPacketHandler.class.getDeclaredField("handlers");
        registryField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Integer, PacketHandler> registry = (Map<Integer, PacketHandler>) registryField.get(handler);
        var rows = new ArrayList<Map<String, Object>>();
        var names = new TreeSet<String>();
        for (var cls : Grasscutter.reflector.getSubTypesOf(PacketHandler.class)) {
            var annotation = cls.getAnnotation(Opcodes.class);
            if (annotation == null) continue;
            String name = cls.getSimpleName().substring("Handler".length());
            if (name.isEmpty()) continue; // Handler.java is the source template, not a game command.
            names.add(name);
            int opcode = Protocol48.opcode(name);
            var row = new LinkedHashMap<String, Object>();
            row.put("name", name);
            row.put("class", cls.getName());
            row.put("disabled", annotation.disabled());
            row.put("annotation_opcode", annotation.value());
            row.put("wire_opcode", opcode);
            row.put("registered", registry.containsKey(opcode) && registry.get(opcode).getClass() == cls);
            rows.add(row);
        }
        rows.sort(Comparator.comparing(r -> r.get("name").toString()));
        for (var field : PacketOpcodes.class.getFields()) if (field.getType() == int.class) names.add(field.getName());
        var descriptors = FileDescriptorSet.newBuilder();
        var seen = new HashSet<String>();
        var source = Path.of(Protocol48.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        try (var jar = new JarFile(source.toFile())) {
            for (var entry : Collections.list(jar.entries())) {
                String name = entry.getName();
                if (!name.startsWith("emu/grasscutter/net/proto/") || !name.endsWith("OuterClass.class")) continue;
                Class<?> cls = Class.forName(name.substring(0, name.length() - 6).replace('/', '.'));
                var fd = (FileDescriptor) cls.getMethod("getDescriptor").invoke(null);
                if (seen.add(fd.getName())) descriptors.addFile(fd.toProto());
            }
        }
        var opcodes = new TreeMap<String, Integer>();
        for (String name : names) opcodes.put(name, Protocol48.opcode(name));
        var report = new LinkedHashMap<String, Object>();
        report.put("artifact", source.toString());
        try (var stream = Files.newInputStream(source)) {
            var hash = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            for (int count; (count = stream.read(buffer)) > 0;) hash.update(buffer, 0, count);
            report.put("artifact_sha256", java.util.HexFormat.of().formatHex(hash.digest()));
        }
        report.put("handlers", rows);
        report.put("opcodes", opcodes);
        report.put("registered_handlers", registry.size());
        Files.writeString(output.resolve("registry.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
        Files.write(output.resolve("model.pb"), descriptors.build().toByteArray());
        System.out.println("Exported " + rows.size() + " handlers, " + registry.size() + " registered, " + seen.size() + " Java descriptors");
    }
}
