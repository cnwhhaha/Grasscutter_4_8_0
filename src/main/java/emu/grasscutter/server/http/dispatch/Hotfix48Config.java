package emu.grasscutter.server.http.dispatch;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.net.proto.QueryCurrRegionHttpRspOuterClass.QueryCurrRegionHttpRsp;
import emu.grasscutter.net.proto.RegionInfoOuterClass.RegionInfo;
import emu.grasscutter.net.proto.ResVersionConfigOuterClass.ResVersionConfig;
import emu.grasscutter.utils.FileUtils;
import emu.grasscutter.utils.Utils;
import java.io.IOException;
import java.nio.file.Files;
import java.util.regex.Pattern;

/** Supplies the archived 4.8.0 live metadata without changing gate addresses or keys. */
public final class Hotfix48Config {
    private static final Pattern VERSION = Pattern.compile(
            "^(OSREL|CNREL)(Win|Android|And|iOS|PS4|PS5)4\\.8\\.0(?:_[A-Za-z0-9_]+)?$");
    private static volatile JsonObject config;

    private Hotfix48Config() {}

    static String apply(String regionInfoBase64, String versionName) {
        String platform = platformFor(versionName);
        if (platform == null) return regionInfoBase64;
        try {
            QueryCurrRegionHttpRsp response = QueryCurrRegionHttpRsp.parseFrom(
                    Utils.base64Decode(regionInfoBase64));
            if (response.getRetcode() != 0 || !response.hasRegionInfo()) return regionInfoBase64;

            JsonObject root = config();
            boolean china = versionName.startsWith("CNREL");
            String cdn = root.get(china ? "cdnCN" : "cdn").getAsString();
            String branch = root.get("branch").getAsString();
            JsonObject manifests = root.getAsJsonObject("dataManifests");
            String resourceUrl = cdn + "/client_game_res/" + branch;
            String dataUrl = cdn + "/client_design_data/" + branch;

            // The client appends output_VERSION_SUFFIX/client/... to these branch URLs.
            // Fields named md5 contain JSON manifest descriptors, not bare digest strings.
            var info = withVersions(root, platform, response.getRegionInfo())
                    .setResourceUrl(resourceUrl)
                    .setResourceUrlBak(resourceUrl)
                    .setDataUrl(dataUrl)
                    .setDataUrlBak(dataUrl)
                    .setClientDataMd5(dataDescriptor(manifests, "data", "data_versions") + "\r\n"
                            + dataDescriptor(manifests, "dataMedium", "data_versions_medium"))
                    .setClientSilenceDataMd5(dataDescriptor(manifests, "silence", "data_versions"))
                    .setGameBiz(china ? "hk4e_cn" : "hk4e_global");
            return Utils.base64Encode(response.toBuilder().setRegionInfo(info).build().toByteArray());
        } catch (Exception exception) {
            Grasscutter.getLogger().error(
                    "Unable to apply 4.8.0 hot-update metadata; using the original region response.", exception);
            return regionInfoBase64;
        }
    }

    /** Data revisions are shared; only resource manifests depend on the platform. */
    public static RegionInfo forLogin(int platformType, RegionInfo original) {
        String platform = switch (platformType) {
            case 1 -> "iOS";
            case 2 -> "Android";
            case 3 -> "StandaloneWindows64";
            case 4 -> "PS4";
            case 8 -> "PS5";
            default -> null;
        };
        try {
            return withVersions(config(), platform, original).build();
        } catch (Exception exception) {
            Grasscutter.getLogger().error("Unable to load 4.8.0 login resource metadata.", exception);
            return original;
        }
    }

    private static RegionInfo.Builder withVersions(JsonObject root, String platform, RegionInfo original) {
        JsonObject revisions = root.getAsJsonObject("revisions");
        JsonObject data = revisions.getAsJsonObject("data");
        JsonObject silence = revisions.getAsJsonObject("silence");
        var info = original.toBuilder()
                .setClientDataVersion(data.get("version").getAsInt())
                .setClientVersionSuffix(data.get("suffix").getAsString())
                .setClientSilenceDataVersion(silence.get("version").getAsInt())
                .setClientSilenceVersionSuffix(silence.get("suffix").getAsString());
        // Cloud/modified clients can report another PlatformType (13 on the affected Windows
        // client). Sending zero data revisions then triggers the client's relogin dialog.
        // Keep the common revisions without guessing which platform's resource manifest to send.
        if (platform != null) {
            info.setResVersionConfig(resourceConfig(root, platform, original.getResVersionConfig()));
        }
        return info;
    }

    private static ResVersionConfig resourceConfig(JsonObject root, String platform, ResVersionConfig original) {
        JsonObject revision = root.getAsJsonObject("revisions").getAsJsonObject("resource");
        JsonObject manifest = root.getAsJsonObject("platforms").getAsJsonObject(platform);
        String md5 = descriptor("res_versions_external", manifest.get("resourceManifestMd5").getAsString(),
                manifest.get("resourceManifestBytes").getAsLong()) + "\r\n"
                + descriptor("res_versions_medium", manifest.get("mediumManifestMd5").getAsString(),
                manifest.get("mediumManifestBytes").getAsLong()) + "\r\n"
                + descriptor("res_versions_streaming", manifest.get("streamingManifestMd5").getAsString(),
                manifest.get("streamingManifestBytes").getAsLong());
        return original.toBuilder()
                .setVersion(revision.get("version").getAsInt())
                .setVersionSuffix(revision.get("suffix").getAsString())
                .setBranch(root.get("branch").getAsString())
                .setMd5(md5)
                .setReleaseTotalSize(manifest.get("releaseTotalSize").getAsString())
                .build();
    }

    private static String dataDescriptor(JsonObject manifests, String key, String remoteName) {
        JsonObject manifest = manifests.getAsJsonObject(key);
        return descriptor(remoteName, manifest.get("md5").getAsString(), manifest.get("bytes").getAsLong());
    }

    private static String descriptor(String remoteName, String md5, long size) {
        JsonObject descriptor = new JsonObject();
        descriptor.addProperty("remoteName", remoteName);
        descriptor.addProperty("md5", md5);
        descriptor.addProperty("fileSize", size);
        return descriptor.toString();
    }

    static String platformFor(String versionName) {
        if (versionName == null) return null;
        var matcher = VERSION.matcher(versionName);
        if (!matcher.matches()) return null;
        return switch (matcher.group(2)) {
            case "Win" -> "StandaloneWindows64";
            case "Android", "And" -> "Android";
            default -> matcher.group(2);
        };
    }

    private static JsonObject config() throws IOException {
        JsonObject cached = config;
        if (cached != null) return cached;
        synchronized (Hotfix48Config.class) {
            if (config == null) {
                var path = FileUtils.getDataPath("hotfix/4.8.0.json");
                JsonObject loaded = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                if (!"4.8.0".equals(loaded.get("gameVersion").getAsString())) {
                    throw new IllegalStateException("Wrong hotfix game version");
                }
                config = loaded;
                Grasscutter.getLogger().info("[Hotfix] Loaded 4.8.0 resource metadata from {}", path);
            }
            return config;
        }
    }
}
