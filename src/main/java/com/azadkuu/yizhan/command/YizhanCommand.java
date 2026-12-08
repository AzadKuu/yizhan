package com.azadkuu.yizhan.command;

import com.azadkuu.yizhan.YizhanPlugin;
import com.azadkuu.yizhan.config.PluginConfig;
import com.azadkuu.yizhan.gui.GuiManager;
import com.azadkuu.yizhan.model.Gift;
import com.azadkuu.yizhan.model.MailboxBlock;
import com.azadkuu.yizhan.model.Route;
import com.azadkuu.yizhan.model.Shipment;
import com.azadkuu.yizhan.model.Station;
import com.azadkuu.yizhan.model.StationMode;
import com.azadkuu.yizhan.service.ItemFilter;
import com.azadkuu.yizhan.service.MailboxService;
import com.azadkuu.yizhan.service.TransportService;
import com.azadkuu.yizhan.storage.Storage;
import com.azadkuu.yizhan.util.GiftRules;
import com.azadkuu.yizhan.util.ItemSerializer;
import com.azadkuu.yizhan.util.Msg;
import com.azadkuu.yizhan.util.VideoCardTitles;
import com.azadkuu.yizhan.util.VideoCards;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

public class YizhanCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUB_COMMANDS = Arrays.asList(
            "bind", "unbind", "setname", "route", "fee", "buffer", "open", "list", "info", "mail", "mailbox", "dailyreward",
            "gift", "video",
            "reload", "debugitem", "debugpdc", "help");

    private final YizhanPlugin plugin;
    private final PluginConfig config;
    private final Storage storage;
    private final TransportService transport;
    private final GuiManager guiManager;
    private final ItemFilter itemFilter;
    private final MailboxService mailboxService;

    public YizhanCommand(YizhanPlugin plugin, PluginConfig config, Storage storage, TransportService transport,
                         GuiManager guiManager, ItemFilter itemFilter, MailboxService mailboxService) {
        this.plugin = plugin;
        this.config = config;
        this.storage = storage;
        this.transport = transport;
        this.guiManager = guiManager;
        this.itemFilter = itemFilter;
        this.mailboxService = mailboxService;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            help(sender);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "bind" -> bind(sender, args);
            case "unbind" -> unbind(sender, args);
            case "setname" -> setname(sender, args);
            case "route" -> route(sender, args);
            case "fee" -> fee(sender, args);
            case "buffer" -> buffer(sender, args);
            case "open" -> open(sender, args);
            case "list" -> list(sender);
            case "info" -> info(sender, args);
            case "mail" -> mail(sender, args);
            case "mailbox" -> mailbox(sender, args);
            case "video" -> video(sender, args);
            case "dailyreward" -> dailyReward(sender, args);
            case "item" -> item(sender, args);
            case "gift" -> gift(sender, args);
            case "discarded" -> discarded(sender);
            case "debugitem" -> debugItem(sender);
            case "debugpdc" -> debugPdc(sender);
            case "reload" -> reload(sender);
            default -> help(sender);
        }
        return true;
    }

    private void bind(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (!player.hasPermission("yizhan.bind")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz bind <名称> <send|receive|both> [昵称]");
            return;
        }
        String name = args[1];
        if (!isValidName(name)) {
            Msg.send(sender, config.getPrefix(), "&c名称只能包含字母、数字、下划线和短横线，长度 1-32");
            return;
        }
        StationMode mode = StationMode.parse(args[2]);
        if (mode == null) {
            Msg.send(sender, config.getPrefix(), "&c模式只能是 send、receive 或 both");
            return;
        }
        String title = name;
        if (args.length > 3) {
            StringBuilder sb = new StringBuilder();
            for (int i = 3; i < args.length; i++) {
                if (i > 3) {
                    sb.append(' ');
                }
                sb.append(args[i]);
            }
            title = sb.toString();
        }
        if (storage.getStation(name) != null) {
            Msg.send(sender, config.getPrefix(), "&c驿站 &f" + name + " &c早就有了，换个名字吧！");
            return;
        }
        Block block = player.getTargetBlockExact(6);
        if (block == null) {
            Msg.send(sender, config.getPrefix(), "&c请把准星对准一个方块（6 格以内）");
            return;
        }
        Station occupied = storage.getStationAt(config.getServerId(), block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ());
        if (occupied != null) {
            Msg.send(sender, config.getPrefix(), "&c这个位置已经被驿站 &f" + occupied.getId() + " &c占了");
            return;
        }
        Station station = new Station(name);
        station.setServerId(config.getServerId());
        station.setWorld(block.getWorld().getName());
        station.setX(block.getX());
        station.setY(block.getY());
        station.setZ(block.getZ());
        station.setMode(mode);
        station.setTitle(title);
        station.setSize(config.getDefaultStationSize());
        station.setBufferSeconds(null);
        storage.saveStation(station);
        Msg.send(sender, config.getPrefix(), "&a驿站 &f" + name + " &a绑定成功！模式 &f" + mode.name().toLowerCase(Locale.ROOT)
                + " &a位置 &f" + block.getWorld().getName() + " " + block.getX() + "," + block.getY() + "," + block.getZ());
    }

    private void setname(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.bind")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz setname <驿站ID> <昵称>");
            return;
        }
        String stationId = args[1];
        Station station = storage.getStation(stationId);
        if (station == null) {
            Msg.send(sender, config.getPrefix(), "&c驿站 &f" + stationId + " &c不存在");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 2; i < args.length; i++) {
            if (i > 2) {
                sb.append(' ');
            }
            sb.append(args[i]);
        }
        String newTitle = sb.toString();
        station.setTitle(newTitle);
        storage.saveStation(station);
        Msg.send(sender, config.getPrefix(), "&a驿站 &f" + stationId + " &a的昵称已设为 &r" + newTitle);
    }

    private void unbind(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 2) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz unbind <驿站ID> [--force]");
            return;
        }
        String stationId = args[1];
        boolean force = args.length >= 3 && args[2].equalsIgnoreCase("--force");
        Station station = storage.getStation(stationId);
        if (station == null) {
            Msg.send(sender, config.getPrefix(), "&c驿站 &f" + stationId + " &c不存在");
            return;
        }
        int stacks = storage.countStationStacks(stationId);
        int routes = storage.countRoutesAt(stationId);
        List<Shipment> inTransitTo = storage.listInTransitTo(stationId);
        List<Shipment> inTransitFrom = storage.listInTransitFrom(stationId);
        if (!force && (stacks > 0 || routes > 0 || !inTransitTo.isEmpty() || !inTransitFrom.isEmpty())) {
            Msg.send(sender, config.getPrefix(), "&c没删：&f" + stationId + " &c还有 &f" + stacks + " &c堆货物、&f"
                    + routes + " &c条路由、&f" + (inTransitTo.size() + inTransitFrom.size()) + " &c个在途快件");
            Msg.send(sender, config.getPrefix(),
                    "&7确认要把这些一起清掉，再执行 &f/yz unbind " + stationId + " --force");
            return;
        }
        int discarded = 0;
        for (Shipment shipment : inTransitTo) {
            if (storage.discardShipment(shipment.getId())) {
                discarded++;
            }
        }
        for (Shipment shipment : inTransitFrom) {
            if (storage.discardShipment(shipment.getId())) {
                discarded++;
            }
        }
        int routesDeleted = 0;
        if (force) {
            routesDeleted = storage.deleteRoutesAt(stationId);
        }
        storage.deleteStation(stationId);
        if (force) {
            Msg.send(sender, config.getPrefix(), "&a已强制删除驿站 &f" + stationId + " &7（清掉 &f" + stacks
                    + " &7堆货物、&f" + routesDeleted + " &7条路由、&f" + discarded + " &7个在途快件）");
        } else {
            Msg.send(sender, config.getPrefix(), "&a已删除驿站 &f" + stationId);
        }
    }

    private void route(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.route")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz route <起点> <终点> [缓冲秒] [快递费]");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz route remove <起点> <终点>");
            return;
        }
        if (args[1].equalsIgnoreCase("remove")) {
            if (args.length < 4) {
                Msg.send(sender, config.getPrefix(), "&7用法: &f/yz route remove <起点> <终点>");
                return;
            }
            storage.deleteRoute(args[2], args[3]);
            Msg.send(sender, config.getPrefix(), "&a已删除路由 &f" + args[2] + " &7-> &f" + args[3]);
            return;
        }
        String from = args[1];
        String to = args[2];
        Station fromStation = storage.getStation(from);
        Station toStation = storage.getStation(to);
        if (fromStation == null) {
            Msg.send(sender, config.getPrefix(), "&c起点驿站 &f" + from + " &c不存在");
            return;
        }
        if (toStation == null) {
            Msg.send(sender, config.getPrefix(), "&c终点驿站 &f" + to + " &c不存在");
            return;
        }
        if (!fromStation.getMode().canSend()) {
            Msg.send(sender, config.getPrefix(), "&c起点驿站 &f" + from + " &c不支持发货");
            return;
        }
        if (!toStation.getMode().canReceive()) {
            Msg.send(sender, config.getPrefix(), "&c终点驿站 &f" + to + " &c不支持收货");
            return;
        }
        Route existing = storage.getRoute(from, to);
        Integer seconds = existing == null ? null : existing.getBufferSeconds();
        if (args.length >= 4) {
            try {
                seconds = Integer.parseInt(args[3]);
            } catch (NumberFormatException ex) {
                Msg.send(sender, config.getPrefix(), "&c缓冲时间必须是整数秒");
                return;
            }
            if (seconds < 0) {
                Msg.send(sender, config.getPrefix(), "&c缓冲时间不能为负数");
                return;
            }
        }
        int fee = existing == null ? 0 : existing.getFee();
        if (args.length >= 5) {
            try {
                fee = Integer.parseInt(args[4]);
            } catch (NumberFormatException ex) {
                Msg.send(sender, config.getPrefix(), "&c快递费必须是整数");
                return;
            }
            if (fee < 0) {
                Msg.send(sender, config.getPrefix(), "&c快递费不能为负数");
                return;
            }
        }
        Route route = new Route();
        route.setFromStation(from);
        route.setToStation(to);
        route.setBufferSeconds(seconds);
        route.setEnabled(true);
        route.setFee(fee);
        storage.saveRoute(route);
        int effective = transport.resolveBufferSeconds(route, fromStation);
        Msg.send(sender, config.getPrefix(), "&a已保存路由 &f" + from + " &7-> &f" + to
                + " &a缓冲 &f" + guiManager.formatSeconds(effective)
                + " &a快递费 &f" + (fee > 0 ? fee + " " + config.getCurrencyName() : "无"));
    }

    private void fee(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.route")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 4) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz fee <起点> <终点> <数量>");
            return;
        }
        Route route = storage.getRoute(args[1], args[2]);
        if (route == null) {
            Msg.send(sender, config.getPrefix(), "&c路由 &f" + args[1] + " &7-> &f" + args[2] + " &c不存在");
            return;
        }
        int fee;
        try {
            fee = Integer.parseInt(args[3]);
        } catch (NumberFormatException ex) {
            Msg.send(sender, config.getPrefix(), "&c快递费必须是整数");
            return;
        }
        if (fee < 0) {
            Msg.send(sender, config.getPrefix(), "&c快递费不能为负数");
            return;
        }
        route.setFee(fee);
        storage.saveRoute(route);
        Msg.send(sender, config.getPrefix(), "&a路由 &f" + args[1] + " &7-> &f" + args[2]
                + " &a的快递费已设为 &f" + (fee > 0 ? fee + " " + config.getCurrencyName() : "无"));
    }

    /** 返回 null 表示这块方块可以绑；否则返回给玩家看的拒绝原因。 */
    private String mailboxBindProblem(Block block, UUID target) {
        String type = block.getType().name();
        List<String> allowed = config.getMailboxAllowedBlocks();
        boolean typeOk = false;
        for (String candidate : allowed) {
            if (candidate.equalsIgnoreCase(type)
                    || ("SHULKER_BOX".equalsIgnoreCase(candidate) && type.endsWith("_SHULKER_BOX"))) {
                typeOk = true;
                break;
            }
        }
        if (!typeOk) {
            return "&c这块方块不能当邮箱用，请用 &f" + String.join(" / ", allowed) + " &c之类的容器方块";
        }
        String world = block.getWorld().getName();
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();
        if (storage.getStationAt(config.getServerId(), world, x, y, z) != null) {
            return "&c这块是驿站方块，不能当邮箱用";
        }
        MailboxBlock publicBlock = storage.getPublicMailboxBlock(config.getServerId());
        if (publicBlock != null && publicBlock.world().equals(world)
                && publicBlock.x() == x && publicBlock.y() == y && publicBlock.z() == z) {
            return "&c这块是本服公共邮箱方块，不能占成私人邮箱";
        }
        for (UUID owner : storage.findMailboxOwners(config.getServerId(), world, x, y, z)) {
            if (owner.equals(target)) {
                continue;
            }
            String name = Bukkit.getOfflinePlayer(owner).getName();
            if (name == null || name.isBlank()) {
                name = owner.toString().substring(0, 8);
            }
            return "&c这块方块已经是 &f" + name + " &c的邮箱了，换一块吧";
        }
        return null;
    }

    private void mailbox(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (!player.hasPermission("yizhan.mail")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 2) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mailbox bind [玩家] &7绑定准星方块为邮箱");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mailbox unbind [玩家] &7解除绑定");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mailbox info [玩家] &7查看当前绑定");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mailbox public <bind|unbind|info> &7设置本服公共邮箱方块");
            Msg.send(sender, config.getPrefix(), "&7带玩家名或 public 需要 &fyizhan.admin");
            return;
        }
        if (args[1].equalsIgnoreCase("public")) {
            publicMailbox(player, args);
            return;
        }
        boolean self = args.length < 3;
        UUID target = player.getUniqueId();
        String targetName = player.getName();
        if (!self) {
            if (!player.hasPermission("yizhan.admin")) {
                Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
                return;
            }
            target = resolveTarget(args[2]);
            if (target == null) {
                Msg.send(sender, config.getPrefix(), "&c找不到玩家 &f" + args[2]);
                return;
            }
            targetName = args[2];
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "bind" -> {
                Block block = player.getTargetBlockExact(6);
                if (block == null) {
                    Msg.send(sender, config.getPrefix(), "&c请把准星对准一个方块（6 格以内）");
                    return;
                }
                String problem = mailboxBindProblem(block, target);
                if (problem != null) {
                    Msg.send(sender, config.getPrefix(), problem);
                    return;
                }
                storage.savePlayerMailboxBlock(target, config.getServerId(),
                        block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
                String pos = block.getWorld().getName() + " " + block.getX() + "," + block.getY() + "," + block.getZ();
                if (self) {
                    Msg.send(sender, config.getPrefix(), "&a搞定！&f" + pos + " &a就是你的邮箱方块了，右键即可打开邮箱");
                } else {
                    Msg.send(sender, config.getPrefix(), "&a已把 &f" + pos + " &a设为 &f" + targetName + " &a的邮箱方块");
                    notifyTarget(target, "&a管理员帮你把 &f" + pos + " &a设成了你的邮箱方块，右键即可打开邮箱");
                }
            }
            case "unbind" -> {
                if (storage.deletePlayerMailboxBlock(target, config.getServerId())) {
                    if (self) {
                        Msg.send(sender, config.getPrefix(), "&a邮箱方块已经解绑啦！&7（方块现在可以正常挖掉了）");
                    } else {
                        Msg.send(sender, config.getPrefix(), "&a已解除 &f" + targetName + " &a的邮箱方块绑定&7（方块现在可以正常挖掉了）");
                    }
                } else {
                    Msg.send(sender, config.getPrefix(), self ? "&7你尚未绑定邮箱方块" : "&7" + targetName + " 尚未绑定邮箱方块");
                }
            }
            case "info" -> {
                MailboxBlock bound = storage.getPlayerMailboxBlock(target, config.getServerId());
                if (bound == null) {
                    Msg.send(sender, config.getPrefix(), self
                            ? "&7你还没绑定邮箱方块哦，用 &f/yz mailbox bind &7试试"
                            : "&7" + targetName + " 还没绑定邮箱方块");
                } else {
                    String pos = bound.world() + " " + bound.x() + "," + bound.y() + "," + bound.z();
                    Msg.send(sender, config.getPrefix(), self
                            ? "&a你的邮箱方块在这里: &f" + pos
                            : "&a" + targetName + " 的邮箱方块: &f" + pos);
                }
            }
            default -> Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mailbox <bind|unbind|info> [玩家] &7或 &f/yz mailbox public <bind|unbind|info>");
        }
    }

    private void publicMailbox(Player player, String[] args) {
        if (!player.hasPermission("yizhan.admin")) {
            Msg.send(player, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(player, config.getPrefix(), "&7用法: &f/yz mailbox public <bind|unbind|info>");
            return;
        }
        switch (args[2].toLowerCase(Locale.ROOT)) {
            case "bind" -> {
                Block block = player.getTargetBlockExact(6);
                if (block == null) {
                    Msg.send(player, config.getPrefix(), "&c请把准星对准一个方块（6 格以内）");
                    return;
                }
                storage.savePublicMailboxBlock(config.getServerId(),
                        block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
                Msg.send(player, config.getPrefix(), "&a本服公共邮箱方块已设为 &f" + block.getWorld().getName() + " "
                        + block.getX() + "," + block.getY() + "," + block.getZ()
                        + " &7（谁右键它都会打开自己的邮箱，每台子服各自设置一个）");
            }
            case "unbind" -> {
                if (storage.deletePublicMailboxBlock(config.getServerId())) {
                    Msg.send(player, config.getPrefix(), "&a本服公共邮箱方块已解除&7（方块现在可以正常挖掉了）");
                } else {
                    Msg.send(player, config.getPrefix(), "&7本服还没有设置公共邮箱方块");
                }
            }
            case "info" -> {
                MailboxBlock bound = storage.getPublicMailboxBlock(config.getServerId());
                if (bound == null) {
                    Msg.send(player, config.getPrefix(), "&7本服还没有设置公共邮箱方块");
                } else {
                    Msg.send(player, config.getPrefix(), "&a本服公共邮箱方块: &f" + bound.world() + " "
                            + bound.x() + "," + bound.y() + "," + bound.z());
                }
            }
            default -> Msg.send(player, config.getPrefix(), "&7用法: &f/yz mailbox public <bind|unbind|info>");
        }
    }

    private UUID resolveTarget(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return offline.hasPlayedBefore() ? offline.getUniqueId() : null;
    }

    private void notifyTarget(UUID uuid, String message) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            Msg.send(online, config.getPrefix(), message);
        }
    }
    private void dailyReward(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 2) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz dailyreward add &7把主手物品登记为每日奖励");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz dailyreward list &7查看已登记的每日奖励");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz dailyreward remove <槽位> &7移除某项奖励");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz dailyreward clear &7清空全部登记");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> dailyRewardAdd(sender);
            case "list" -> dailyRewardList(sender);
            case "remove" -> dailyRewardRemove(sender, args);
            case "clear" -> dailyRewardClear(sender);
            default -> {
                Msg.send(sender, config.getPrefix(), "&7用法: &f/yz dailyreward <add|list|remove|clear>");
            }
        }
    }

    private void dailyRewardAdd(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand == null || hand.getType().isAir()) {
            Msg.send(sender, config.getPrefix(), "&c主手没有物品，请手持要每天发放的物品再执行");
            return;
        }
        ItemStack template = hand.clone();
        String label = describeItem(template);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                Map<Integer, ItemStack> items = storage.loadDailyRewardItems();
                int slot = 0;
                while (items.containsKey(slot)) {
                    slot++;
                }
                items.put(slot, template);
                storage.saveDailyRewardItems(items);
                int total = items.size();
                int assignedSlot = slot;
                Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(),
                        "&a已登记每日奖励 &f" + label + " &7(槽位 &f" + assignedSlot + "&7)，共 &f" + total + " &7项"));
            } catch (RuntimeException ex) {
                String message = ex.getMessage();
                Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(),
                        "&c登记失败: " + message));
            }
        });
    }

    private void dailyRewardList(CommandSender sender) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<Integer, ItemStack> items;
            try {
                items = storage.loadDailyRewardItems();
            } catch (RuntimeException ex) {
                String message = ex.getMessage();
                Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(),
                        "&c读取失败: " + message));
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                Msg.send(sender, config.getPrefix(), "&6每日奖励登记物品 &7(共 &f" + items.size() + " &7项)");
                if (items.isEmpty()) {
                    Msg.send(sender, config.getPrefix(), "&7暂无登记，手持物品执行 &f/yz dailyreward add");
                } else {
                    for (Map.Entry<Integer, ItemStack> entry : items.entrySet()) {
                        Msg.send(sender, config.getPrefix(), "&f#" + entry.getKey() + " &7"
                                + describeItem(entry.getValue()));
                    }
                }
                Msg.send(sender, config.getPrefix(), "&7配置原版材质 &f" + config.getDailyRewardItems().size()
                        + " &7项 &8| &7功能开关: " + (config.isDailyRewardEnabled() ? "&a开启" : "&c关闭"));
            });
        });
    }

    private void dailyRewardRemove(CommandSender sender, String[] args) {
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz dailyreward remove <槽位>");
            return;
        }
        int slot;
        try {
            slot = Integer.parseInt(args[2]);
        } catch (NumberFormatException ex) {
            Msg.send(sender, config.getPrefix(), "&c槽位必须是整数");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                Map<Integer, ItemStack> items = storage.loadDailyRewardItems();
                ItemStack removed = items.remove(slot);
                if (removed == null) {
                    Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(),
                            "&c槽位 &f" + slot + " &c没有登记物品"));
                    return;
                }
                storage.saveDailyRewardItems(items);
                String label = describeItem(removed);
                int total = items.size();
                Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(),
                        "&a已移除 &f" + label + " &7(槽位 &f" + slot + "&7)，剩余 &f" + total + " &7项"));
            } catch (RuntimeException ex) {
                String message = ex.getMessage();
                Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(),
                        "&c移除失败: " + message));
            }
        });
    }

    private void dailyRewardClear(CommandSender sender) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                storage.saveDailyRewardItems(new TreeMap<>());
                Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(),
                        "&a已清空全部登记的每日奖励物品"));
            } catch (RuntimeException ex) {
                String message = ex.getMessage();
                Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(),
                        "&c清空失败: " + message));
            }
        });
    }

    private String describeItem(ItemStack item) {
        StringBuilder sb = new StringBuilder(item.getType().name().toLowerCase(Locale.ROOT));
        sb.append(" x").append(item.getAmount());
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            Component display = meta.displayName();
            if (display != null) {
                sb.append(" (").append(PlainTextComponentSerializer.plainText().serialize(display)).append(")");
            }
        }
        return sb.toString();
    }

    /**
     * /video [玩家] <链接>：做一张一次性视频卡。
     * 不写玩家就给自己；写玩家就静默塞进对方邮箱。
     */
    public boolean video(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return true;
        }
        if (!config.isVideoCardEnabled()) {
            Msg.send(sender, config.getPrefix(), "&7视频卡功能已关闭");
            return true;
        }
        if (!player.hasPermission("yizhan.video")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return true;
        }
        if (args.length < 1 || args.length > 2) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/video <链接> &7自己做一张，或 &f/video <玩家> <链接> &7塞给对方");
            return true;
        }
        String targetName = args.length == 2 ? args[0] : null;
        String rawUrl = args.length == 2 ? args[1] : args[0];
        String url = plugin.getLinkGuard().firstAllowedUrl(rawUrl);
        if (url == null) {
            Msg.send(sender, config.getPrefix(), "&c这个链接不在白名单里（只认 B 站：bilibili.com / b23.tv / bili2233.cn）");
            return true;
        }
        UUID targetId = player.getUniqueId();
        if (targetName != null) {
            UUID resolved = resolveUuid(targetName);
            if (resolved == null) {
                Msg.send(sender, config.getPrefix(), config.getPlayerNotFoundMessage().replace("%player%", targetName));
                return true;
            }
            targetId = resolved;
        }
        UUID finalTarget = targetId;
        long since = System.currentTimeMillis() - 3600_000L;
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                int made = storage.countVideoCardsSince(player.getUniqueId(), since);
                if (made >= config.getVideoCardMaxPerHour()) {
                    Bukkit.getScheduler().runTask(plugin, () -> Msg.send(player, config.getPrefix(),
                            "&7一小时最多做 " + config.getVideoCardMaxPerHour() + " 张视频卡，歇会儿吧～"));
                    return;
                }
                String title = VideoCardTitles.fetch(url);
                String finalTitle = title == null || title.isBlank() ? "视频链接" : title;
                long cardId = storage.createVideoCard(finalTarget, config.getServerId(), url, finalTitle);
                Bukkit.getScheduler().runTask(plugin,
                        () -> deliverVideoCard(player, finalTarget, cardId, finalTitle, url));
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("视频卡生成失败: " + ex.getMessage());
                Bukkit.getScheduler().runTask(plugin, () -> Msg.send(player, config.getPrefix(),
                        "&c视频卡生成失败：" + ex.getMessage()));
            }
        });
        return true;
    }

    private void deliverVideoCard(Player sender, UUID targetId, long cardId, String title, String url) {
        if (!sender.isOnline()) {
            return;
        }
        ItemStack card = VideoCards.create(plugin, cardId, title);
        if (targetId.equals(sender.getUniqueId())) {
            Map<Integer, ItemStack> left = sender.getInventory().addItem(card);
            left.values().forEach(rest -> sender.getWorld().dropItemNaturally(sender.getLocation(), rest));
            Msg.send(sender, config.getPrefix(), "&a做好了一张视频卡 &7· &f" + title
                    + " &7（右键打开，用一次就没了）");
            return;
        }
        String targetName = Bukkit.getOfflinePlayer(targetId).getName();
        mailboxService.deliver(targetId, List.of(card),
                config.getVideoCardReceivedFromMessage().replace("%player%", sender.getName()));
        Msg.send(sender, config.getPrefix(), "&a视频卡已经塞进 &f"
                + (targetName == null ? "对方" : targetName) + " &a的邮箱了");
    }

    private void mail(CommandSender sender, String[] args) {
        if (args.length < 2) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mail send <玩家> [数量] &7把主手物品发到对方邮箱");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mail give <玩家> <物品ID> <数量> [消息]");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "send" -> mailSend(sender, args);
            case "give" -> mailGive(sender, args);
            default -> {
                Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mail send <玩家> [数量]");
                Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mail give <玩家> <物品ID> <数量> [消息]");
            }
        }
    }

    private void mailSend(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.mail.send")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mail send <玩家> [数量]");
            return;
        }
        UUID target = resolveUuid(args[2]);
        if (target == null) {
            Msg.send(sender, config.getPrefix(), config.getPlayerNotFoundMessage().replace("%player%", args[2]));
            return;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand == null || hand.getType().isAir()) {
            Msg.send(sender, config.getPrefix(), config.getNoItemInHandMessage());
            return;
        }
        int amount = hand.getAmount();
        if (args.length >= 4) {
            try {
                amount = Integer.parseInt(args[3]);
            } catch (NumberFormatException ex) {
                Msg.send(sender, config.getPrefix(), config.getAmountInvalidMessage());
                return;
            }
            if (amount < 1) {
                Msg.send(sender, config.getPrefix(), config.getAmountPositiveMessage());
                return;
            }
            amount = Math.min(amount, hand.getAmount());
        }
        ItemStack send = hand.clone();
        send.setAmount(amount);
        int remain = hand.getAmount() - amount;
        if (remain <= 0) {
            player.getInventory().setItemInMainHand(null);
        } else {
            ItemStack back = hand.clone();
            back.setAmount(remain);
            player.getInventory().setItemInMainHand(back);
        }
        String displayName;
        if (send.hasItemMeta() && send.getItemMeta().hasDisplayName()) {
            displayName = send.getItemMeta().getDisplayName().replace('\u00A7', '&');
        } else {
            displayName = send.getType().name().toLowerCase(Locale.ROOT);
        }
        mailboxService.deliver(target, List.of(send),
                config.getMailReceivedFromMessage()
                        .replace("%amount%", String.valueOf(amount))
                        .replace("%item%", displayName)
                        .replace("%sender%", player.getName()));
        Msg.send(sender, config.getPrefix(), config.getMailSentMessage()
                .replace("%amount%", String.valueOf(amount))
                .replace("%item%", displayName)
                .replace("%target%", args[2]));
    }

    private void mailGive(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.mail.send")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 5) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz mail give <玩家> <物品ID> <数量> [消息]");
            return;
        }
        UUID target = resolveUuid(args[2]);
        if (target == null) {
            Msg.send(sender, config.getPrefix(), config.getPlayerNotFoundMessage().replace("%player%", args[2]));
            return;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[4]);
        } catch (NumberFormatException ex) {
            Msg.send(sender, config.getPrefix(), config.getAmountInvalidMessage());
            return;
        }
        if (amount < 1) {
            Msg.send(sender, config.getPrefix(), config.getAmountPositiveMessage());
            return;
        }
        String customMessage = null;
        if (args.length > 5) {
            StringBuilder sb = new StringBuilder();
            for (int i = 5; i < args.length; i++) {
                if (i > 5) {
                    sb.append(' ');
                }
                sb.append(args[i]);
            }
            customMessage = sb.toString();
        }
        ItemStack template = storage.getItemTemplate(args[3]);
        if (template != null) {
            int max = Math.max(1, template.getMaxStackSize());
            int remaining = amount;
            List<ItemStack> templateItems = new ArrayList<>();
            while (remaining > 0) {
                int n = Math.min(max, remaining);
                ItemStack copy = template.clone();
                copy.setAmount(n);
                templateItems.add(copy);
                remaining -= n;
            }
            String displayName = args[3];
            if (template.hasItemMeta() && template.getItemMeta().hasDisplayName()) {
                displayName = template.getItemMeta().getDisplayName().replace('\u00A7', '&');
            }
            String notifyMsg = customMessage != null ? customMessage : config.getMailReceivedMessage();
            mailboxService.deliver(target, templateItems, notifyMsg
                    .replace("%amount%", String.valueOf(amount))
                    .replace("%item%", displayName));
            Msg.send(sender, config.getPrefix(), config.getMailSentMessage()
                    .replace("%amount%", String.valueOf(amount))
                    .replace("%item%", displayName)
                    .replace("%target%", args[2]));
            return;
        }
        Material material = Material.matchMaterial(args[3]);
        if (material == null || material.isAir()) {
            Msg.send(sender, config.getPrefix(), config.getItemInvalidMessage().replace("%item%", args[3]));
            return;
        }
        List<ItemStack> items = buildStacks(material, amount);
        String matName = material.name().toLowerCase(Locale.ROOT);
        String notifyMsg = customMessage != null ? customMessage : config.getMailReceivedMessage();
        mailboxService.deliver(target, items, notifyMsg
                .replace("%amount%", String.valueOf(amount))
                .replace("%item%", matName));
        Msg.send(sender, config.getPrefix(), config.getMailSentMessage()
                .replace("%amount%", String.valueOf(amount))
                .replace("%item%", matName)
                .replace("%target%", args[2]));
    }

    @SuppressWarnings("deprecation")
    private UUID resolveUuid(String input) {
        try {
            return UUID.fromString(input);
        } catch (IllegalArgumentException ignored) {
        }
        Player online = Bukkit.getPlayerExact(input);
        if (online != null) {
            return online.getUniqueId();
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(input);
        if (offline.hasPlayedBefore() || offline.isOnline()) {
            return offline.getUniqueId();
        }
        return null;
    }

    private List<ItemStack> buildStacks(Material material, int amount) {
        List<ItemStack> out = new ArrayList<>();
        int max = Math.max(1, material.getMaxStackSize());
        int remaining = amount;
        while (remaining > 0) {
            int take = Math.min(remaining, max);
            out.add(new ItemStack(material, take));
            remaining -= take;
        }
        return out;
    }

    private void buffer(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.route")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz buffer <驿站> <秒>");
            return;
        }
        Station station = storage.getStation(args[1]);
        if (station == null) {
            Msg.send(sender, config.getPrefix(), "&c驿站 &f" + args[1] + " &c不存在");
            return;
        }
        int seconds;
        try {
            seconds = Integer.parseInt(args[2]);
        } catch (NumberFormatException ex) {
            Msg.send(sender, config.getPrefix(), "&c缓冲时间必须是整数秒");
            return;
        }
        if (seconds < 0) {
            Msg.send(sender, config.getPrefix(), "&c缓冲时间不能为负数");
            return;
        }
        station.setBufferSeconds(seconds);
        storage.saveStation(station);
        Msg.send(sender, config.getPrefix(), "&a驿站 &f" + station.getId() + " &a的缓冲时间已设为 &f" + guiManager.formatSeconds(seconds));
    }

    private void open(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (!player.hasPermission("yizhan.open")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 2) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz open <名称>");
            return;
        }
        Station station = storage.getStation(args[1]);
        if (station == null) {
            Msg.send(sender, config.getPrefix(), "&c驿站 &f" + args[1] + " &c不存在");
            return;
        }
        guiManager.open(player, station);
    }

    private void list(CommandSender sender) {
        List<Station> stations = storage.listStations();
        Msg.send(sender, config.getPrefix(), "&7共有 &f" + stations.size() + " &7个驿站");
        for (Station station : stations) {
            String display = station.getId().equals(station.getTitle()) ? station.getId() : station.getId() + " &7(" + station.getTitle() + "&7)";
            Msg.send(sender, config.getPrefix(), "&f" + display + " &7[" + station.getMode().name().toLowerCase(Locale.ROOT)
                    + "] &7" + station.getServerId() + " " + station.getWorld() + " "
                    + station.getX() + "," + station.getY() + "," + station.getZ());
        }
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length < 2) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz info <名称>");
            return;
        }
        Station station = storage.getStation(args[1]);
        if (station == null) {
            Msg.send(sender, config.getPrefix(), "&c驿站 &f" + args[1] + " &c不存在");
            return;
        }
        int routes = storage.listRoutesFrom(station.getId()).size();
        Msg.send(sender, config.getPrefix(), "&6驿站 &f" + station.getId() + " &7昵称: &r" + station.getTitle());
        Msg.send(sender, config.getPrefix(), "&7类型: &f" + station.getMode().name().toLowerCase(Locale.ROOT)
                + " &7位置: &f" + station.getServerId() + " " + station.getWorld() + " "
                + station.getX() + "," + station.getY() + "," + station.getZ());
        Msg.send(sender, config.getPrefix(), "&7容量: &f" + station.getSize()
                + " &7缓冲: &f" + (station.getBufferSeconds() == null ? "默认" : guiManager.formatSeconds(station.getBufferSeconds()))
                + " &7发送路由: &f" + routes + " &7版本: &f" + station.getVersion());
    }

    @SuppressWarnings("deprecation")
    private void debugItem(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (!player.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType().isAir()) {
            Msg.send(sender, config.getPrefix(), "&7主手没有物品");
            return;
        }
        ItemMeta meta = item.getItemMeta();
        Msg.send(sender, config.getPrefix(), "&6物品诊断 &8[&fdebug=" + config.isDebug() + "&8]");
        Msg.send(sender, config.getPrefix(), "&7类型: &f" + item.getType().name());
        String name = "(无)";
        if (meta != null && meta.hasDisplayName()) {
            Component display = meta.displayName();
            if (display != null) {
                name = PlainTextComponentSerializer.plainText().serialize(display);
            }
        }
        Msg.send(sender, config.getPrefix(), "&7显示名: &f" + name);
        Msg.send(sender, config.getPrefix(), "&7自定义模型数据: &f"
                + (meta != null && meta.hasCustomModelData() ? String.valueOf(meta.getCustomModelData()) : "(无)"));
        int pdcCount = 0;
        if (meta != null) {
            List<NamespacedKey> pdcKeys = new ArrayList<>(meta.getPersistentDataContainer().getKeys());
            pdcCount = pdcKeys.size();
            if (pdcKeys.isEmpty()) {
                Msg.send(sender, config.getPrefix(), "&7PDC 键值: &8(无，原版物品或未使用 PDC)");
            } else {
                Msg.send(sender, config.getPrefix(), "&7PDC 键值 (&f" + pdcKeys.size() + "&7):");
                for (NamespacedKey key : pdcKeys) {
                    String value = meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
                    Msg.send(sender, config.getPrefix(), "  &8- &f" + key + " &7= &f"
                            + (value == null ? "(非字符串类型)" : "\"" + value + "\""));
                }
            }
        }
        Map<String, String> customData = itemFilter.parseCustomData(meta);
        if (customData.isEmpty()) {
            Msg.send(sender, config.getPrefix(), "&7custom_data 键值: &8(无)");
        } else {
            Msg.send(sender, config.getPrefix(), "&7custom_data 键值 (&f" + customData.size() + "&7):");
            for (Map.Entry<String, String> entry : customData.entrySet()) {
                Msg.send(sender, config.getPrefix(), "  &8- &f" + entry.getKey() + " &7= &f\""
                        + entry.getValue() + "\"");
            }
        }
        boolean blocked = itemFilter.isBlocked(item);
        Msg.send(sender, config.getPrefix(), blocked
                ? "&7判定结果: &c会被拦截，禁止运输"
                : "&7判定结果: &a允许运输");
        if (!blocked && pdcCount > 0) {
            Msg.send(sender, config.getPrefix(), "&7提示: 该物品含 PDC 但未被拦截，"
                    + "请把上方命名空间加入 &fitem-filter.blocked-namespaces");
        }
        Msg.send(sender, config.getPrefix(), "&7SNBT: &f" + (meta == null ? "(null)" : meta.getAsString()));

        plugin.getLogger().info("===== debugitem (" + player.getName() + ") =====");
        plugin.getLogger().info("类型: " + item.getType().name());
        plugin.getLogger().info("显示名: " + name);
        plugin.getLogger().info("自定义模型数据: " + (meta != null && meta.hasCustomModelData() ? meta.getCustomModelData() : "(无)"));
        if (meta != null) {
            for (NamespacedKey key : meta.getPersistentDataContainer().getKeys()) {
                String value = meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
                plugin.getLogger().info("PDC: " + key + " = " + (value == null ? "(非字符串类型)" : "\"" + value + "\""));
            }
        }
        for (Map.Entry<String, String> entry : customData.entrySet()) {
            plugin.getLogger().info("custom_data: " + entry.getKey() + " = \"" + entry.getValue() + "\"");
        }
        plugin.getLogger().info("判定结果: " + (blocked ? "会被拦截" : "允许运输"));
        plugin.getLogger().info("SNBT: " + (meta == null ? "(null)" : meta.getAsString()));
    }

    @SuppressWarnings("deprecation")
    private void debugPdc(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (!player.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType().isAir()) {
            Msg.send(sender, config.getPrefix(), "&7主手没有物品");
            return;
        }
        ItemStack copy = item.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta == null) {
            Msg.send(sender, config.getPrefix(), "&c该物品没有 ItemMeta");
            return;
        }
        NamespacedKey key = new NamespacedKey("nexo", "debug_key");
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, "test_value");
        copy.setItemMeta(meta);
        player.getInventory().setItemInMainHand(copy);
        Msg.send(sender, config.getPrefix(), "&a已用 Bukkit API 写入 PDC 键 &f" + key);
        Msg.send(sender, config.getPrefix(), "&7请执行 &f/data get entity @s SelectedItem &7查看 Paper 实际写出的 NBT 格式");
    }

    private void item(CommandSender sender, String[] args) {
        if (args.length < 2) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz item add <代号> &7手持物品登记为模板");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz item list &7列出已登记模板");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz item remove <代号> &7删除模板");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> itemAdd(sender, args);
            case "list" -> itemList(sender);
            case "remove" -> itemRemove(sender, args);
            default -> Msg.send(sender, config.getPrefix(), "&7用法: &f/yz item <add|list|remove>");
        }
    }

    private void itemAdd(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (!player.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz item add <代号>");
            return;
        }
        String code = args[2].toLowerCase(Locale.ROOT);
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType().isAir()) {
            Msg.send(sender, config.getPrefix(), config.getNoItemInHandMessage());
            return;
        }
        storage.saveItemTemplate(code, item.clone());
        Msg.send(sender, config.getPrefix(), "&a已登记物品模板 &f" + code);
    }

    private void itemList(CommandSender sender) {
        Map<String, ItemStack> templates = storage.listItemTemplates();
        if (templates.isEmpty()) {
            Msg.send(sender, config.getPrefix(), "&7暂无已登记的物品模板");
            return;
        }
        Msg.send(sender, config.getPrefix(), "&6已登记物品模板 (&f" + templates.size() + "&6):");
        for (Map.Entry<String, ItemStack> entry : templates.entrySet()) {
            Msg.send(sender, config.getPrefix(), "  &8- &f" + entry.getKey()
                    + " &7(" + entry.getValue().getType().name().toLowerCase(Locale.ROOT) + ")");
        }
    }

    private void itemRemove(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz item remove <代号>");
            return;
        }
        String code = args[2].toLowerCase(Locale.ROOT);
        if (storage.deleteItemTemplate(code)) {
            Msg.send(sender, config.getPrefix(), "&a已删除物品模板 &f" + code);
        } else {
            Msg.send(sender, config.getPrefix(), "&7不存在代号 &f" + code);
        }
    }


    // ------------------------------------------------------------ 礼物目录（/yz gift）

    private void gift(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        if (args.length < 2) {
            Msg.send(sender, config.getPrefix(),
                    "&7用法: &f/yz gift set <id> [显示名...] &7把主手物品设为礼物（覆盖旧的）");
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz gift add <id> &7把主手物品追加到该礼物");
            Msg.send(sender, config.getPrefix(),
                    "&7用法: &f/yz gift list &7| &f/yz gift info <id> &7| &f/yz gift remove <id>");
            Msg.send(sender, config.getPrefix(),
                    "&7用法: &f/yz gift give <玩家> <id> [份数] &7手动发放（走邮箱）");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "set" -> giftSet(sender, args);
            case "add" -> giftAdd(sender, args);
            case "list" -> giftList(sender);
            case "info" -> giftInfo(sender, args);
            case "remove" -> giftRemove(sender, args);
            case "give" -> giftGive(sender, args);
            default -> Msg.send(sender, config.getPrefix(),
                    "&7用法: &f/yz gift <set|add|list|info|remove|give>");
        }
    }

    /** 目录展示名：优先用物品自带的自定义名字，没有才退回礼物 id。 */
    private static String defaultGiftDisplay(ItemStack item, String fallback) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            Component name = meta.displayName();
            if (name != null) {
                String text = PlainTextComponentSerializer.plainText().serialize(name).trim();
                if (!text.isEmpty()) {
                    return text.length() > 128 ? text.substring(0, 128) : text;
                }
            }
        }
        return fallback;
    }

    private void giftSet(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz gift set <id> [显示名...]");
            return;
        }
        String giftId = args[2].toLowerCase(Locale.ROOT);
        ItemStack item = player.getInventory().getItemInMainHand();
        String error = GiftRules.checkItem(item.getType(), giftId, 0, config.getGiftMaxItems());
        if (error != null) {
            Msg.send(sender, config.getPrefix(), "&c" + error);
            return;
        }
        String display = args.length > 3
                ? String.join(" ", Arrays.copyOfRange(args, 3, args.length))
                : defaultGiftDisplay(item, giftId);
        if (display.length() > 128) {
            display = display.substring(0, 128);
        }
        boolean existed = storage.getGift(giftId) != null;
        if (!storage.saveGift(giftId, display, config.getServerId(), List.of(item.clone()),
                config.getGiftMaxItems())) {
            Msg.send(sender, config.getPrefix(), "&c保存失败：件数超过上限（&f" + config.getGiftMaxItems() + " &c件）");
            return;
        }
        Msg.send(sender, config.getPrefix(), "&a已" + (existed ? "覆盖" : "创建") + "礼物 &f" + giftId
                + " &7（1 件，物品已按原始字节存为快照）");
    }

    private void giftAdd(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz gift add <id>");
            return;
        }
        String giftId = args[2].toLowerCase(Locale.ROOT);
        if (!GiftRules.isValidId(giftId)) {
            Msg.send(sender, config.getPrefix(), "&c礼物 id 只能是 1-32 位小写字母、数字、下划线或短横线");
            return;
        }
        Gift gift = storage.getGift(giftId);
        if (gift == null) {
            Msg.send(sender, config.getPrefix(), "&7不存在礼物 &f" + giftId + "&7，先用 &f/yz gift set &7创建");
            return;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        String error = GiftRules.checkItem(item.getType(), giftId, gift.itemCount(),
                config.getGiftMaxItems());
        if (error != null) {
            Msg.send(sender, config.getPrefix(), "&c" + error);
            return;
        }
        if (!storage.addGiftItem(giftId, item.clone(), config.getGiftMaxItems())) {
            Msg.send(sender, config.getPrefix(), "&c追加失败：礼物可能刚被删除，或已达上限（&f"
                    + config.getGiftMaxItems() + " &c件）");
            return;
        }
        Msg.send(sender, config.getPrefix(), "&a已追加到礼物 &f" + giftId + " &7（现在 "
                + (gift.itemCount() + 1) + " 件）");
    }

    private void giftList(CommandSender sender) {
        List<Gift> gifts = storage.listGifts();
        if (gifts.isEmpty()) {
            Msg.send(sender, config.getPrefix(), "&7礼物目录为空，先拿好物品执行 &f/yz gift set <id>");
            return;
        }
        Msg.send(sender, config.getPrefix(), "&6礼物目录 (&f" + gifts.size() + "&6):");
        for (Gift gift : gifts) {
            Msg.send(sender, config.getPrefix(), "  &8- &f" + gift.id()
                    + " &7" + Msg.color(gift.display())
                    + " &8| &7" + gift.itemCount() + " 件 &8| &7首件 "
                    + firstGiftMaterial(gift.id()));
        }
    }

    private void giftInfo(CommandSender sender, String[] args) {
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz gift info <id>");
            return;
        }
        String giftId = args[2].toLowerCase(Locale.ROOT);
        Gift gift = storage.getGift(giftId);
        if (gift == null) {
            Msg.send(sender, config.getPrefix(), "&7不存在礼物 &f" + giftId);
            return;
        }
        Msg.send(sender, config.getPrefix(), "&6礼物 &f" + gift.id() + " &7显示名: "
                + Msg.color(gift.display()) + " &7共 &f" + gift.itemCount() + " &7件");
        int seq = 0;
        for (byte[] data : storage.loadGiftItemData(giftId)) {
            ItemStack stack;
            try {
                stack = ItemSerializer.deserialize(data);
            } catch (RuntimeException ex) {
                stack = null;
            }
            if (stack == null || stack.getType().isAir()) {
                Msg.send(sender, config.getPrefix(), "  &8#" + seq + " &c无法解析的物品快照");
                seq++;
                continue;
            }
            ItemMeta meta = stack.getItemMeta();
            String name = meta != null && meta.hasDisplayName()
                    ? PlainTextComponentSerializer.plainText().serialize(meta.displayName())
                    : null;
            Msg.send(sender, config.getPrefix(), "  &8#" + seq + " &f"
                    + stack.getType().name().toLowerCase(Locale.ROOT) + " &7x" + stack.getAmount()
                    + (name == null ? " &8(无自定义名)" : " &7「&f" + name + "&7」"));
            seq++;
        }
    }

    private void giftRemove(CommandSender sender, String[] args) {
        if (args.length < 3) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz gift remove <id>");
            return;
        }
        String giftId = args[2].toLowerCase(Locale.ROOT);
        if (storage.deleteGift(giftId)) {
            Msg.send(sender, config.getPrefix(), "&a已删除礼物 &f" + giftId + " &7（含全部物品快照）");
        } else {
            Msg.send(sender, config.getPrefix(), "&7不存在礼物 &f" + giftId);
        }
    }

    private void giftGive(CommandSender sender, String[] args) {
        if (args.length < 4) {
            Msg.send(sender, config.getPrefix(), "&7用法: &f/yz gift give <玩家> <id> [份数]");
            return;
        }
        String targetName = args[2];
        String giftId = args[3].toLowerCase(Locale.ROOT);
        int copies = 1;
        if (args.length > 4) {
            try {
                copies = Integer.parseInt(args[4]);
            } catch (NumberFormatException ex) {
                Msg.send(sender, config.getPrefix(), "&c份数必须是整数（1-64）");
                return;
            }
        }
        if (copies < 1 || copies > 64) {
            Msg.send(sender, config.getPrefix(), "&c份数必须在 1-64 之间");
            return;
        }
        final int finalCopies = copies;
        OfflinePlayer target = Bukkit.getOfflinePlayer(targetName);
        UUID targetId = target.getUniqueId();
        String targetLabel = target.getName() == null ? targetName : target.getName();
        // 读快照 + 写库都在异步线程做，命令线程不碰 JDBC 大对象
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Gift gift = storage.getGift(giftId);
            if (gift == null) {
                tell(sender, "&7不存在礼物 &f" + giftId);
                return;
            }
            // 原始字节直通，和 API 投递同一条路径
            List<byte[]> rawItems = new ArrayList<>();
            for (byte[] data : storage.loadGiftItemData(giftId)) {
                if (data != null && data.length > 0) {
                    rawItems.add(data);
                }
            }
            if (rawItems.isEmpty()) {
                tell(sender, "&c礼物 &f" + giftId + " &c没有可用的物品快照，无法发放");
                return;
            }
            int slots = rawItems.size() * finalCopies;
            int used = storage.loadMailboxItems(targetId).size();
            if (slots > config.getMailboxSize() - used) {
                tell(sender, "&c邮箱空间不足：这份礼物需要 &f" + slots + " &c个槽位，剩余 &f"
                        + (config.getMailboxSize() - used) + " &c个");
                return;
            }
            int stashed;
            try {
                stashed = mailboxService.deliverGiftRawNow(targetId, rawItems, finalCopies);
            } catch (RuntimeException ex) {
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "手动发放礼物失败 " + giftId + " -> " + targetId, ex);
                tell(sender, "&c发放失败（写库异常），详情见控制台");
                return;
            }
            if (stashed > 0) {
                tell(sender, "&e已发放 &f" + giftId + " &ex" + finalCopies + " &e给 &f" + targetLabel
                        + "&e，其中 &f" + stashed + " &e件进了待领取队列（邮箱已满）");
            } else {
                tell(sender, "&a已发放礼物 &f" + giftId + " &ex" + finalCopies + " &a给 &f" + targetLabel
                        + "&a，已进邮箱");
            }
        });
    }

    /** 异步线程里回消息：切回主线程再发。 */
    private void tell(CommandSender sender, String message) {
        Bukkit.getScheduler().runTask(plugin, () -> Msg.send(sender, config.getPrefix(), message));
    }

    private String firstGiftMaterial(String giftId) {
        List<byte[]> data = storage.loadGiftItemData(giftId);
        if (data.isEmpty()) {
            return "-";
        }
        try {
            ItemStack stack = ItemSerializer.deserialize(data.get(0));
            return stack == null || stack.getType().isAir()
                    ? "-" : stack.getType().name().toLowerCase(Locale.ROOT);
        } catch (RuntimeException ex) {
            return "-";
        }
    }

    private List<String> giftIds(String input) {
        String prefix = input == null ? "" : input.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (Gift gift : storage.listGifts()) {
            if (gift.id().startsWith(prefix)) {
                out.add(gift.id());
            }
        }
        return out;
    }

    private void discarded(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            Msg.send(sender, config.getPrefix(), config.getPlayerOnlyMessage());
            return;
        }
        if (!player.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        guiManager.openDiscarded(player);
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission("yizhan.admin")) {
            Msg.send(sender, config.getPrefix(), config.getNoPermissionMessage());
            return;
        }
        plugin.reload();
        Msg.send(sender, config.getPrefix(), config.getConfigReloadedMessage());
    }

    private void help(CommandSender sender) {
        Msg.send(sender, config.getPrefix(), "&6驿站系统命令");
        Msg.send(sender, config.getPrefix(), "&f/yz bind <名称> <send|receive|both> [昵称] &7绑定准星方块，昵称支持中文和颜色码");
        Msg.send(sender, config.getPrefix(), "&f/yz unbind <名称> [--force] &7删除驿站（有货/路由/在途单时需 --force，需 yizhan.admin）");
        Msg.send(sender, config.getPrefix(), "&f/yz setname <驿站ID> <昵称> &7修改驿站昵称（支持中文和颜色码）");
        Msg.send(sender, config.getPrefix(), "&f/yz route <起点> <终点> [秒] [快递费] &7建立单向路由");
        Msg.send(sender, config.getPrefix(), "&f/yz route remove <起点> <终点> &7删除路由");
        Msg.send(sender, config.getPrefix(), "&f/yz fee <起点> <终点> <数量> &7设置路由快递费");
        Msg.send(sender, config.getPrefix(), "&f/yz buffer <驿站> <秒> &7设置缓冲时间");
        Msg.send(sender, config.getPrefix(), "&f/yz open <名称> &7远程打开驿站");
        Msg.send(sender, config.getPrefix(), "&f/yz list &7列出所有驿站");
        Msg.send(sender, config.getPrefix(), "&f/yz info <名称> &7查看驿站详情");
        Msg.send(sender, config.getPrefix(), "&f/yz mailbox <bind|unbind|info> [玩家] &7绑定邮箱方块（带玩家名需 yizhan.admin）");
        Msg.send(sender, config.getPrefix(), "&f/yz mailbox public <bind|unbind|info> &7设置本服公共邮箱方块");
        Msg.send(sender, config.getPrefix(), "&f/yz mail send <玩家> [数量] &7把主手物品发到对方邮箱");
        Msg.send(sender, config.getPrefix(), "&f/yz mail give <玩家> <物品ID> <数量> [消息] &7发送指定物品并自定义通知");
        Msg.send(sender, config.getPrefix(), "&f/yz dailyreward add &7把主手物品登记为每日奖励（支持自定义物品）");
        Msg.send(sender, config.getPrefix(), "&f/yz dailyreward <list|remove|clear> &7管理登记的每日奖励");
        Msg.send(sender, config.getPrefix(), "&f/yz item add <代号> &7手持物品登记为模板（自定义物品，需 yizhan.admin）");
        Msg.send(sender, config.getPrefix(), "&f/yz item <list|remove> &7查看/删除物品模板");
        Msg.send(sender, config.getPrefix(), "&f/yz gift set <id> [显示名...] &7把主手物品设为礼物（存数据库，覆盖旧的）");
        Msg.send(sender, config.getPrefix(), "&f/yz gift <add|list|info|remove> &7管理礼物目录（单礼物最多 &f"
                + config.getGiftMaxItems() + " &7件，见 gift.max-items）");
        Msg.send(sender, config.getPrefix(), "&f/yz gift give <玩家> <id> [份数] &7手动发放礼物（走邮箱）");
        Msg.send(sender, config.getPrefix(), "&f/yz discarded &7打开丢弃物品仓库（管理员领取）");
        Msg.send(sender, config.getPrefix(), "&f/yz debugitem &7诊断主手物品（PDC 键、SNBT 与拦截判定）");
        Msg.send(sender, config.getPrefix(), "&f/yz debugpdc &7用 Bukkit API 给主手物品写测试 PDC 键");
        Msg.send(sender, config.getPrefix(), "&f/yz reload &7重载配置");
    }

    private boolean isValidName(String name) {
        return name != null && name.matches("[A-Za-z0-9_-]{1,32}");
    }

    private List<String> stationNames(String input) {
        List<String> out = new ArrayList<>();
        String prefix = input == null ? "" : input.toLowerCase(Locale.ROOT);
        for (Station station : storage.listStations()) {
            if (station.getId().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                out.add(station.getId());
            }
        }
        return out;
    }

    private List<String> materialNames(String input) {
        String prefix = input == null ? "" : input.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (Material material : Material.values()) {
            if (material.isAir() || !material.isItem()) {
                continue;
            }
            String name = material.name().toLowerCase(Locale.ROOT);
            if (name.startsWith(prefix)) {
                out.add(name);
                if (out.size() >= 50) {
                    break;
                }
            }
        }
        return out;
    }

    private List<String> onlineNames(String input) {
        String prefix = input == null ? "" : input.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                out.add(player.getName());
            }
        }
        return out;
    }

    private List<String> filtered(List<String> source, String input) {
        List<String> out = new ArrayList<>();
        String prefix = input == null ? "" : input.toLowerCase(Locale.ROOT);
        for (String value : source) {
            if (value.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                out.add(value);
            }
        }
        return out;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filtered(SUB_COMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (sub.equals("bind")) {
                return new ArrayList<>();
            }
            if (sub.equals("route")) {
                List<String> options = new ArrayList<>();
                options.add("remove");
                options.addAll(stationNames(args[1]));
                return filtered(options, args[1]);
            }
            if (sub.equals("unbind") || sub.equals("open") || sub.equals("info") || sub.equals("buffer")) {
                return stationNames(args[1]);
            }
            if (sub.equals("fee")) {
                return stationNames(args[1]);
            }
            if (sub.equals("mailbox")) {
                return filtered(Arrays.asList("bind", "unbind", "info", "public"), args[1]);
            }
            if (sub.equals("mail")) {
                return filtered(Arrays.asList("send", "give"), args[1]);
            }
            if (sub.equals("dailyreward")) {
                return filtered(Arrays.asList("add", "list", "remove", "clear"), args[1]);
            }
            if (sub.equals("gift")) {
                return filtered(Arrays.asList("set", "add", "list", "info", "remove", "give"), args[1]);
            }
            if (sub.equals("video")) {
                return onlineNames(args[1]);
            }
        }
        if (args.length == 3) {
            if (sub.equals("bind")) {
                return filtered(Arrays.asList("send", "receive", "both"), args[2]);
            }
            if (sub.equals("unbind")) {
                return filtered(List.of("--force"), args[2]);
            }
            if (sub.equals("route")) {
                return stationNames(args[2]);
            }
            if (sub.equals("fee")) {
                return stationNames(args[2]);
            }
            if (sub.equals("mail")) {
                return onlineNames(args[2]);
            }
            if (sub.equals("mailbox") && !args[1].equalsIgnoreCase("public")) {
                return onlineNames(args[2]);
            }
            if (sub.equals("mailbox")) {
                return filtered(Arrays.asList("bind", "unbind", "info"), args[2]);
            }
            if (sub.equals("dailyreward") && args[1].equalsIgnoreCase("remove")) {
                return filtered(Arrays.asList("0", "1", "2", "3", "4", "5"), args[2]);
            }
            if (sub.equals("gift")) {
                if (args[1].equalsIgnoreCase("give")) {
                    return onlineNames(args[2]);
                }
                if (args[1].equalsIgnoreCase("add") || args[1].equalsIgnoreCase("info")
                        || args[1].equalsIgnoreCase("remove")) {
                    return giftIds(args[2]);
                }
            }
        }
        if (args.length == 4) {
            if (sub.equals("route") && !args[1].equalsIgnoreCase("remove")) {
                return filtered(Arrays.asList("60", "300", "600"), args[3]);
            }
            if (sub.equals("route")) {
                return stationNames(args[3]);
            }
            if (sub.equals("fee")) {
                return filtered(Arrays.asList("0", "1", "5", "10"), args[3]);
            }
            if (sub.equals("mail") && args[1].equalsIgnoreCase("send")) {
                return filtered(Arrays.asList("1", "8", "16", "32", "64"), args[3]);
            }
            if (sub.equals("mail")) {
                return materialNames(args[3]);
            }
            if (sub.equals("gift") && args[1].equalsIgnoreCase("give")) {
                return giftIds(args[3]);
            }
        }
        if (args.length == 5) {
            if (sub.equals("route")) {
                return filtered(Arrays.asList("0", "1", "5", "10"), args[4]);
            }
            if (sub.equals("mail") && args[1].equalsIgnoreCase("give")) {
                return filtered(Arrays.asList("1", "8", "16", "32", "64"), args[4]);
            }
            if (sub.equals("gift") && args[1].equalsIgnoreCase("give")) {
                return filtered(Arrays.asList("1", "2", "3", "5", "10"), args[4]);
            }
        }
        return new ArrayList<>();
    }
}
