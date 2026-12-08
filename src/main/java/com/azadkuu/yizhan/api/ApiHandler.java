package com.azadkuu.yizhan.api;

import com.azadkuu.yizhan.YizhanPlugin;
import com.azadkuu.yizhan.config.PluginConfig;
import com.azadkuu.yizhan.model.ApiOrder;
import com.azadkuu.yizhan.model.Gift;
import com.azadkuu.yizhan.service.MailboxService;
import com.azadkuu.yizhan.storage.Storage;
import com.azadkuu.yizhan.util.ItemSerializer;
import com.azadkuu.yizhan.util.Msg;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * /api 路由：鉴权 + 限流 + JSON 解析 + 礼物投递。
 * 只接受「礼物 id + 数量」，物品完全由服务端 config.yml 定义，杜绝任意物品/NBT 注入。
 */
public class ApiHandler implements HttpHandler {

    private static final Pattern NAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]{1,16}$");
    private static final Pattern ORDER_ID_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");
    private static final String API_PREFIX = "/api";
    private static final String ORDER_PREFIX = API_PREFIX + "/order/";
    private static final int MAX_PLAYER_NAME_COLUMN = 64;

    private final YizhanPlugin plugin;
    private final PluginConfig config;
    private final Storage storage;
    private final MailboxService mailboxService;
    /** 来源 IP -> 最近一分钟的请求时间戳（滑动窗口限流）。 */
    private final Map<String, Deque<Long>> rateWindows = new ConcurrentHashMap<>();

    public ApiHandler(YizhanPlugin plugin, PluginConfig config, Storage storage,
                      MailboxService mailboxService) {
        this.plugin = plugin;
        this.config = config;
        this.storage = storage;
        this.mailboxService = mailboxService;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        try {
            if (!authorized(exchange)) {
                send(exchange, 401, errorBody("unauthorized"));
                return;
            }
            if (!allowRequest(exchange)) {
                send(exchange, 429, errorBody("rate_limited"));
                return;
            }
            route(exchange, method, path);
        } catch (HttpError err) {
            send(exchange, err.status, err.payload);
        } catch (RuntimeException | Error ex) {
            // HTTP 边界必须兜住一切：任何异常/链接错误都转成 JSON 500，绝不把栈丢给调用方
            logWarning("API 请求处理失败 " + method + " " + path, ex);
            try {
                send(exchange, 500, errorBody("internal_error"));
            } catch (IOException ignored) {
                // 连接已断，忽略
            }
        } finally {
            exchange.close();
        }
    }

    /** 日志只在拿到插件实例时走 Bukkit；插件已卸载/测试环境退到 stderr，绝不让日志本身抛异常。 */
    private void logWarning(String message, Throwable error) {
        if (plugin != null && plugin.getLogger() != null) {
            plugin.getLogger().log(Level.WARNING, message, error);
            return;
        }
        System.err.println("[Yizhan API] " + message);
        error.printStackTrace(System.err);
    }

    // ---------------------------------------------------------------- 路由

    private void route(HttpExchange exchange, String method, String path)
            throws IOException, HttpError {
        if ((API_PREFIX + "/health").equals(path)) {
            requireMethod(exchange, method, "GET");
            handleHealth(exchange);
            return;
        }
        if ((API_PREFIX + "/gifts").equals(path)) {
            requireMethod(exchange, method, "GET");
            handleGifts(exchange);
            return;
        }
        if ((API_PREFIX + "/gift").equals(path)) {
            requireMethod(exchange, method, "POST");
            handleGift(exchange);
            return;
        }
        if (path.startsWith(ORDER_PREFIX)) {
            requireMethod(exchange, method, "GET");
            String orderId = path.substring(ORDER_PREFIX.length());
            if (orderId.isEmpty() || orderId.indexOf('/') >= 0) {
                throw new HttpError(404, "not_found");
            }
            handleOrder(exchange, orderId);
            return;
        }
        throw new HttpError(404, "not_found");
    }

    private void requireMethod(HttpExchange exchange, String method, String allow) throws HttpError {
        if (!allow.equals(method)) {
            exchange.getResponseHeaders().set("Allow", allow);
            throw new HttpError(405, "method_not_allowed");
        }
    }

    // ---------------------------------------------------------------- 端点

    private void handleHealth(HttpExchange exchange) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("ok", true);
        body.addProperty("version", pluginVersion());
        body.addProperty("server", config.getServerId());
        body.addProperty("time", System.currentTimeMillis() / 1000L);
        send(exchange, 200, body);
    }

    /** 插件版本；冒烟环境没有 YizhanPlugin 实例时退回默认版本号。 */
    private String pluginVersion() {
        if (plugin != null && plugin.getPluginMeta() != null) {
            String version = plugin.getPluginMeta().getVersion();
            if (version != null && !version.isBlank()) {
                return version;
            }
        }
        return "1.0.0";
    }

    private void handleGifts(HttpExchange exchange) throws IOException {
        JsonArray gifts = new JsonArray();
        for (Gift gift : storage.listGifts()) {
            JsonObject g = new JsonObject();
            g.addProperty("id", gift.id());
            g.addProperty("display", plain(gift.display()));
            g.addProperty("item_count", gift.itemCount());
            JsonArray items = new JsonArray();
            for (ItemStack stack : loadGiftTemplates(gift.id())) {
                JsonObject io = new JsonObject();
                io.addProperty("material", stack.getType().name());
                io.addProperty("count", stack.getAmount());
                String name = itemDisplayName(stack);
                if (name != null && !name.isBlank()) {
                    io.addProperty("name", name);
                }
                items.add(io);
            }
            g.add("items", items);
            gifts.add(g);
        }
        JsonObject body = new JsonObject();
        body.addProperty("ok", true);
        body.add("gifts", gifts);
        send(exchange, 200, body);
    }

    private void handleGift(HttpExchange exchange) throws IOException, HttpError {
        JsonObject request = readJsonObject(exchange);
        String playerRaw = requiredString(request, "player", 64);
        String giftId = requiredString(request, "gift", 64);
        int amount = optionalInt(request, "amount", 1);
        if (amount < 1 || amount > config.getApiMaxAmountPerRequest()) {
            throw new HttpError(400, "invalid_request");
        }
        String orderId = optionalString(request, "order_id", 64);
        if (orderId != null && !ORDER_ID_PATTERN.matcher(orderId).matches()) {
            throw new HttpError(400, "invalid_request");
        }

        // 幂等查重放在最前面：已存在的单号必须回 409，不能被后面的 404/507 抢先
        // （网站重试时邮箱可能已经满了，那时候它更需要知道「这单已经发过了」）
        if (orderId != null && storage.getApiOrder(orderId) != null) {
            throw new HttpError(409, duplicateOrderBody(orderId));
        }

        Gift gift = storage.getGift(giftId);
        if (gift == null) {
            throw new HttpError(404, "unknown_gift");
        }

        PlayerRef target = resolvePlayer(playerRaw);

        // 原始字节直通：不反序列化，入库字节 = 管理员设置礼物时的字节
        // （ItemStack 的 NBT 底层是 HashMap，反序列化再序列化可能改变键顺序）
        List<byte[]> rawItems = storage.loadGiftItemData(giftId);
        int itemCount = 0;
        for (byte[] data : rawItems) {
            if (data != null && data.length > 0) {
                itemCount++;
            }
        }
        if (itemCount == 0) {
            plugin.getLogger().warning("礼物 " + giftId + " 没有可用的物品快照，拒绝投递");
            throw new HttpError(500, "gift_invalid");
        }
        // 每件独立占一个邮箱槽位；可堆叠物品也不合并
        int slots = itemCount * amount;
        if (slots > config.getMailboxSize()) {
            JsonObject extra = new JsonObject();
            extra.addProperty("slots_used", slots);
            extra.addProperty("mailbox_size", config.getMailboxSize());
            throw new HttpError(507, mailboxFullBody(extra));
        }

        int usedSlots = storage.loadMailboxItems(target.uuid()).size();
        int freeSlots = config.getMailboxSize() - usedSlots;
        if (slots > freeSlots) {
            JsonObject extra = new JsonObject();
            extra.addProperty("slots_used", slots);
            extra.addProperty("mailbox_used", usedSlots);
            extra.addProperty("mailbox_size", config.getMailboxSize());
            throw new HttpError(507, mailboxFullBody(extra));
        }

        String finalOrderId = orderId != null ? orderId : "auto-" + UUID.randomUUID();
        String playerName = truncate(target.name(), MAX_PLAYER_NAME_COLUMN);
        ApiOrder order = new ApiOrder(finalOrderId, target.uuid(), playerName, giftId, amount,
                slots, "pending", System.currentTimeMillis());
        if (!storage.insertApiOrder(order)) {
            // 并发下同一单号被别的请求抢先占位：回 409，并带上它当前的状态
            throw new HttpError(409, duplicateOrderBody(finalOrderId));
        }

        int stashed;
        try {
            // 物品写入与订单完成在同一个事务里，不会再出现「到账但订单 pending」
            stashed = storage.depositRawAndCompleteOrder(target.uuid(), finalOrderId, rawItems,
                    config.getMailboxSize());
        } catch (RuntimeException ex) {
            // 事务已回滚，物品没进邮箱；尽力把占位订单标成 failed（占位行保留，防止同单号重复发货）
            plugin.getLogger().log(Level.WARNING, "API 投递事务失败 order=" + finalOrderId, ex);
            try {
                storage.updateApiOrderStatus(finalOrderId, "failed");
            } catch (RuntimeException ignored) {
                // 状态回写失败也不能再把错误抛回 HTTP
            }
            throw new HttpError(500, "delivery_failed");
        }

        boolean overflowed = stashed > 0;
        String status = overflowed ? "done_overflow" : "done";

        JsonObject body = successBody(target, giftId, amount, slots,
                usedSlots + slots, finalOrderId);
        body.addProperty("overflowed", overflowed);
        body.addProperty("status", status);
        send(exchange, 200, body);
    }

    private void handleOrder(HttpExchange exchange, String orderId) throws IOException, HttpError {
        ApiOrder order = storage.getApiOrder(orderId);
        if (order == null) {
            throw new HttpError(404, "unknown_order");
        }
        JsonObject body = new JsonObject();
        body.addProperty("ok", true);
        body.addProperty("status", order.status());
        body.add("player", playerJson(order.playerName(), order.playerUuid()));
        body.addProperty("gift", order.giftId());
        body.addProperty("amount", order.amount());
        body.addProperty("slots_used", order.slotsUsed());
        body.addProperty("order_id", order.orderId());
        body.addProperty("created_at", order.createdAt());
        send(exchange, 200, body);
    }

    // ---------------------------------------------------------------- 业务辅助

    /** 读礼物的物品快照并反序列化——只用于 GET /api/gifts 的展示信息；投递不经过这里（原始字节直通）。 */
    private List<ItemStack> loadGiftTemplates(String giftId) {
        List<ItemStack> out = new ArrayList<>();
        for (byte[] data : storage.loadGiftItemData(giftId)) {
            ItemStack stack;
            try {
                stack = ItemSerializer.deserialize(data);
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("礼物 " + giftId + " 有无法解析的物品快照，已跳过");
                continue;
            }
            if (stack != null && !stack.getType().isAir()) {
                out.add(stack);
            }
        }
        return out;
    }

    /** 物品自定义名的纯文本；没有自定义名返回 null。 */
    private String itemDisplayName(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) {
            return null;
        }
        Component name = meta.displayName();
        return name == null ? null : PlainTextComponentSerializer.plainText().serialize(name);
    }

    private PlayerRef resolvePlayer(String raw) throws HttpError {
        String value = raw.trim();
        if (value.isEmpty()) {
            throw new HttpError(400, "invalid_request");
        }
        if (NAME_PATTERN.matcher(value).matches()) {
            Player online = Bukkit.getPlayerExact(value);
            if (online != null) {
                return new PlayerRef(online.getUniqueId(), online.getName());
            }
            OfflinePlayer offline = Bukkit.getOfflinePlayer(value);
            UUID uuid = offline.getUniqueId();
            if (uuid == null) {
                throw new HttpError(404, "unknown_player");
            }
            String name = offline.getName() == null ? value : offline.getName();
            return new PlayerRef(uuid, name);
        }
        UUID uuid = parseUuid(value);
        if (uuid == null) {
            throw new HttpError(400, "invalid_request");
        }
        if (uuid.getMostSignificantBits() == 0L && uuid.getLeastSignificantBits() == 0L) {
            throw new HttpError(404, "unknown_player");
        }
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            return new PlayerRef(uuid, online.getName());
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(uuid);
        String name = offline.getName() == null ? uuid.toString() : offline.getName();
        return new PlayerRef(uuid, name);
    }

    private static UUID parseUuid(String value) {
        if (value.length() != 36) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static JsonObject successBody(PlayerRef target, String giftId, int amount,
                                          int slotsUsed, int mailboxUsed, String orderId) {
        JsonObject body = new JsonObject();
        body.addProperty("ok", true);
        body.add("player", playerJson(target.name(), target.uuid()));
        body.addProperty("gift", giftId);
        body.addProperty("amount", amount);
        body.addProperty("slots_used", slotsUsed);
        body.addProperty("mailbox_used", mailboxUsed);
        body.addProperty("order_id", orderId);
        return body;
    }

    private JsonObject duplicateOrderBody(String orderId) {
        JsonObject body = errorBody("duplicate_order");
        ApiOrder existing = null;
        try {
            existing = storage.getApiOrder(orderId);
        } catch (RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "读取重复订单失败 order=" + orderId, ex);
        }
        body.addProperty("order_id", orderId);
        if (existing != null) {
            body.add("player", playerJson(existing.playerName(), existing.playerUuid()));
            body.addProperty("gift", existing.giftId());
            body.addProperty("amount", existing.amount());
            body.addProperty("slots_used", existing.slotsUsed());
            body.addProperty("status", existing.status());
        }
        return body;
    }

    private static JsonObject mailboxFullBody(JsonObject extra) {
        JsonObject body = errorBody("mailbox_full");
        for (Map.Entry<String, JsonElement> entry : extra.entrySet()) {
            body.add(entry.getKey(), entry.getValue());
        }
        return body;
    }

    private static JsonObject playerJson(String name, UUID uuid) {
        JsonObject player = new JsonObject();
        player.addProperty("name", name);
        player.addProperty("uuid", uuid.toString());
        return player;
    }

    private static JsonObject errorBody(String code) {
        JsonObject body = new JsonObject();
        body.addProperty("ok", false);
        body.addProperty("error", code);
        return body;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** 去掉 & / § 颜色码，给网站返回纯文本。 */
    private static String plain(String raw) {
        if (raw == null) {
            return "";
        }
        return Msg.color(raw).replaceAll("(?i)[&\u00a7][0-9A-FK-ORX]", "");
    }

    // ---------------------------------------------------------------- 鉴权 / 限流

    private boolean authorized(HttpExchange exchange) {
        String expected = config.getApiKey();
        if (expected == null || expected.isBlank()) {
            return false;
        }
        String provided = null;
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (authorization != null) {
            String trimmed = authorization.trim();
            if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
                provided = trimmed.substring(7).trim();
            }
        }
        if (provided == null || provided.isEmpty()) {
            provided = exchange.getRequestHeaders().getFirst("X-API-Key");
        }
        if (provided == null) {
            return false;
        }
        String candidate = provided.trim();
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                candidate.getBytes(StandardCharsets.UTF_8));
    }

    private boolean allowRequest(HttpExchange exchange) {
        int limit = config.getApiRateLimitPerMinute();
        if (limit <= 0) {
            return true;
        }
        String ip = exchange.getRemoteAddress().getAddress().getHostAddress();
        long now = System.currentTimeMillis();
        long cutoff = now - 60_000L;
        Deque<Long> hits = rateWindows.computeIfAbsent(ip, key -> new ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && hits.peekFirst() <= cutoff) {
                hits.pollFirst();
            }
            if (hits.size() >= limit) {
                return false;
            }
            hits.addLast(now);
        }
        pruneRateWindows(cutoff);
        return true;
    }

    /** 防止扫描来源 IPv6 把 map 撑大：偶尔清掉窗口已空的来源。 */
    private void pruneRateWindows(long cutoff) {
        if (rateWindows.size() <= 2048) {
            return;
        }
        rateWindows.entrySet().removeIf(entry -> {
            Deque<Long> hits = entry.getValue();
            synchronized (hits) {
                while (!hits.isEmpty() && hits.peekFirst() <= cutoff) {
                    hits.pollFirst();
                }
                return hits.isEmpty();
            }
        });
    }

    // ---------------------------------------------------------------- JSON / HTTP

    private JsonObject readJsonObject(HttpExchange exchange) throws IOException, HttpError {
        int max = config.getApiMaxBodyBytes();
        String declared = exchange.getRequestHeaders().getFirst("Content-Length");
        if (declared != null) {
            try {
                if (Long.parseLong(declared.trim()) > max) {
                    throw new HttpError(413, "body_too_large");
                }
            } catch (NumberFormatException ignored) {
                // 交给下面按实际读取量判断
            }
        }
        InputStream in = exchange.getRequestBody();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        int total = 0;
        int read;
        while ((read = in.read(chunk)) != -1) {
            total += read;
            if (total > max) {
                throw new HttpError(413, "body_too_large");
            }
            buffer.write(chunk, 0, read);
        }
        String text = buffer.toString(StandardCharsets.UTF_8);
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(text);
        } catch (JsonParseException ex) {
            throw new HttpError(400, "invalid_request");
        }
        if (parsed == null || !parsed.isJsonObject()) {
            throw new HttpError(400, "invalid_request");
        }
        return parsed.getAsJsonObject();
    }

    private static String requiredString(JsonObject object, String key, int maxLength)
            throws HttpError {
        String value = optionalString(object, key, maxLength);
        if (value == null) {
            throw new HttpError(400, "invalid_request");
        }
        return value;
    }

    private static String optionalString(JsonObject object, String key, int maxLength)
            throws HttpError {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new HttpError(400, "invalid_request");
        }
        String value = element.getAsString().trim();
        if (value.isEmpty() || value.length() > maxLength) {
            return null;
        }
        return value;
    }

    private static int optionalInt(JsonObject object, String key, int fallback) throws HttpError {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new HttpError(400, "invalid_request");
        }
        try {
            return element.getAsInt();
        } catch (NumberFormatException ex) {
            throw new HttpError(400, "invalid_request");
        }
    }

    /**
     * 早退（401/429/405 等）时请求体可能还没读；先有限度地读掉，
     * 否则客户端在写完请求体前收到的响应可能读不到 body（GET 无影响）。
     */
    private void drainRequest(HttpExchange exchange) {
        long remaining = (long) config.getApiMaxBodyBytes() + 1L;
        try (InputStream in = exchange.getRequestBody()) {
            byte[] skip = new byte[1024];
            while (remaining > 0) {
                int read = in.read(skip, 0, (int) Math.min(skip.length, remaining));
                if (read <= 0) {
                    return;
                }
                remaining -= read;
            }
        } catch (IOException ignored) {
            // 连接断开等，忽略：响应照常尝试发送
        }
    }

    private void send(HttpExchange exchange, int status, JsonObject body) throws IOException {
        drainRequest(exchange);
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    // ---------------------------------------------------------------- 内部类型

    private record PlayerRef(UUID uuid, String name) {
    }

    private static final class HttpError extends Exception {
        private final int status;
        private final JsonObject payload;

        private HttpError(int status, String code) {
            super(code);
            this.status = status;
            this.payload = errorBody(code);
        }

        private HttpError(int status, JsonObject payload) {
            super(payload.toString());
            this.status = status;
            this.payload = payload;
        }
    }
}
