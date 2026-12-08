package com.azadkuu.yizhan.model;

/**
 * 礼物目录里的一条记录（物品快照的元数据）。
 *
 * <p>物品本体存在 {@code yz_gift_items} 表里，按 gift_id 读出原始字节再反序列化；
 * 这里只带件数，列表与 {@code GET /api/gifts} 的概览不需要把每件都 load 出来。</p>
 */
public record Gift(String id, String display, String serverId, long createdAt, long updatedAt,
                   int itemCount) {
}
