package io.grasscutter.network;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.CodedOutputStream;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.config.Configuration;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.PacketHeadOuterClass.PacketHead;
import emu.grasscutter.net.proto.PingRspOuterClass.PingRsp;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerPingReq;
import emu.grasscutter.utils.Crypto;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.util.*;
import org.junit.jupiter.api.*;
import sun.misc.Unsafe;

/** Exercises the actual receive, dispatch and reply path without opening a server or database. */
class GameSessionReceiveTest {
    private static final Unsafe MEMORY;
    static {
        try {
            var field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            MEMORY = (Unsafe) field.get(null);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }

    private GameSession session;
    private byte[] key;
    private final List<byte[]> replies = new ArrayList<>();
    private boolean previousEncryption;

    private static void set(Object target, Class<?> owner, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @BeforeEach void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        previousEncryption = Configuration.GAME_INFO.useXorEncryption;
        Configuration.GAME_INFO.useXorEncryption = true;
        var handler = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerPingReq.class);
        var server = (GameServer) MEMORY.allocateInstance(GameServer.class);
        set(server, GameServer.class, "packetHandler", handler);
        session = new GameSession(server);
        key = new byte[4096];
        for (int i = 0; i < key.length; i++) key[i] = (byte) (i * 73 + i / 7 + 19);
        set(session, GameSession.class, "encryptKey", key);
        session.onConnected(new GameSessionManager.KcpTunnel() {
            @Override public InetSocketAddress getAddress() { return new InetSocketAddress("127.0.0.1", 12345); }
            @Override public void writeData(byte[] data) { replies.add(data.clone()); }
            @Override public void close() {}
            @Override public int getSrtt() { return 0; }
        });
        session.setUseSecretKey(true);
        session.setState(GameSession.SessionState.ACTIVE);
    }

    @AfterEach void restore() { Configuration.GAME_INFO.useXorEncryption = previousEncryption; }

    private byte[] heartbeat(int sequence) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = CodedOutputStream.newInstance(bytes);
        out.writeUInt32(8, 1795186000 + sequence); // Independent 4.8 PingReq client_time field.
        out.flush();
        var frame = new BasePacket(1922);
        frame.setHeader(PacketHead.newBuilder().setClientSequenceId(sequence).build().toByteArray());
        frame.setData(bytes.toByteArray());
        return frame.build();
    }

    private byte[] encrypted(byte[] bytes) {
        byte[] copy = bytes.clone();
        Crypto.xor(copy, key);
        return copy;
    }

    private static byte[] join(byte[]... arrays) throws Exception {
        var out = new ByteArrayOutputStream();
        for (byte[] bytes : arrays) out.write(bytes);
        return out.toByteArray();
    }

    private void expectReplies(int... sequences) throws Exception {
        assertEquals(sequences.length, replies.size(), "Each heartbeat in the batch must receive a reply");
        for (int i = 0; i < sequences.length; i++) {
            byte[] bytes = replies.get(i).clone();
            if (Configuration.GAME_INFO.useXorEncryption) Crypto.xor(bytes, key);
            var frame = Unpooled.wrappedBuffer(bytes);
            try {
                assertEquals(0x4567, frame.readUnsignedShort());
                assertEquals(26637, frame.readUnsignedShort());
                int headerLength = frame.readUnsignedShort(), payloadLength = frame.readInt();
                byte[] header = new byte[headerLength], payload = new byte[payloadLength];
                frame.readBytes(header); frame.readBytes(payload);
                assertEquals(sequences[i], PacketHead.parseFrom(header).getClientSequenceId());
                assertEquals(1795186000 + sequences[i],
                        PingRsp.parseFrom(Protocol48.inbound("PingRsp", payload)).getClientTime());
                assertEquals(0x89ab, frame.readUnsignedShort());
                assertEquals(0, frame.readableBytes());
            } finally { frame.release(); }
        }
    }

    @Test void singleEncryptedHeartbeatReceivesMatchingReply() throws Exception {
        session.handleReceive(encrypted(heartbeat(10)));
        expectReplies(10);
    }

    @Test void wholeBatchEncryptionRemainsCompatible() throws Exception {
        session.handleReceive(encrypted(join(heartbeat(10), heartbeat(200), heartbeat(30000))));
        expectReplies(10, 200, 30000);
    }

    @Test void plaintextBatchWorksWhenEncryptionIsDisabled() throws Exception {
        Configuration.GAME_INFO.useXorEncryption = false;
        session.handleReceive(join(heartbeat(10), heartbeat(200)));
        expectReplies(10, 200);
    }

    @Test void invalidTailDoesNotDispatchOrScanForAnotherFrame() throws Exception {
        byte[] bad = heartbeat(200);
        bad[bad.length - 1] ^= 1;
        session.handleReceive(encrypted(join(heartbeat(10), bad, heartbeat(30000))));
        expectReplies(10);
    }

    @Test void truncatedFrameDoesNotDispatch() throws Exception {
        byte[] frame = heartbeat(10);
        session.handleReceive(encrypted(Arrays.copyOf(frame, frame.length - 3)));
        expectReplies();
    }

    @Test void invalidLengthDoesNotDispatch() throws Exception {
        byte[] frame = heartbeat(10);
        Arrays.fill(frame, 6, 10, (byte) 0x7f);
        session.handleReceive(encrypted(frame));
        expectReplies();
    }

    @Test void heartbeatBurstIsFullyHandled() throws Exception {
        long start = System.nanoTime();
        int[] sequences = new int[64];
        for (int i = 0; i < sequences.length; i++) {
            sequences[i] = 100 + i;
            session.handleReceive(encrypted(heartbeat(sequences[i])));
        }
        long elapsed = System.nanoTime() - start;
        expectReplies(sequences);
        System.out.println("64 heartbeat requests and replies: " + elapsed / 1_000_000.0 + " ms");
    }
}
