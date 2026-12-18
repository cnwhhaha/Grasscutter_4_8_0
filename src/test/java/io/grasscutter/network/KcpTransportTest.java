package io.grasscutter.network;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import kcp.highway.Kcp;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class KcpTransportTest {
    @ParameterizedTest
    @ValueSource(ints = {800, 4096})
    void sendsGameFramesWithChecksumsAndReassemblesThem(int size) {
        long conversation = 0x123456789abcdef0L;
        List<ByteBuf> datagrams = new ArrayList<>();
        List<ByteBuf> received = new ArrayList<>();
        var sender = new Kcp(conversation, (data, ignored) -> datagrams.add(data));
        var receiver = new Kcp(conversation, (data, ignored) -> data.release());
        sender.nodelay(true, 20, 2, true);
        // Exercise both a token-sized response and multiple KCP fragments.
        byte[] bytes = new byte[size];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) (i * 31);
        var payload = Unpooled.wrappedBuffer(bytes);
        try {
            assertEquals(0, sender.send(payload));
            long now = System.currentTimeMillis();
            assertDoesNotThrow(() -> sender.flush(false, now));
            assertFalse(datagrams.isEmpty(), "Queued responses must actually reach UDP output");
            for (ByteBuf datagram : datagrams) {
                assertEquals(conversation, datagram.getLong(0));
                assertEquals(81, datagram.getUnsignedByte(8));
                assertNotEquals(0, datagram.getIntLE(28), "Data segment must include its XXH3 checksum");
                assertEquals(0, receiver.input(datagram, true, now));
            }
            assertEquals(size, receiver.peekSize());
            var merged = receiver.mergeRecv();
            assertNotNull(merged);
            received.add(merged);
            byte[] restored = new byte[merged.readableBytes()];
            merged.readBytes(restored);
            assertArrayEquals(bytes, restored);
        } finally {
            payload.release();
            datagrams.forEach(ByteBuf::release);
            received.forEach(ByteBuf::release);
            sender.release();
            receiver.release();
        }
    }
}
