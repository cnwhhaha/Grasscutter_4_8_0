package emu.grasscutter.server.http.dispatch;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.net.proto.QueryCurrRegionHttpRspOuterClass.QueryCurrRegionHttpRsp;
import emu.grasscutter.net.proto.RegionInfoOuterClass.RegionInfo;
import emu.grasscutter.net.proto.ResVersionConfigOuterClass.ResVersionConfig;
import emu.grasscutter.net.proto48.LoginMessages;
import emu.grasscutter.utils.Utils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class Hotfix48ConfigTest {
    @BeforeAll
    static void initializePaths() {
        // Initialize configuration before FileUtils; language loading also uses its cache paths.
        assertNotNull(Grasscutter.getConfig());
    }

    private static final QueryCurrRegionHttpRsp ORIGINAL = QueryCurrRegionHttpRsp.newBuilder()
            .setRegionInfo(RegionInfo.newBuilder().setGateserverIp("127.0.0.1").setGateserverPort(22102)
                    .setUnknownFields(UnknownFieldSet.newBuilder().mergeVarintField(99, 7).build()))
            .setClientSecretKey(ByteString.copyFromUtf8("fixture"))
            .build();

    @ParameterizedTest
    @CsvSource({
        "OSRELWin4.8.0, 3, 199629, 6228dfe23de942f90227545e840ef3eb",
        "CNRELWin4.8.0, 3, 199629, 6228dfe23de942f90227545e840ef3eb",
        "OSRELAndroid4.8.0_24603909_24822834, 2, 141164, 5a6dfaa88a73b7418d274e8ec631d12f",
        "CNRELAnd4.8.0, 2, 141164, 5a6dfaa88a73b7418d274e8ec631d12f",
        "OSRELiOS4.8.0, 1, 141776, 8dd8d49bc70c3848834dd581e26b1a8e",
        "OSRELPS44.8.0, 4, 46006, 099e555cff9b780d3e7d216f724c8c73",
        "OSRELPS54.8.0, 8, 60739, 5b37fa340b2eaa8f8e6df6814270561b"
    })
    void dispatchAndLoginShareRevisions(String version, int platform, int size, String digest) throws Exception {
        String response = Hotfix48Config.apply(Utils.base64Encode(ORIGINAL.toByteArray()), version);
        var result = QueryCurrRegionHttpRsp.parseFrom(Utils.base64Decode(response));
        var info = result.getRegionInfo();
        assertEquals(ORIGINAL.getClientSecretKey(), result.getClientSecretKey());
        assertEquals(ORIGINAL.getRegionInfo().getUnknownFields(), info.getUnknownFields());
        assertEquals("127.0.0.1", info.getGateserverIp());
        assertEquals(22102, info.getGateserverPort());
        boolean cn = version.startsWith("CNREL");
        String cdn = cn ? "https://autopatchcn.yuanshen.com" : "https://autopatchhk.yuanshen.com";
        assertEquals(cdn + "/client_game_res/4.8_live", info.getResourceUrl());
        assertEquals(cdn + "/client_design_data/4.8_live", info.getDataUrl());
        assertEquals(cn ? "hk4e_cn" : "hk4e_global", info.getGameBiz());
        assertEquals(25722854, info.getClientDataVersion());
        assertEquals("8853cb1f62", info.getClientVersionSuffix());
        assertEquals(25353456, info.getClientSilenceDataVersion());
        assertEquals("5cf8b1c426", info.getClientSilenceVersionSuffix());
        var data = info.getClientDataMd5().split("\r\n");
        assertEquals(2, data.length);
        checkManifest(data[0], "data_versions", 68501, "1874e83fedb2c6cccaa90f5fcc25db74");
        checkManifest(data[1], "data_versions_medium", 6657, "8b1e8298608c8753db6c5f3cca1fb0eb");
        checkManifest(info.getClientSilenceDataMd5(), "data_versions", 522, "55f83cbda957d0f2cdb0dbe9ed955cfa");

        var res = info.getResVersionConfig();
        assertEquals(25683502, res.getVersion());
        assertEquals("e97e19ed63", res.getVersionSuffix());
        assertEquals("4.8_live", res.getBranch());
        assertEquals("0", res.getReleaseTotalSize());
        var lines = res.getMd5().split("\r\n");
        assertEquals(3, lines.length);
        checkManifest(lines[0], "res_versions_external", size, digest);
        assertTrue(lines[1].contains("res_versions_medium"));
        assertTrue(lines[2].contains("res_versions_streaming"));

        var login = Hotfix48Config.forLogin(platform, ORIGINAL.getRegionInfo());
        var wire = UnknownFieldSet.parseFrom(LoginMessages.loginResponse(login));
        assertEquals(res, ResVersionConfig.parseFrom(wire.getField(365).getLengthDelimitedList().get(0)));
        assertEquals(info.getClientDataVersion(), wire.getField(13).getVarintList().get(0).intValue());
        assertEquals(info.getClientSilenceDataVersion(), wire.getField(8).getVarintList().get(0).intValue());
        assertEquals(info.getClientVersionSuffix(), wire.getField(1033).getLengthDelimitedList().get(0).toStringUtf8());
        assertEquals(info.getClientSilenceVersionSuffix(), wire.getField(906).getLengthDelimitedList().get(0).toStringUtf8());
        assertFalse(ORIGINAL.getRegionInfo().hasResVersionConfig());
    }

    private static void checkManifest(String line, String name, int bytes, String md5) {
        var descriptor = JsonParser.parseString(line).getAsJsonObject();
        assertEquals(name, descriptor.get("remoteName").getAsString());
        assertEquals(bytes, descriptor.get("fileSize").getAsInt());
        assertEquals(md5, descriptor.get("md5").getAsString());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "OSRELWin4.8.1", "OSRELWin4.8.00", "CNRELWin5.0.0", "OSRELUnknown4.8.0"})
    void otherVersionsRemainUntouched(String version) {
        String input = Utils.base64Encode(ORIGINAL.toByteArray());
        assertEquals(input, Hotfix48Config.apply(input, version));
    }

    @Test
    void errorResponsesRemainUntouched() {
        String error = Utils.base64Encode(ORIGINAL.toBuilder().setRetcode(11).build().toByteArray());
        assertEquals(error, Hotfix48Config.apply(error, "OSRELWin4.8.0"));
        assertEquals("", Hotfix48Config.apply("", "OSRELWin4.8.0"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 13, 99})
    void unrecognizedPlatformsStillReceiveSharedDataRevisions(int platform) throws Exception {
        // The affected Windows client reports platform 13 and data version 25722854.
        // The client compares data AND silence versions even when res_version_config is absent.
        var login = Hotfix48Config.forLogin(platform, ORIGINAL.getRegionInfo());
        var wire = UnknownFieldSet.parseFrom(LoginMessages.loginResponse(login));
        assertEquals(25722854L, wire.getField(13).getVarintList().get(0));
        assertEquals(25353456L, wire.getField(8).getVarintList().get(0));
        assertEquals("8853cb1f62", wire.getField(1033).getLengthDelimitedList().get(0).toStringUtf8());
        assertEquals("5cf8b1c426", wire.getField(906).getLengthDelimitedList().get(0).toStringUtf8());
        assertFalse(wire.hasField(365));
        assertEquals(ORIGINAL.getRegionInfo().getUnknownFields(), login.getUnknownFields());

        var customResource = ResVersionConfig.newBuilder().setVersion(123).setBranch("custom").build();
        var original = ORIGINAL.getRegionInfo().toBuilder().setResVersionConfig(customResource).build();
        assertEquals(customResource, Hotfix48Config.forLogin(platform, original).getResVersionConfig());
    }
}
