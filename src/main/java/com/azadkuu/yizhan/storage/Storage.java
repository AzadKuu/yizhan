package com.azadkuu.yizhan.storage;

import com.azadkuu.yizhan.model.ApiOrder;
import com.azadkuu.yizhan.model.DeliveryResult;
import com.azadkuu.yizhan.model.Gift;
import com.azadkuu.yizhan.model.LinkMail;
import com.azadkuu.yizhan.model.MailContact;
import com.azadkuu.yizhan.model.MailboxBlock;
import com.azadkuu.yizhan.model.Notification;
import com.azadkuu.yizhan.model.Route;
import com.azadkuu.yizhan.model.Shipment;
import com.azadkuu.yizhan.model.Station;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface Storage extends AutoCloseable {

    void init() throws Exception;

    @Override
    void close();

    Station getStation(String id);

    Station getStationAt(String serverId, String world, int x, int y, int z);

    List<Station> listStations();

    void saveStation(Station station);

    void deleteStation(String id);

    Route getRoute(String from, String to);

    Route getRouteById(int id);

    List<Route> listRoutesFrom(String fromStation);

    void saveRoute(Route route);

    void deleteRoute(String from, String to);

    /** 与本驿站相关的路由条数（作为起点或终点）。 */
    int countRoutesAt(String stationId);

    /** 删除与本驿站相关的全部路由（作为起点或终点），返回删除条数。 */
    int deleteRoutesAt(String stationId);

    long createShipment(Route route, UUID owner, Instant departAt, Instant arriveAt, Map<Integer, ItemStack> items);

    List<Shipment> listDueShipments(int limit);

    List<Shipment> listInTransitTo(String toStation);

    List<Shipment> listInTransitFrom(String fromStation);

    void loadShipmentItems(Shipment shipment);

    DeliveryResult deliverShipment(long shipmentId);

    boolean markShipmentFull(long shipmentId);

    List<Shipment> listShipmentsStuckFull(int limit, long fullBeforeMillis);

    boolean discardShipment(long shipmentId);

    boolean cancelShipment(long shipmentId);

    int countStationStacks(String stationId);

    int countInTransitStacks(String toStation);

    Map<Integer, ItemStack> loadStationItems(String stationId);

    int saveStationItems(String stationId, Map<Integer, ItemStack> items, int expectedVersion);

    Map<Long, ItemStack> listDiscardedItems();

    boolean claimDiscardedItem(long id);

    int countDiscardedItems();

    void pushNotification(UUID player, String message);

    List<Notification> claimNotifications(UUID player);

    Map<UUID, List<Notification>> claimNotificationsBatch(List<UUID> players);

    Map<Integer, ItemStack> loadMailboxItems(UUID player);

    void saveMailboxItems(UUID player, Map<Integer, ItemStack> items, Collection<Integer> clearSlots);

    int depositToMailbox(UUID player, List<ItemStack> items, int size);

    /**
     * 把**原始字节**直接写进邮箱（不反序列化、不重新序列化）。
     * 用于礼物投递：入库字节与设置礼物时完全一致，避免 NBT 键顺序被重排。
     * 返回溢出到待领取队列的件数。
     */
    int depositRawToMailbox(UUID player, List<byte[]> rawItems, int size);

    /**
     * 同一个事务里完成「写邮箱/溢出」+「把订单置为 done 或 done_overflow」。
     * 避免两次提交之间进程崩溃导致「物品已到账、订单永远 pending」。
     * 投递失败时整个事务回滚（物品不进邮箱），由调用方把订单标成 failed。
     *
     * @param orderId 已经 insertApiOrder 占位过的单号
     * @return 溢出到待领取队列的件数
     */
    int depositRawAndCompleteOrder(UUID player, String orderId, List<byte[]> rawItems, int size);

    int countMailboxOverflow(UUID player);

    int reclaimMailboxOverflow(UUID player, int size);

    boolean markDailyClaim(UUID player, String date);

    /** 发奖失败时把当天的领取标记撤回，让玩家还能再领一次。 */
    boolean rollbackDailyClaim(UUID player, String date);

    Map<Integer, ItemStack> loadDailyRewardItems();

    void saveDailyRewardItems(Map<Integer, ItemStack> items);

    // ---- HTTP API 订单（yz_api_orders）：先插单再发货，order_id 是外部幂等键 ----

    /** 插入订单；order_id 已存在（主键冲突）时返回 false，绝不覆盖原记录。 */
    boolean insertApiOrder(ApiOrder order);

    ApiOrder getApiOrder(String orderId);

    void updateApiOrderStatus(String orderId, String status);

    MailboxBlock getPlayerMailboxBlock(UUID player, String serverId);

    void savePlayerMailboxBlock(UUID player, String serverId, String world, int x, int y, int z);

    boolean deletePlayerMailboxBlock(UUID player, String serverId);

    MailboxBlock getPublicMailboxBlock(String serverId);

    void savePublicMailboxBlock(String serverId, String world, int x, int y, int z);

    boolean deletePublicMailboxBlock(String serverId);

    /** 本服全部邮箱方块坐标键（world:x:y:z，含个人绑定与公共邮箱），供快速判定用。 */
    java.util.Set<String> listMailboxKeys(String serverId);

    boolean addMailContact(UUID owner, UUID contact, String contactName, String serverId);

    List<MailContact> listMailContacts(UUID owner, String serverId);

    List<UUID> findMailboxOwners(String serverId, String world, int x, int y, int z);

    /** 投递一封链接邮件，返回自增 id。 */
    long addLinkMail(UUID recipient, UUID sender, String senderName, String serverId, String url);

    /** 某人在本服的链接邮件，最近的在前。 */
    List<LinkMail> listLinkMails(UUID recipient, String serverId);

    /** 标记已读（只能标自己的）。 */
    boolean markLinkMailRead(long id, UUID recipient);

    /** 该玩家本服在 since 之后发出去的链接邮件数量，用于限流。 */
    int countLinkMailsSince(UUID sender, String serverId, long since);

    /** 建一张一次性视频卡，返回自增 id（id 就是物品里存的凭据）。 */
    long createVideoCard(UUID owner, String serverId, String url, String title);

    /**
     * 原子地作废一张视频卡：成功返回它的 URL，失败（不存在 / 已被用过）返回 null。
     * 复制出来的同 id 卡片只有第一张能用。
     */
    String takeVideoCard(long id, UUID user);

    /** 该玩家在 since 之后做了多少张视频卡，用于限流。 */
    int countVideoCardsSince(UUID owner, long since);

    void saveItemTemplate(String code, ItemStack item);

    ItemStack getItemTemplate(String code);

    Map<String, ItemStack> listItemTemplates();

    boolean deleteItemTemplate(String code);

    /** 建 / 覆盖礼物：写元数据并整体替换物品快照（item_data 存 ItemStack 原始字节）。 */
    /** 覆盖写一个礼物；items 超过 maxItems 时返回 false（不改库）。 */
    boolean saveGift(String giftId, String display, String serverId, List<ItemStack> items, int maxItems);

    /** 追加快照；礼物不存在或已达 maxItems 返回 false。 */
    /** 追加一件；礼物不存在或已达 maxItems 时返回 false。 */
    boolean addGiftItem(String giftId, ItemStack item, int maxItems);

    List<Gift> listGifts();

    Gift getGift(String giftId);

    /** 礼物物品的原始字节，按 seq 升序。 */
    List<byte[]> loadGiftItemData(String giftId);

    /** 删除礼物及其全部物品快照。 */
    boolean deleteGift(String giftId);
}
