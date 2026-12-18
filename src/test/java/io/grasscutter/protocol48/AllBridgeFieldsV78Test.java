package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.DescriptorProtos.*;
import com.google.protobuf.Descriptors.*;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.proto48.Protocol48;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/** Independent native and compiled-model descriptors supply nonzero and boundary wire vectors. */
class AllBridgeFieldsV78Test {
    private static class Bundle {
        List<com.google.gson.JsonObject> vectors;
    }

    private static Map<String, Descriptor> descriptors(String resource) throws Exception {
        FileDescriptorSet set;
        try (var stream = AllBridgeFieldsV78Test.class.getResourceAsStream(resource)) {
            set = FileDescriptorSet.parseFrom(stream);
        }
        var remaining = new java.util.ArrayList<>(set.getFileList());
        var files = new HashMap<String, FileDescriptor>();
        var messages = new HashMap<String, Descriptor>();
        while (!remaining.isEmpty()) {
            int size = remaining.size();
            var iterator = remaining.iterator();
            while (iterator.hasNext()) {
                var file = iterator.next();
                if (!files.keySet().containsAll(file.getDependencyList())) continue;
                var fd =
                        FileDescriptor.buildFrom(
                                file,
                                file.getDependencyList().stream().map(files::get).toArray(FileDescriptor[]::new));
                files.put(file.getName(), fd);
                fd.getMessageTypes().forEach(d -> index(d, messages));
                iterator.remove();
            }
            assertNotEquals(size, remaining.size(), "descriptor dependency closure");
        }
        return messages;
    }

    private static void index(Descriptor descriptor, Map<String, Descriptor> messages) {
        messages.put(descriptor.getFullName(), descriptor);
        descriptor.getNestedTypes().forEach(child -> index(child, messages));
    }

    @TestFactory
    Stream<DynamicTest> everyMappedFieldPreservesItsValueBothWays() throws Exception {
        Bundle bundle;
        try (var stream = getClass().getResourceAsStream("/protocol48/bridge-all-v78.json")) {
            assertNotNull(stream);
            bundle =
                    new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Bundle.class);
        }
        assertTrue(bundle.vectors.size() > 9000);
        var models = descriptors("/protocol48/all-model-v78.pb");
        var nativeMessages = descriptors("/protocol48/all-native-v78.pb");
        var mapping =
                new Gson()
                        .fromJson(
                                java.nio.file.Files.readString(
                                        java.nio.file.Path.of("src/main/resources/proto48/runtime.json")),
                                com.google.gson.JsonObject.class)
                        .getAsJsonObject("messages");
        return bundle.vectors.stream()
                .map(
                        row -> {
                            String name = row.get("message").getAsString();
                            int sourceTag = row.get("source_tag").getAsInt();
                            int nativeTag = row.get("native_tag").getAsInt();
                            int variant = row.get("variant").getAsInt();
                            byte[] source = Base64.getDecoder().decode(row.get("model").getAsString());
                            byte[] target = Base64.getDecoder().decode(row.get("native").getAsString());
                            var modelDescriptor = models.get(name);
                            var nativeDescriptor =
                                    nativeMessages.get(mapping.getAsJsonObject(name).get("raw").getAsString());
                            return DynamicTest.dynamicTest(
                                    name + ":" + sourceTag + "->" + nativeTag + "/" + variant,
                                    () -> {
                                        var encoded =
                                                DynamicMessage.parseFrom(
                                                        nativeDescriptor, Protocol48.outbound(name, source));
                                        var expected = DynamicMessage.parseFrom(nativeDescriptor, target);
                                        var nativeField = nativeDescriptor.findFieldByNumber(nativeTag);
                                        assertEquals(
                                                expected.getField(nativeField),
                                                encoded.getField(nativeField),
                                                "outbound native value");
                                        byte[] converted = Protocol48.inbound(name, target);
                                        if (row.has("synthetic") && row.get("synthetic").getAsBoolean()) {
                                            assertEquals(
                                                    UnknownFieldSet.parseFrom(source).getField(sourceTag),
                                                    UnknownFieldSet.parseFrom(converted).getField(sourceTag),
                                                    "private model field");
                                        } else {
                                            var decoded = DynamicMessage.parseFrom(modelDescriptor, converted);
                                            var sourceField = modelDescriptor.findFieldByNumber(sourceTag);
                                            assertEquals(
                                                    DynamicMessage.parseFrom(modelDescriptor, source).getField(sourceField),
                                                    decoded.getField(sourceField),
                                                    "inbound model value");
                                        }
                                    });
                        });
    }
}
