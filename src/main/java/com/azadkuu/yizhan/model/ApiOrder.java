package com.azadkuu.yizhan.model;

import java.util.UUID;

/** HTTP API 的一次礼物投递记录（对应 yz_api_orders 表），order_id 是外部幂等键。 */
public record ApiOrder(String orderId, UUID playerUuid, String playerName, String giftId,
                       int amount, int slotsUsed, String status, long createdAt) {
}
