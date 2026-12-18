package io.grasscutter.protocol48;

import com.google.protobuf.*;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.RegionInfoOuterClass.RegionInfo;
import emu.grasscutter.net.proto48.LoginMessages;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LoginMessagesTest {
    private static final Descriptors.FileDescriptor ORIGINAL;

    static {
        try (var input = LoginMessagesTest.class.getResourceAsStream("/protocol48/login-4.8.pb")) {
            ORIGINAL = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorProto.parseFrom(input), new Descriptors.FileDescriptor[0]);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static DynamicMessage.Builder message(String name) {
        return DynamicMessage.newBuilder(ORIGINAL.findMessageTypeByName(name));
    }

    private static void field(DynamicMessage.Builder message, String name, Object value) {
        message.setField(message.getDescriptorForType().findFieldByName(name), value);
    }

    private static Object field(DynamicMessage message, String name) {
        return message.getField(message.getDescriptorForType().findFieldByName(name));
    }

    @Test
    void parsesOriginalClientRequestIncludingTheRsaKeyId() throws Exception {
        var client = message("CLJNMLBEIHN");
        field(client, "AHINOGHJOIA", "10001");
        field(client, "NDBFGKEMPAD", "test-combo-token");
        field(client, "FBIIKDCEJGF", 2);
        field(client, "KMBCOJHHCLK", 1); // Channel ID is not the RSA key ID.
        field(client, "BJOELLABHCO", "test-client-random-key");
        field(client, "GPPLFIKODNB", 3);
        var request = LoginMessages.readTokenRequest(client.build().toByteArray());
        assertEquals("10001", request.accountUid());
        assertEquals("test-combo-token", request.accountToken());
        assertEquals(2, request.keyId());
        assertEquals("test-client-random-key", request.clientRandKey());
        assertEquals(3, request.platformType());
    }

    @Test
    void clientDecodesSuccessAndRsaExchangeFields() throws Exception {
        var descriptor = ORIGINAL.findMessageTypeByName("IELLIPNEHJG");
        var reply = DynamicMessage.parseFrom(descriptor, LoginMessages.tokenResponse(
                10001, "7", "test-login-token", 2, Long.MIN_VALUE, "encrypted-seed", "signature", 0, ""));
        assertEquals(10001, field(reply, "OIBBBIDLFKI"));
        assertEquals("7", field(reply, "AHINOGHJOIA"));
        assertEquals("test-login-token", field(reply, "FBKNBLOALLO"));
        assertEquals(2, field(reply, "FBIIKDCEJGF"));
        assertEquals("encrypted-seed", field(reply, "JKBNPAOCODO"));
        assertEquals("signature", field(reply, "FPOMFDOPCGA"));
        assertEquals(0, field(reply, "LGKLKHKAJNF"));
        assertTrue(reply.getUnknownFields().asMap().isEmpty());
    }

    @Test
    void sendsSeedForClientsWithoutAnRsaExchange() throws Exception {
        var reply = DynamicMessage.parseFrom(ORIGINAL.findMessageTypeByName("IELLIPNEHJG"),
                LoginMessages.tokenResponse(10001, "7", "token", 0, Long.MIN_VALUE,
                        null, null, 0, ""));
        assertEquals(Long.MIN_VALUE, field(reply, "CDINFLPPNNG"));
        assertEquals("", field(reply, "FPOMFDOPCGA"));
        assertEquals("", field(reply, "JKBNPAOCODO"));
    }

    @Test
    void reportsAuthenticationErrorsUsingTheClientRetcodeField() throws Exception {
        var reply = DynamicMessage.parseFrom(ORIGINAL.findMessageTypeByName("IELLIPNEHJG"),
                LoginMessages.tokenResponse(10001, "7", "", 0, 0, null, null,
                        21, "FORBID_CHEATING_PLUGINS"));
        assertEquals(21, field(reply, "LGKLKHKAJNF"));
        assertEquals("FORBID_CHEATING_PLUGINS", field(reply, "CKMCMEKKPGH"));
    }

    @Test
    void loginUsesTheTokenReturnedByTheTokenResponse() throws Exception {
        var client = message("NNNDIABJAHK");
        field(client, "FBKNBLOALLO", "test-login-token");
        assertEquals("test-login-token", LoginMessages.readLoginToken(client.build().toByteArray()));
        assertEquals("", LoginMessages.readLoginToken(new byte[0]));
        var reply = DynamicMessage.parseFrom(ORIGINAL.findMessageTypeByName("OHMIGHGDCFA"),
                LoginMessages.loginResponse(RegionInfo.getDefaultInstance()));
        assertEquals("hk4e_global", field(reply, "KMJBGJGPDBK"));
        assertEquals(0, field(reply, "LGKLKHKAJNF"));
        assertTrue(reply.getUnknownFields().asMap().isEmpty());
    }

    @Test
    void rejectsTruncatedClientPayload() {
        assertThrows(InvalidProtocolBufferException.class,
                () -> LoginMessages.readTokenRequest(new byte[] {0x4a, 0x7f, 0x31}));
    }

    @Test
    void loginOpcodesMatchClientCmdIds() {
        assertEquals(4210, PacketOpcodes.GetPlayerTokenReq);
        assertEquals(6796, PacketOpcodes.GetPlayerTokenRsp);
        assertEquals(9286, PacketOpcodes.PlayerLoginReq);
        assertEquals(27522, PacketOpcodes.PlayerLoginRsp);
    }
}
