package com.azadkuu.yizhan;

import com.azadkuu.yizhan.api.ApiServer;
import com.azadkuu.yizhan.command.YizhanCommand;
import com.azadkuu.yizhan.config.PluginConfig;
import com.azadkuu.yizhan.gui.GuiManager;
import com.azadkuu.yizhan.listener.InteractListener;
import com.azadkuu.yizhan.listener.InventoryListener;
import com.azadkuu.yizhan.listener.PlayerJoinListener;
import com.azadkuu.yizhan.service.ItemFilter;
import com.azadkuu.yizhan.service.MailboxService;
import com.azadkuu.yizhan.service.NotificationService;
import com.azadkuu.yizhan.service.TransportService;
import com.azadkuu.yizhan.storage.MysqlStorage;
import com.azadkuu.yizhan.storage.Storage;
import com.azadkuu.yizhan.task.DeliveryTask;
import com.azadkuu.yizhan.task.NotificationTask;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class YizhanPlugin extends JavaPlugin {

    private PluginConfig config;
    private Storage storage;
    private ItemFilter itemFilter;
    private TransportService transport;
    private NotificationService notificationService;
    private MailboxService mailboxService;
    private GuiManager guiManager;
    private ApiServer apiServer;
    private com.azadkuu.yizhan.util.LinkGuard linkGuard;
    private int deliveryTaskId = -1;
    private int notificationTaskId = -1;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.config = new PluginConfig();
        this.config.load(getConfig());

        this.storage = new MysqlStorage(config);
        try {
            storage.init();
        } catch (Exception ex) {
            getLogger().severe("数据库初始化失败，插件将被禁用: " + ex.getMessage());
            ex.printStackTrace();
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.linkGuard = new com.azadkuu.yizhan.util.LinkGuard(config.getLinkWhitelist());
        this.itemFilter = new ItemFilter(config, msg -> getLogger().info("[debug] " + msg));
        this.transport = new TransportService(config, storage);
        this.notificationService = new NotificationService(config, storage);
        this.guiManager = new GuiManager(config, storage, transport, itemFilter);
        this.mailboxService = new MailboxService(this, config, storage, notificationService);

        YizhanCommand command = new YizhanCommand(this, config, storage, transport, guiManager, itemFilter,
                mailboxService);
        PluginCommand pluginCommand = getCommand("yizhan");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }
        PluginCommand videoCommand = getCommand("video");
        if (videoCommand != null) {
            videoCommand.setExecutor(new com.azadkuu.yizhan.command.VideoCommand(command));
        }

        getServer().getPluginManager().registerEvents(new InteractListener(config, storage, guiManager), this);
        getServer().getPluginManager().registerEvents(
                new com.azadkuu.yizhan.listener.VideoCardListener(this, config, storage), this);
        getServer().getPluginManager().registerEvents(
                new InventoryListener(this, config, storage, itemFilter, transport, notificationService, guiManager), this);
        getServer().getPluginManager().registerEvents(
                new PlayerJoinListener(this, notificationService, mailboxService), this);

        long interval = 20L * config.getPollIntervalSeconds();
        this.deliveryTaskId = getServer().getScheduler()
                .runTaskTimerAsynchronously(this,
                        new DeliveryTask(this, config, storage, guiManager, notificationService, 64), interval, interval)
                .getTaskId();

        this.notificationTaskId = getServer().getScheduler()
                .runTaskTimerAsynchronously(this,
                        new NotificationTask(this, notificationService), 100L, 100L)
                .getTaskId();

        startApi();

        getLogger().info("Yizhan 已启用, server-id=" + config.getServerId()
                + ", 轮询间隔=" + config.getPollIntervalSeconds() + "s"
                + ", 默认缓冲=" + config.getDefaultBufferSeconds() + "s"
                + ", debug=" + config.isDebug());
        logItemFilter();
    }

    @Override
    public void onDisable() {
        stopApi();
        if (deliveryTaskId != -1) {
            getServer().getScheduler().cancelTask(deliveryTaskId);
            deliveryTaskId = -1;
        }
        if (notificationTaskId != -1) {
            getServer().getScheduler().cancelTask(notificationTaskId);
            notificationTaskId = -1;
        }
        if (storage != null) {
            storage.close();
            storage = null;
        }
        getLogger().info("Yizhan 已禁用");
    }

    public void reload() {
        reloadConfig();
        config.load(getConfig());
        stopApi();
        startApi();
        this.linkGuard = new com.azadkuu.yizhan.util.LinkGuard(config.getLinkWhitelist());
        getLogger().info("配置已重载, debug=" + config.isDebug()
                + ", 链接白名单=" + config.getLinkWhitelist());
        logItemFilter();
    }

    public com.azadkuu.yizhan.util.LinkGuard getLinkGuard() {
        return linkGuard;
    }

    /** 只在 api.enabled=true 时启动；端口/密钥都在 config.yml 里，日志不打印密钥。 */
    private void startApi() {
        if (!config.isApiEnabled() || apiServer != null) {
            return;
        }
        ApiServer server = new ApiServer(this);
        try {
            server.start();
            this.apiServer = server.isRunning() ? server : null;
        } catch (Exception ex) {
            getLogger().warning("API 启动失败: " + ex.getMessage());
            this.apiServer = null;
        }
    }

    private void stopApi() {
        if (apiServer != null) {
            apiServer.stop();
            apiServer = null;
        }
    }

    public ApiServer getApiServer() {
        return apiServer;
    }

    private void logItemFilter() {
        getLogger().info("物品过滤配置: namespaces=" + config.getBlockedNamespaces()
                + ", keys=" + config.getBlockedKeys()
                + ", block-custom-model-data=" + config.isBlockCustomModelData());
    }

    public PluginConfig getPluginConfig() {
        return config;
    }

    public Storage getStorage() {
        return storage;
    }

    public MailboxService getMailboxService() {
        return mailboxService;
    }

    public GuiManager getGuiManager() {
        return guiManager;
    }
}
