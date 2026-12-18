package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.Descriptors;
import com.google.protobuf.DynamicMessage;
import emu.grasscutter.net.proto48.LoginMessages;
import java.nio.ByteBuffer;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import javax.crypto.Cipher;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Reproduces the native 4.8 client's field usage, beyond protobuf type compatibility. */
class TokenHandshakeTest {
    private static KeyPair serverKey;
    private static KeyPair clientKey;
    private static Descriptors.Descriptor responseDescriptor;

    @BeforeAll
    static void prepareIndependentClient() throws Exception {
        // Synthetic keys: the regression test must not need a real game's private keys or tokens.
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        serverKey = generator.generateKeyPair();
        clientKey = generator.generateKeyPair();
        try (var input = TokenHandshakeTest.class.getResourceAsStream("/protocol48/login-4.8.pb")) {
            responseDescriptor = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]).findMessageTypeByName("IELLIPNEHJG");
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE, Long.MAX_VALUE})
    void nativeClientDecryptsAndAuthenticatesTheSeed(long sessionSeed) throws Exception {
        long clientSeed = 0x0123456789abcdefL;
        byte[] seedBytes = ByteBuffer.allocate(Long.BYTES).putLong(sessionSeed ^ clientSeed).array();
        var cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, clientKey.getPublic());
        byte[] ciphertext = cipher.doFinal(seedBytes);
        var signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(serverKey.getPrivate());
        signer.update(seedBytes);
        byte[] signature = signer.sign();

        byte[] payload = LoginMessages.tokenResponse(
                10001, "7", "synthetic-token", 5, sessionSeed,
                Base64.getEncoder().encodeToString(ciphertext),
                Base64.getEncoder().encodeToString(signature), 0, "");
        var response = DynamicMessage.parseFrom(responseDescriptor, payload);

        // Native PCBGKACPOHP at 0x3B7FBE8 decodes offset 0x80 first, decrypts it with
        // the client private key, then verifies the result against offset 0x28.
        // IELLIPNEHJG's native parser maps tag 0x1FDA (1019) to 0x80 and 0x8AA (277) to 0x28.
        byte[] receivedCiphertext = decodedField(response, "JKBNPAOCODO");
        byte[] receivedSignature = decodedField(response, "FPOMFDOPCGA");
        cipher.init(Cipher.DECRYPT_MODE, clientKey.getPrivate());
        byte[] cleartext = cipher.doFinal(receivedCiphertext);
        assertArrayEquals(seedBytes, cleartext);
        assertEquals(sessionSeed, ByteBuffer.wrap(cleartext).getLong() ^ clientSeed);

        var verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(serverKey.getPublic());
        verifier.update(cleartext);
        assertTrue(verifier.verify(receivedSignature));
        verifier.update(receivedCiphertext);
        assertFalse(verifier.verify(receivedSignature), "The client authenticates the decrypted seed");
    }

    private static byte[] decodedField(DynamicMessage response, String originalName) {
        var field = responseDescriptor.findFieldByName(originalName);
        return Base64.getDecoder().decode((String) response.getField(field));
    }
}
