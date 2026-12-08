package com.azadkuu.yizhan.util;

import org.bukkit.Material;

import java.util.regex.Pattern;

/**
 * {@code /yz gift} 的输入校验规则。
 *
 * <p>刻意做成不依赖 Player/Bukkit 服务端的纯函数，冒烟测试可以在不起服务端的情况下
 * 直接覆盖「非法 id / 空手 / 超件数」这三条错误分支。</p>
 */
public final class GiftRules {

    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z0-9_-]{1,32}$");

    private GiftRules() {
    }

    /** 礼物 id 规则：1-32 位小写字母、数字、下划线或短横线。 */
    public static boolean isValidId(String id) {
        return id != null && ID_PATTERN.matcher(id).matches();
    }

    /**
     * 校验「把主手物品设为 / 追加为礼物」的输入。
     *
     * @param hand         主手物品的材质，null 表示空手
     * @param giftId       礼物 id
     * @param currentCount 该礼物当前已有的件数
     * @param maxItems     允许的最大件数（来自 {@code gift.max-items} 配置）
     * @return 中文错误提示；null 表示通过
     */
    public static String checkItem(Material hand, String giftId, int currentCount, int maxItems) {
        if (!isValidId(giftId)) {
            return "礼物 id 只能是 1-32 位小写字母、数字、下划线或短横线（例如 newbie-pack）";
        }
        if (hand == null || hand.isAir()) {
            return "主手没有物品，先拿好要设置为礼物的物品再执行";
        }
        if (currentCount >= maxItems) {
            return "这个礼物已经有 " + currentCount + " 件，上限是 " + maxItems
                    + " 件；要重新设置请先 /yz gift remove，或调大 gift.max-items";
        }
        return null;
    }
}
