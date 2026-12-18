package io.grasscutter.protocol48;

import com.google.protobuf.*;
import java.util.*;
import sun.misc.Unsafe;

/** Load independently archived 4.8 descriptors instead of decoding with the implementation. */
final class NativeProtocolFixture {
    private static final Unsafe MEMORY;
    private static final Map<String, Descriptors.FileDescriptor> FILES = new HashMap<>();
    static {
        try {
            var field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception e) { throw new ExceptionInInitializerError(e); }
    }
    static <T> T allocate(Class<T> type) throws Exception { return type.cast(MEMORY.allocateInstance(type)); }
    static void set(Object target, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    static Descriptors.FileDescriptor schema(String file) throws Exception {
        if (!FILES.containsKey(file)) try (var stream = NativeProtocolFixture.class.getResourceAsStream("/protocol48/" + file)) {
            FILES.put(file, Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(stream),
                    new Descriptors.FileDescriptor[0]));
        }
        return FILES.get(file);
    }
    static DynamicMessage.Builder message(String file, String name, int... values) throws Exception {
        var builder = DynamicMessage.newBuilder(schema(file).findMessageTypeByName(name));
        for (int i = 0; i < values.length; i += 2) {
            var field = builder.getDescriptorForType().findFieldByNumber(values[i]);
            Object value = switch (field.getType()) {
                case BOOL -> values[i + 1] != 0;
                case ENUM -> field.getEnumType().findValueByNumber(values[i + 1]);
                default -> values[i + 1];
            };
            builder.setField(field, value);
        }
        return builder;
    }
    static DynamicMessage parse(String file, String name, byte[] bytes) throws Exception {
        return DynamicMessage.parseFrom(schema(file).findMessageTypeByName(name), bytes);
    }
    static Object field(Message message, int tag) { return message.getField(message.getDescriptorForType().findFieldByNumber(tag)); }
}
