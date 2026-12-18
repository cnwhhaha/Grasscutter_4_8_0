package emu.grasscutter.server.http.dispatch;

import static emu.grasscutter.config.Configuration.*;

import com.google.gson.*;
import com.google.protobuf.ByteString;
import emu.grasscutter.*;
import emu.grasscutter.Grasscutter.ServerRunMode;
import emu.grasscutter.net.proto.QueryCurrRegionHttpRspOuterClass.QueryCurrRegionHttpRsp;
import emu.grasscutter.net.proto.QueryRegionListHttpRspOuterClass.QueryRegionListHttpRsp;
import emu.grasscutter.net.proto.RegionInfoOuterClass.RegionInfo;
import emu.grasscutter.net.proto.RegionSimpleInfoOuterClass.RegionSimpleInfo;
import emu.grasscutter.server.event.dispatch.*;
import emu.grasscutter.server.http.Router;
import emu.grasscutter.server.http.objects.QueryCurRegionRspJson;
import emu.grasscutter.utils.*;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Handles requests related to region queries. */
public final class RegionHandler implements Router {
    private static final Map<String, RegionData> regions = new ConcurrentHashMap<>();
    private static String regionListResponse;
    private static String regionListResponseCN;
    private static String hotfixListResponse;
    private static String hotfixListResponseCN;

    public RegionHandler() {
        try { // Read and initialize region data.
            this.initialize();
        } catch (Exception exception) {
            Grasscutter.getLogger().error("Failed to initialize region data.", exception);
        }
    }

    /** Configures region data according to configuration. */
    private void initialize() {
        var dispatchDomain =
                "http"
                        + (HTTP_ENCRYPTION.useInRouting ? "s" : "")
                        + "://"
                        + lr(HTTP_INFO.accessAddress, HTTP_INFO.bindAddress)
                        + ":"
                        + lr(HTTP_INFO.accessPort, HTTP_INFO.bindPort);

        // Create regions.
        var servers = new ArrayList<RegionSimpleInfo>();
        var usedNames = new ArrayList<String>(); // List to check for potential naming conflicts.

        var configuredRegions = new ArrayList<>(DISPATCH_INFO.regions);
        if (Grasscutter.getRunMode() != ServerRunMode.HYBRID && configuredRegions.size() == 0) {
            Grasscutter.getLogger()
                    .error(
                            "[Dispatch] There are no game servers available. Exiting due to unplayable state.");
            System.exit(1);
        } else if (configuredRegions.size() == 0)
            configuredRegions.add(
                    new Region(
                            "os_usa",
                            DISPATCH_INFO.defaultName,
                            lr(GAME_INFO.accessAddress, GAME_INFO.bindAddress),
                            lr(GAME_INFO.accessPort, GAME_INFO.bindPort)));

        configuredRegions.forEach(
                region -> {
                    if (usedNames.contains(region.Name)) {
                        Grasscutter.getLogger().error("Region name already in use.");
                        return;
                    }

                    // Create a region identifier.
                    var identifier =
                            RegionSimpleInfo.newBuilder()
                                    .setName(region.Name)
                                    .setTitle(region.Title)
                                    .setType("DEV_PUBLIC")
                                    .setDispatchUrl(dispatchDomain + "/query_cur_region/" + region.Name)
                                    .build();
                    usedNames.add(region.Name);
                    servers.add(identifier);

                    // Create a region info object.
                    var regionInfo =
                            RegionInfo.newBuilder()
                                    .setGateserverIp(region.Ip)
                                    .setGateserverPort(region.Port)
                                    .build();
                    // Create an updated region query.
                    var updatedQuery =
                            QueryCurrRegionHttpRsp.newBuilder()
                                    .setRegionInfo(regionInfo)
                                    .setClientSecretKey(ByteString.copyFrom(Crypto.DISPATCH_SEED))
                                    .build();
                    regions.put(
                            region.Name,
                            new RegionData(
                                    updatedQuery, Utils.base64Encode(updatedQuery.toByteString().toByteArray())));
                });

        // Determine config settings.
        var hiddenIcons = new JsonArray();
        hiddenIcons.add(40);
        var codeSwitch = new JsonArray();
        codeSwitch.add(3628);

        // Create a config object.
        var customConfig = new JsonObject();
        customConfig.addProperty("sdkenv", "2");
        customConfig.addProperty("checkdevice", "false");
        customConfig.addProperty("loadPatch", "false");
        customConfig.addProperty("showexception", String.valueOf(GameConstants.DEBUG));
        customConfig.addProperty("regionConfig", "pm|fk|add");
        customConfig.addProperty("downloadMode", "0");
        customConfig.add("codeSwitch", codeSwitch);
        customConfig.add("coverSwitch", hiddenIcons);

        regionListResponse = encodeList(servers, customConfig);
        customConfig.addProperty("sdkenv", "0");
        regionListResponseCN = encodeList(servers, customConfig);

        customConfig.addProperty("loadPatch", "true");
        hotfixListResponseCN = encodeList(servers, customConfig);
        customConfig.addProperty("sdkenv", "2");
        hotfixListResponse = encodeList(servers, customConfig);
    }

    private static String encodeList(List<RegionSimpleInfo> servers, JsonObject customConfig) {
        var encodedConfig = JsonUtils.encode(customConfig).getBytes();
        Crypto.xor(encodedConfig, Crypto.DISPATCH_KEY);

        // Create an updated region list.
        var updatedRegionList =
                QueryRegionListHttpRsp.newBuilder()
                        .addAllRegionList(servers)
                        .setClientSecretKey(ByteString.copyFrom(Crypto.DISPATCH_SEED))
                        .setClientCustomConfigEncrypted(ByteString.copyFrom(encodedConfig))
                        .setEnableLoginPc(true)
                        .build();

        return Utils.base64Encode(updatedRegionList.toByteArray());
    }

    @Override
    public void applyRoutes(Javalin javalin) {
        javalin.get("/query_region_list", RegionHandler::queryRegionList);
        javalin.get("/query_cur_region/{region}", RegionHandler::queryCurrentRegion);
        javalin.get("/query_server_address", RegionHandler::queryServerAddress);
    }

    /**
     * Handle query region list request.
     *
     * @param ctx The context object for handling the request.
     * @route /query_region_list
     */
    private static void queryRegionList(Context ctx) {
        String version = ctx.queryParam("version");
        String list = regionListResponse;
        if (version != null && ctx.queryParam("platform") != null
                && (version.startsWith("CNRELiOS") || version.startsWith("CNRELWin") || version.startsWith("CNRELAnd"))) {
            list = regionListResponseCN;
        }
        var event = new QueryAllRegionsEvent(list);
        event.call();
        ctx.result(event.getRegionList());
        // Log the request to the console.
        Grasscutter.getLogger()
                .info(String.format("[Dispatch] Client %s request: query_region_list", Utils.address(ctx)));
    }

    /**
     * @route /query_cur_region/{region}
     */
    private static void queryCurrentRegion(Context ctx) {
        String regionName = ctx.pathParam("region");
        var region = regions.get(regionName);
        Grasscutter.getLogger().info("[Dispatch] Client {} request: query_cur_region/{}",
                Utils.address(ctx), regionName);
        if (region == null) {
            ctx.status(404).result("Unknown region");
            return;
        }

        String versionName = ctx.queryParam("version");
        // The legacy parser treats the console suffix in PS4/PS5 as part of the major version.
        if (versionName != null && Hotfix48Config.platformFor(versionName) == null) {
            var version = Pattern.compile("(?:^|[A-Za-z])(\\d+)\\.(\\d+)\\.(\\d+)")
                    .matcher(versionName);
            if (!version.find()) {
                ctx.status(400).result("Invalid client version");
                return;
            }
            if (!version.group(1).equals(String.valueOf(GameConstants.VERSION_PARTS[0]))
                    || !version.group(2).equals(String.valueOf(GameConstants.VERSION_PARTS[1]))) {
                ctx.status(400).result("Client version does not match " + GameConstants.VERSION);
                return;
            }
        }

        var event = new QueryCurrentRegionEvent(region.getBase64());
        event.call();
        try {
            // Dispatch RSA encoding is independent of the game packet XOR setting.
            // Always use the configured region, port and dispatch seed.
            if (ctx.queryParam("dispatchSeed") != null) {
                String keyId = ctx.queryParam("key_id");
                if (keyId == null || !Crypto.EncryptionKeys.containsKey(Integer.valueOf(keyId))) {
                    ctx.status(400).result("Unsupported RSA key ID");
                    return;
                }
                ctx.json(Crypto.encryptAndSignRegionData(Utils.base64Decode(event.getRegionInfo()), keyId));
            } else if (versionName != null) {
                var response = new QueryCurRegionRspJson();
                response.content = event.getRegionInfo();
                response.sign = "TW9yZSBsb3ZlIGZvciBVQSBQYXRjaCBwbGF5ZXJz";
                ctx.json(response);
            } else {
                ctx.result(event.getRegionInfo());
            }
        } catch (NumberFormatException exception) {
            ctx.status(400).result("Invalid RSA key ID");
        } catch (Exception exception) {
            Grasscutter.getLogger().error("Unable to encode query_cur_region for " + regionName, exception);
            ctx.status(500).result("Unable to encode region response");
        }
    }

    public static void queryServerAddress(Context ctx) {
        var addr = Grasscutter.getConfig().server.game.accessAddress;
        var port =
                Grasscutter.getConfig().server.game.accessPort == 0
                        ? Grasscutter.getConfig().server.game.bindPort
                        : Grasscutter.getConfig().server.game.accessPort;
        ctx.result(addr + ":" + port);
    }

    /** Region data container. */
    public static class RegionData {
        private final QueryCurrRegionHttpRsp regionQuery;
        private final String base64;

        public RegionData(QueryCurrRegionHttpRsp prq, String b64) {
            this.regionQuery = prq;
            this.base64 = b64;
        }

        public QueryCurrRegionHttpRsp getRegionQuery() {
            return this.regionQuery;
        }

        public String getBase64() {
            return this.base64;
        }
    }

    /**
     * Gets the current region query.
     *
     * @return A {@link QueryCurrRegionHttpRsp} object.
     */
    public static QueryCurrRegionHttpRsp getCurrentRegion() {
        return Grasscutter.getRunMode() == ServerRunMode.HYBRID
                ? regions.get("os_usa").getRegionQuery()
                : null;
    }
}
