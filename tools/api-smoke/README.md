# api-smoke

`tools/api-smoke` 是 Yizhan HTTP API 的本地冒烟测试：不启动 Bukkit 服务端、不连 MySQL，用 JDK 自带的 `com.sun.net.httpserver` 起一个只监听 `127.0.0.1:18791/18792` 的假服务端，通过真实 HTTP 请求检查：

- `config.yml` 的 `api` 段解析（礼物目录、默认值、clamp）
- 鉴权（`Authorization: Bearer` / `X-API-Key`，缺失、错误、大小写）
- 限流（按 IP 的 60 秒滑动窗口，超限 429）
- 路由（405 带 `Allow`、未知路径 404）
- `max-body-bytes` 限制（413）
- `GET /api/gifts` 的 JSON 与颜色码剥离

不覆盖（需要 Bukkit / MySQL）：玩家解析、真实投递、`yz_api_orders` 幂等 409、`mailbox_full` 507。这几条请在测试服用 curl 验收。

## 跑法

```bash
export JAVA_HOME="/c/Program Files/Zulu/zulu-21"   # 需要 JDK 21
export YZ_API_KEY="$(openssl rand -hex 16)"        # 可选；不设则每次随机生成
mvn -o -B -DskipTests package                      # 第一次需要，生成 target/classes
bash tools/api-smoke/run.sh                        # 参数可选：自定义 config.yml 路径
```

密钥只从环境变量 `YZ_API_KEY` 读，不设就随机生成，仓库里不含任何固定 key。测试只访问 `127.0.0.1`，不会碰线上服务。

退出码：全部通过 `0`，有失败 `1`，60 秒看门狗超时 `2`。

## 验收清单（在一台测试子服上跑一遍，按顺序）

假设 `api.enabled: true`、`port: 8791`、`api-key: <KEY>`，隧道已起（`ssh -N -p 22 -L 8791:127.0.0.1:8791 shawn@192.168.3.239`），下文 `$K` 指你的 key。

| # | 命令 | 期望 |
|---|------|------|
| 1 | `curl -s -H "Authorization: Bearer $K" http://127.0.0.1:8791/api/health` | 200，`{"ok":true,"version":"1.0.0","server":"<server-id>","time":...}` |
| 2 | `curl -s -H "X-API-Key: $K" http://127.0.0.1:8791/api/gifts` | 200，`gifts` 里能看到 `daily-bonus`，`display` 是纯文本「每日礼包」（无 `&a`） |
| 3 | 同上但**不带**鉴权头 / 带错 key | 401 `{"ok":false,"error":"unauthorized"}` |
| 4 | `curl -s -X POST -H "Authorization: Bearer $K" -H "Content-Type: application/json" -d '{"player":"<在线玩家>","gift":"daily-bonus","amount":1,"order_id":"test-001"}' http://127.0.0.1:8791/api/gift` | 200，`status:"done"`，`overflowed:false`，`slots_used":2`（钻石一叠 + 熟牛肉一叠），`order_id:"test-001"`；玩家邮箱里出现 3 钻石 + 16 熟牛肉 |
| 5 | 原样再发一次同一个 `order_id` | 409 `{"ok":false,"error":"duplicate_order",...}`，**邮箱不能多出第二份**（这条是幂等的核心） |
| 6 | `curl -s -H "Authorization: Bearer $K" http://127.0.0.1:8791/api/order/test-001` | 200，`status:"done"`，`player`/`gift`/`amount` 与订单一致 |
| 7 | `-d '{"player":"<玩家>","gift":"nope"}'` | 404 `unknown_gift` |
| 8 | `-d '{"player":"<玩家>","gift":"daily-bonus","amount":99}'` | 400 `invalid_request`（`max-amount-per-request: 9`） |
| 9 | `-d '{"gift":"daily-bonus"}'` | 400 `invalid_request` |
| 10 | `curl -s http://127.0.0.1:8791/api/nope` | 404 `not_found`；`curl -X POST .../api/gifts` → 405 |
| 11 | 一分钟内连打 61 次 `/api/health` | 第 61 次起 429 `rate_limited`（`rate-limit-per-minute: 60`） |
| 12 | `/yizhan reload` 关掉 `api.enabled` 后 | 端口不再监听（`curl` 直接连不上），日志没有报错 |

两点容易误判：

- **`unknown_player` 几乎不可达**。按设计，名字解析不到在线玩家时会走 `Bukkit.getOfflinePlayer(name)`（离线 UUID 由名字算出，不要求 `hasPlayedBefore`），所以随便一个没登录过的新名字也能投递成功——这是故意的，网站可能要给从没进服的人发新人礼包。真正 404 的只有全零 UUID。
- **`done_overflow` 单发基本复现不出来**。投递前会先预检空闲格数，不满才发；只有「预检通过、落库那一瞬间被别人占满」的并发窗口才会溢出。验收时看到 `done` 就正常，不必强求 `done_overflow`。真要验溢出：把邮箱塞到只剩 1 格，再发 `amount=1` 的 daily-bonus（占 2 格）→ 应当直接 507 `mailbox_full`，且**邮箱里什么都没少**（不丢东西）。
