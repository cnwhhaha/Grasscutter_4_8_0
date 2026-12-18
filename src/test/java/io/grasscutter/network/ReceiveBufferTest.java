package io.grasscutter.network;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.utils.Utils;
import io.netty.buffer.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReceiveBufferTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void copiesOnlyReadableDataAndPreservesBufferIndices(boolean direct) {
        ByteBuf buffer = direct ? PooledByteBufAllocator.DEFAULT.directBuffer(2048)
                : PooledByteBufAllocator.DEFAULT.heapBuffer(2048);
        try {
            // Prefix and unused capacity can contain bytes from a previous pooled-buffer owner.
            buffer.writeBytes(new byte[] {99, 98, 97, 1, 2, 3, 4});
            buffer.setByte(100, 88);
            buffer.readerIndex(3);
            assertArrayEquals(new byte[] {1, 2, 3, 4}, Utils.byteBufToArray(buffer));
            assertEquals(3, buffer.readerIndex());
            assertEquals(7, buffer.writerIndex());
            assertEquals(1, buffer.refCnt());
        } finally { buffer.release(); }
    }

    @Test void excludesAllocatorPaddingAfterAReassembledKcpMessage() {
        var buffer = PooledByteBufAllocator.DEFAULT.directBuffer(2048);
        byte[] frame = new byte[1295];
        for (int i = 0; i < frame.length; i++) frame[i] = (byte) (i * 71);
        try {
            buffer.writeBytes(frame);
            assertTrue(buffer.capacity() > frame.length);
            assertArrayEquals(frame, Utils.byteBufToArray(buffer));
        } finally { buffer.release(); }
    }

    @Test void emptyReadableRegionDoesNotCopyOldData() {
        var buffer = Unpooled.buffer(128);
        try {
            buffer.writeInt(0x456789ab);
            buffer.readerIndex(buffer.writerIndex());
            assertArrayEquals(new byte[0], Utils.byteBufToArray(buffer));
        } finally { buffer.release(); }
    }
}
