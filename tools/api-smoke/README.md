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
