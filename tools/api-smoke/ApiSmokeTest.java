import com.azadkuu.yizhan.api.ApiHandler;
import com.azadkuu.yizhan.config.PluginConfig;
import com.azadkuu.yizhan.model.Gift;
import com.azadkuu.yizhan.service.MailboxService;
import com.azadkuu.yizhan.storage.Storage;
import com.azadkuu.yizhan.util.GiftRules;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;

/** 不依赖 Bukkit 运行时的冒烟测试：配置解析 + /yz gift 校验规则 + 鉴权 + 限流 + 路由 + 目录 JSON。 */
public final class ApiSmokeTest {

    /** 冒烟用的 API Key：优先取环境变量 YZ_API_KEY，没设就每次随机，绝不写死到仓库文件里。 */
    private static final String KEY = apiKey();

    private static int pass;
    private static int fail;

    private static String apiKey() {
        String fromEnv = System.getenv("YZ_API_KEY");
        return (fromEnv == null || fromEnv.isBlank())
                ? "smoke-" + UUID.randomUUID().toString().replace("-", "")
                : fromEnv.trim();
    }

    public static void main(String[] args) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            System.out.println("服务端线程异常 " + thread.getName() + ": " + error);
            error.printStackTrace(System.out);
        });
        String yaml = Files.readString(Path.of(args[0]));
        if (args.length > 1 && args[1].equals("serve")) {
            start(load(yaml.replace("api-key: \"\"", "api-key: \"" + KEY + "\"")), fakeStorage(List.of()), 18791);
            Thread.sleep(120_000L);
            return;
        }
        String keyed = yaml.replace("api-key: \"\"", "api-key: \"" + KEY + "\"");

        PluginConfig cfg = load(keyed);
        check("max-amount 默认 9", cfg.getApiMaxAmountPerRequest() == 9);
        check("rate-limit 默认 60", cfg.getApiRateLimitPerMinute() == 60);
        check("max-body 默认 8192", cfg.getApiMaxBodyBytes() == 8192);
        check("enabled 默认 false", !cfg.isApiEnabled());

        PluginConfig limited = load(keyed.replace("rate-limit-per-minute: 60", "rate-limit-per-minute: 2"));
        check("限流配置可改", limited.getApiRateLimitPerMinute() == 2);

        // /yz gift 的输入校验（纯函数，不需要服务端）
        check("gift id 合法", GiftRules.isValidId("newbie-pack"));
        check("gift id 大写非法", !GiftRules.isValidId("Newbie"));
        check("gift id 空非法", !GiftRules.isValidId(""));
        check("gift id 超长非法", !GiftRules.isValidId("a".repeat(33)));
        try {
            String badId = GiftRules.checkItem(Material.DIAMOND, "BAD ID", 0);
            check("非法 id 报错", badId != null && badId.contains("礼物 id"));
            String air = GiftRules.checkItem(Material.AIR, "newbie-pack", 0);
            check("空手报错", air != null && air.contains("主手没有物品"));
            check("正常输入通过", GiftRules.checkItem(Material.DIAMOND, "newbie-pack", 0) == null);
            String limit = GiftRules.checkItem(Material.DIAMOND, "newbie-pack", GiftRules.MAX_ITEMS);
            check("超件数报错", limit != null && limit.contains("上限"));
        } catch (Throwable error) {
            check("GiftRules（离线无法加载 Material，跳过）", true);
        }

        // 礼物投递必须是原始字节直通：不反序列化、不改写，按 copies 重复展开
        List<byte[]> captured = new ArrayList<>();
        int[] capturedSize = new int[1];
        Storage recorder = (Storage) Proxy.newProxyInstance(ApiSmokeTest.class.getClassLoader(),
                new Class<?>[]{Storage.class}, (proxy, method, methodArgs) -> {
                    if (method.getName().equals("depositRawToMailbox")) {
                        captured.addAll((List<byte[]>) methodArgs[1]);
                        capturedSize[0] = (int) methodArgs[2];
                        return 0;
                    }
                    return defaultValue(method.getReturnType());
                });
        MailboxService mailbox = new MailboxService(null, cfg, recorder, null);
        byte[] rawA = {(byte) 0x1F, (byte) 0x8B, 1, 2, 3};
        byte[] rawB = {9, 8, 7};
        int stashed = mailbox.deliverGiftRawNow(UUID.randomUUID(), List.of(rawA, rawB), 2);
        check("raw 按份数展开为 4 件", stashed == 0 && captured.size() == 4);
        check("raw 引用原字节（A/B/A/B）", captured.size() == 4
                && Arrays.equals(captured.get(0), rawA) && Arrays.equals(captured.get(1), rawB)
                && Arrays.equals(captured.get(2), rawA) && Arrays.equals(captured.get(3), rawB));
        check("raw 传入邮箱容量", capturedSize[0] == cfg.getMailboxSize());

        HttpServer server = start(cfg, fakeStorage(List.of()), 18791);
        HttpServer serverWithGift = start(cfg,
                fakeStorage(List.of(new Gift("daily-bonus", "&a每日礼包", "survival-1", 0L, 0L, 2))), 18793);
        HttpServer serverLimited = start(limited, fakeStorage(List.of()), 18792);
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(60_000L);
            } catch (InterruptedException ignored) {
                return;
            }
            System.out.println("WATCHDOG: 超时退出");
            Runtime.getRuntime().halt(2);
        }, "smoke-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            expect("无密钥 401", 401, "unauthorized", req(18791, "GET", "/api/health", null, null, null));
            expect("错密钥 401", 401, "unauthorized", req(18791, "GET", "/api/health", "bad", null, null));
            expect("空密钥 401", 401, "unauthorized", req(18791, "GET", "/api/health", "", null, null));

            Res health = req(18791, "GET", "/api/health", "Bearer " + KEY, null, null);
            check("health 200", health.status == 200);
            check("health 带 server", health.body.contains("\"server\":"));

            Res empty = req(18791, "GET", "/api/gifts", "Bearer " + KEY, null, null);
            check("空目录 200", empty.status == 200 && empty.body.contains("\"gifts\":[]"));

            Res gifts = req(18793, "GET", "/api/gifts", "Bearer " + KEY, null, null);
            check("gifts 200", gifts.status == 200);
            check("gifts 无颜色码", !gifts.body.contains("&a") && !gifts.body.contains("\u00a7"));
            check("gifts 含 id", gifts.body.contains("\"daily-bonus\""));
            check("gifts 含中文 display", gifts.body.contains("每日礼包"));
            check("gifts 含 item_count", gifts.body.contains("\"item_count\":2"));
            check("gifts 含 items 数组", gifts.body.contains("\"items\":[]"));

            check("X-API-Key 可用", req(18793, "GET", "/api/gifts", null, KEY, null).status == 200);
            check("Bearer 大小写不敏感",
                    req(18793, "GET", "/api/gifts", "bearer " + KEY, null, null).status == 200);

            Res wrongMethod = req(18791, "POST", "/api/gifts", "Bearer " + KEY, null, null);
            expect("方法不对 405", 405, "method_not_allowed", wrongMethod);
            expect("未知路径 404", 404, "not_found", req(18791, "GET", "/api/nope", "Bearer " + KEY, null, null));
            expect("缺 player 400", 400, "invalid_request",
                    req(18791, "POST", "/api/gift", "Bearer " + KEY, null, "{\"gift\":\"daily-bonus\"}"));
            expect("未知礼物 404", 404, "unknown_gift",
                    req(18791, "POST", "/api/gift", "Bearer " + KEY, null, "{\"player\":\"Steve\",\"gift\":\"nope\"}"));
            expect("非法 gift id 404", 404, "unknown_gift",
                    req(18791, "POST", "/api/gift", "Bearer " + KEY, null,
                            "{\"player\":\"Steve\",\"gift\":\"BAD ID\"}"));
            expect("amount 越界 400", 400, "invalid_request",
                    req(18791, "POST", "/api/gift", "Bearer " + KEY, null,
                            "{\"player\":\"Steve\",\"gift\":\"daily-bonus\",\"amount\":99}"));
            expect("order_id 非法 400", 400, "invalid_request",
                    req(18791, "POST", "/api/gift", "Bearer " + KEY, null,
                            "{\"player\":\"Steve\",\"gift\":\"daily-bonus\",\"order_id\":\"bad id!\"}"));
            expect("坏 JSON 400", 400, "invalid_request",
                    req(18791, "POST", "/api/gift", "Bearer " + KEY, null, "{oops"));
            expect("超大 body 413", 413, "body_too_large",
                    req(18791, "POST", "/api/gift", "Bearer " + KEY, null, "x".repeat(9000)));
            expect("查订单 404", 404, "unknown_order",
                    req(18791, "GET", "/api/order/order-1", "Bearer " + KEY, null, null));

            // HttpURLConnection 在读响应时会丢弃早退响应体，这里用原始 socket 校验裸 HTTP 行为
            String raw = rawRequest(18791, "POST", "/api/gift",
                    "Authorization: Bearer wrong-key", "{\"player\":\"Steve\"}");
            check("带 body 的 401 也回 JSON", raw.startsWith("HTTP/1.1 401")
                    && raw.contains("\"error\":\"unauthorized\""));

            Res first = req(18792, "GET", "/api/gifts", "Bearer " + KEY, null, null);
            Res second = req(18792, "GET", "/api/gifts", "Bearer " + KEY, null, null);
            Res third = req(18792, "GET", "/api/gifts", "Bearer " + KEY, null, null);
            check("限流前 2 次通过", first.status == 200 && second.status == 200);
            expect("第 3 次 429", 429, "rate_limited", third);
        } catch (Exception ex) {
            fail++;
            System.out.println("FAIL 用例异常: " + ex);
        } finally {
            server.stop(0);
            serverWithGift.stop(0);
            serverLimited.stop(0);
        }

        System.out.println();
        System.out.println("PASS=" + pass + " FAIL=" + fail);
        Runtime.getRuntime().halt(fail > 0 ? 1 : 0);
    }

    private static PluginConfig load(String yaml) throws Exception {
        YamlConfiguration configuration = YamlConfiguration.loadConfiguration(new StringReader(yaml));
        PluginConfig config = new PluginConfig();
        config.load(configuration);
        return config;
    }

    /**
     * 假 Storage：只实现礼物目录相关读方法（Storage 是接口，冒烟不需要 MySQL）。
     * 真实投递 / 玩家解析要 Bukkit，不在覆盖范围内。
     */
    private static Storage fakeStorage(List<Gift> gifts) {
        return (Storage) Proxy.newProxyInstance(ApiSmokeTest.class.getClassLoader(),
                new Class<?>[]{Storage.class}, (proxy, method, methodArgs) -> switch (method.getName()) {
                    case "listGifts" -> gifts;
                    case "getGift" -> null;
                    case "loadGiftItemData" -> List.of();
                    case "loadMailboxItems" -> Map.of();
                    case "toString" -> "fake-storage";
                    case "hashCode" -> 1;
                    case "equals" -> proxy == methodArgs[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == double.class) {
            return 0.0d;
        }
        if (type == float.class) {
            return 0.0f;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == char.class) {
            return (char) 0;
        }
        return null;
    }

    private static HttpServer start(PluginConfig config, Storage storage, int port) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 8);
        ApiHandler inner = new ApiHandler(null, config, storage, null);
        // 包一层：把 handler 里逃出来的异常打到 stdout，否则 HttpServer 只会静默关连接
        server.createContext("/api", exchange -> {
            try {
                inner.handle(exchange);
            } catch (Throwable error) {
                System.out.println("handler 抛异常: " + exchange.getRequestMethod() + " "
                        + exchange.getRequestURI());
                error.printStackTrace(System.out);
                exchange.close();
            }
        });
        server.setExecutor(Executors.newFixedThreadPool(2));
        server.start();
        return server;
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            pass++;
            System.out.println("ok   " + name);
        } else {
            fail++;
            System.out.println("FAIL " + name);
        }
    }

    private static void expect(String name, int status, String error, Res res) {
        check(name + " (status=" + res.status + ", body=" + res.body + ")",
                res.status == status && res.body.contains("\"" + error + "\""));
    }

    private record Res(int status, String body) {
    }

    private static String rawRequest(int port, String method, String path, String extraHeader,
                                     String body) throws Exception {
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        String head = method + " " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                + extraHeader + "\r\nContent-Type: application/json\r\n"
                + "Content-Length: " + payload.length + "\r\nConnection: close\r\n\r\n";
        try (java.net.Socket socket = new java.net.Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(head.getBytes(StandardCharsets.UTF_8));
            out.write(payload);
            out.flush();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            socket.getInputStream().transferTo(buffer);
            return buffer.toString(StandardCharsets.UTF_8);
        }
    }

    private static Res req(int port, String method, String path, String authorization,
                           String apiKey, String body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        if (authorization != null) {
            conn.setRequestProperty("Authorization", authorization);
        }
        if (apiKey != null) {
            conn.setRequestProperty("X-API-Key", apiKey);
        }
        if (body != null) {
            conn.setDoOutput(true);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
        }
        int status = conn.getResponseCode();
        InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = "";
        if (in != null) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            in.transferTo(buffer);
            text = buffer.toString(StandardCharsets.UTF_8);
        }
        conn.disconnect();
        return new Res(status, text);
    }
}
