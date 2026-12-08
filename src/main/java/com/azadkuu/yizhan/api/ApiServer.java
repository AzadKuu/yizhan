package com.azadkuu.yizhan.api;

import com.azadkuu.yizhan.YizhanPlugin;
import com.azadkuu.yizhan.config.PluginConfig;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 零依赖 HTTP API（com.sun.net.httpserver），默认只监听回环地址，
 * 由网站通过 SSH 隧道访问，不直接暴露到公网。
 */
public class ApiServer {

    private final YizhanPlugin plugin;
    private final PluginConfig config;
    private HttpServer server;
    private ExecutorService executor;

    public ApiServer(YizhanPlugin plugin) {
        this.plugin = plugin;
        this.config = plugin.getPluginConfig();
    }

    public void start() throws IOException {
        String key = config.getApiKey();
        if (key == null || key.isBlank()) {
            plugin.getLogger().warning("api.enabled=true 但 api.api-key 为空，API 未启动（不提供无鉴权接口）");
            return;
        }
        String host = config.getApiHost();
        int port = config.getApiPort();
        InetSocketAddress address = new InetSocketAddress(host, port);
        if (address.isUnresolved()) {
            throw new IOException("无法解析监听地址: " + host);
        }
        if (!isLoopback(host)) {
            plugin.getLogger().warning("API 监听地址 " + host + " 不是回环地址，请自行用防火墙限制访问");
        }
        HttpServer created = HttpServer.create(address, 64);
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "yizhan-api");
            thread.setDaemon(true);
            return thread;
        };
        this.executor = Executors.newFixedThreadPool(4, factory);
        created.setExecutor(executor);
        created.createContext("/api", new ApiHandler(plugin, config, plugin.getStorage(),
                plugin.getMailboxService()));
        created.start();
        this.server = created;
        int giftCount = 0;
        try {
            giftCount = plugin.getStorage().listGifts().size();
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("读取礼物目录失败（不影响 API 启动）: " + ex.getMessage());
        }
        plugin.getLogger().info("API 监听 http://" + host + ":" + port
                + "（礼物目录 " + giftCount + " 个）");
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    public boolean isRunning() {
        return server != null;
    }

    private static boolean isLoopback(String host) {
        try {
            return InetAddress.getByName(host).isLoopbackAddress();
        } catch (Exception ex) {
            return false;
        }
    }
}
