#!/usr/bin/env bash
# 校验礼物投递是否「字节直通」：比对 yz_gift_items 与 yz_mailbox_items 里 item_data 的 sha256。
#
# 用法：
#   tools/verify-gift-bytes.sh <gift_id> <player_uuid> [slot_from slot_to]
#
# 不给 slot 范围时，检查该玩家邮箱里的全部物品。
#
# 连接参数（环境变量，均可选）：
#   MYSQL_BIN（默认 mysql）、MYSQL_HOST / MYSQL_PORT / MYSQL_USER / MYSQL_PASS
#   MYSQL_DB（默认 yizhan）、TABLE_PREFIX（默认 yz_）
#
# 退出码：0 = 全部一致；1 = 有差异 / 找不到可比对的数据；2 = 参数或环境问题。
set -euo pipefail

if [ $# -lt 2 ]; then
    sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'
    exit 2
fi

gift_id=$1
player_uuid=$2
slot_from=${3:-}
slot_to=${4:-}

if ! [[ $gift_id =~ ^[a-z0-9_-]{1,32}$ ]]; then
    echo "FAIL 非法 gift_id（应为 1-32 位小写字母/数字/下划线/短横线）: $gift_id"
    exit 2
fi
if ! [[ $player_uuid =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$ ]]; then
    echo "FAIL 非法 player_uuid（应为 36 位 UUID）: $player_uuid"
    exit 2
fi
if [ -n "$slot_from" ] && { [ -z "$slot_to" ] || [ "$slot_from" -gt "$slot_to" ]; }; then
    echo "FAIL slot 范围不合法: $slot_from..$slot_to"
    exit 2
fi

command -v python3 >/dev/null 2>&1 || {
    echo "FAIL 需要 python3（用于去掉 mysql 给 blob 补的行尾换行）"
    exit 2
}

: "${MYSQL_BIN:=mysql}"
: "${MYSQL_DB:=yizhan}"
: "${TABLE_PREFIX:=yz_}"

MYSQL=("$MYSQL_BIN" --batch --raw --skip-column-names)
[ -n "${MYSQL_HOST:-}" ] && MYSQL+=(-h "$MYSQL_HOST")
[ -n "${MYSQL_PORT:-}" ] && MYSQL+=(-P "$MYSQL_PORT")
[ -n "${MYSQL_USER:-}" ] && MYSQL+=(-u "$MYSQL_USER")
[ -n "${MYSQL_PASS:-}" ] && MYSQL+=("-p${MYSQL_PASS}")
MYSQL+=("$MYSQL_DB")

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# 取单行 blob 落盘：--raw 防二进制被转义；mysql 每行补的 \n 用 python 去掉
# （不能用 TO_BASE64：mysql 客户端会按 4096 字符截断）
dump_blob() { # $1=SQL $2=输出文件
    "${MYSQL[@]}" -e "$1" > "$2.raw"
    python3 - "$2.raw" "$2" <<'PY'
import pathlib
import sys

data = pathlib.Path(sys.argv[1]).read_bytes()
if data.endswith(b"\n"):
    data = data[:-1]
pathlib.Path(sys.argv[2]).write_bytes(data)
PY
    rm -f "$2.raw"
}

sha_of() {
    python3 -c 'import hashlib,sys;print(hashlib.sha256(open(sys.argv[1],"rb").read()).hexdigest())' "$1"
}

count=$("${MYSQL[@]}" -e "SELECT COUNT(*) FROM ${TABLE_PREFIX}gift_items WHERE gift_id='${gift_id}'")
if [ -z "$count" ] || [ "$count" -eq 0 ]; then
    echo "FAIL 礼物 ${gift_id} 没有任何物品快照"
    exit 1
fi

gift_sha=()
for ((i = 0; i < count; i++)); do
    dump_blob "SELECT item_data FROM ${TABLE_PREFIX}gift_items WHERE gift_id='${gift_id}' AND seq=${i}" "$tmp/gift_$i"
    gift_sha+=("$(sha_of "$tmp/gift_$i")")
done
echo "礼物 ${gift_id}: ${count} 件"

slots=()
if [ -n "$slot_from" ]; then
    for ((s = slot_from; s <= slot_to; s++)); do
        slots+=("$s")
    done
else
    while IFS= read -r line; do
        [ -n "$line" ] && slots+=("$line")
    done < <("${MYSQL[@]}" -e "SELECT slot FROM ${TABLE_PREFIX}mailbox_items WHERE player_uuid='${player_uuid}' ORDER BY slot")
fi

ok=0
bad=0
mailbox_sha=()
for slot in "${slots[@]}"; do
    out="$tmp/mailbox_$slot"
    dump_blob "SELECT item_data FROM ${TABLE_PREFIX}mailbox_items WHERE player_uuid='${player_uuid}' AND slot=${slot}" "$out"
    if [ ! -s "$out" ]; then
        echo "SKIP slot ${slot} 为空"
        continue
    fi
    hash=$(sha_of "$out")
    mailbox_sha+=("$hash")
    match=""
    for gift_hash in "${gift_sha[@]}"; do
        if [ "$hash" = "$gift_hash" ]; then
            match=1
            break
        fi
    done
    if [ -n "$match" ]; then
        ok=$((ok + 1))
        echo "ok   slot ${slot} sha256=${hash:0:16}…"
    else
        bad=$((bad + 1))
        echo "FAIL slot ${slot} sha256=${hash} 不在礼物快照里"
    fi
done

# 全量模式下再检查「礼物里的每一件都真的进了邮箱」（防止只发了一部分却「全部匹配」）；
# 指定 slot 范围时只看这几件是否都在礼物快照里，不要求覆盖整个礼物。
if [ -z "$slot_from" ]; then
for gift_hash in "${gift_sha[@]}"; do
    found=""
    for hash in "${mailbox_sha[@]}"; do
        if [ "$hash" = "$gift_hash" ]; then
            found=1
            break
        fi
    done
    if [ -z "$found" ]; then
        bad=$((bad + 1))
        echo "FAIL 礼物快照 sha256=${gift_hash} 没有出现在邮箱里"
    fi
done
fi

if [ "$ok" -eq 0 ] && [ "$bad" -eq 0 ]; then
    echo "FAIL 没有可比对的邮箱物品（检查 player_uuid / slot 范围）"
    exit 1
fi
if [ "$bad" -ne 0 ]; then
    echo "FAIL 有 ${bad} 处不一致"
    exit 1
fi
if [ $((ok % count)) -ne 0 ]; then
    echo "WARN 邮箱件数 ${ok} 不是礼物件数 ${count} 的整数倍（可能只检查了部分 slot）"
fi
echo "PASS ${ok} 件全部与礼物快照字节一致（sha256 相同）"
