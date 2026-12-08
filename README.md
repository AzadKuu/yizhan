# 驿站（Yizhan）

Paper 1.21.x 跨服物资运输插件。把物品从一个服务器的容器，经 MySQL 中继，**单向**运送到另一个服务器的容器。

物品不会立刻到达：发货后进入在途状态，经过可配置的缓冲时间，才投递到目标驿站，模拟驿站发件的感觉。

## 特性

- **虚拟容器**：驿站是一个绑定在方块上的虚拟容器，内容存在数据库里，不占用原版箱子
- **命令绑定位置**：`/yizhan bind` 把准星指向的方块注册为驿站，可设昵称（支持中文和颜色码），各类提示消息和 GUI 显示都用昵称
- **单向路由 + 缓冲时间**：`发送站 -> 接收站`，缓冲时间可按路由或按驿站配置
- **MySQL 中继**：HikariCP 连接池，事务 + version 乐观锁 + 投递状态 CAS，多子服同时运行不会重复投递或复制物品
- **非原版物品拦截**：按 `custom_data` / PersistentDataContainer 的命名空间做黑名单校验，默认拦截 Nexo、ItemsAdder 等自定义物品
- **收件箱容量保护**：发货前预检「目标收件箱已占 + 在途包裹」是否会超容量，不足直接拦下并提示清理；发出后目标被塞满则一直重试投递并通知发件人，超过 `shipment.discard-after-hours`（默认 24 小时）仍投不进则把物品暂存到丢弃仓库，管理员用 `/yz discarded` 领取，不会丢件
- **邮箱暂存不丢件**：收件人邮箱满时，放不下的邮件进入待领取队列，清理邮箱后点邮箱界面的「重新领取」即可补入，不会消失
- **发货与到货通知**：发货、投递完成、目标满等待、超时丢弃都会给相关玩家发消息；玩家不在线时消息入库，下次在任意子服上线自动补发
- **玩家邮箱**：每个玩家用 `/yizhan mailbox bind` 绑定自己的邮箱方块，右键即可打开独立的邮箱，物品按 UUID 存库，天然跨服；管理员可用 `/yizhan mailbox bind <玩家>` 替玩家绑定，或用 `/yizhan mailbox public bind` 在本服设一个**公共邮箱方块**，谁右键它都打开自己的邮箱
- **跨服发奖**：`/yizhan mail send` / `/yizhan mail give` 可把物品直接投递到任意玩家（含离线、含其他子服）的邮箱；`mail give` 支持自定义通知消息，方便命令方块发奖时附带活动说明
- **每日奖励**：玩家每天首次登录时，自动把奖励投递到自己的邮箱（原版材质 + 登记模板物品两种来源叠加）
- **快递费**：路由可配置快递费，发货界面有独立费用槽，放入匹配 `currency-key`（可选 `currency-value`）的货币物品才能发货

## 环境要求

| 项目 | 要求 |
|---|---|
| 服务端 | Paper 1.21.x |
| Java | JDK 21 |
| 数据库 | MySQL 5.7+ / 8.x，多个子服共用一个库 |
| 构建 | Maven 3.8+，JDK 21 |

> 建议各子服的 Paper 版本保持一致。物品以 Paper 的 NBT 二进制格式存储，跨大版本可能存在兼容差异。

## 构建

```bash
mvn -B -DskipTests package
```

产物：`target/Yizhan-1.0.0.jar`

如果本机 `mvn` 默认使用 JDK 17，需要先指定 JDK 21：

```powershell
$env:JAVA_HOME = "C:\Program Files\Zulu\zulu-21"; mvn -B -DskipTests package
```

```bash
export JAVA_HOME=/path/to/jdk-21 && mvn -B -DskipTests package
```

## 安装

1. 创建数据库（表由插件启动时自动创建）：

   ```sql
   CREATE DATABASE yizhan DEFAULT CHARACTER SET utf8mb4;
   ```

2. 把 `Yizhan-1.0.0.jar` 放入每个子服的 `plugins/` 目录。

3. 启动一次生成配置，然后编辑 `plugins/Yizhan/config.yml`：
   - 填写 `database` 连接信息（所有子服填同一套）
   - **每个子服把 `server-id` 改成不同的值**，例如 `survival-1`、`survival-2`

4. 重启服务器，控制台出现 `Yizhan 已启用, server-id=...` 即为成功。

## 快速开始

假设 `survival-1` 有一个发货站，`survival-2` 有一个收货站：

```text
# 在 survival-1，准星指向要绑定的方块
/yizhan bind station_a send

# 在 survival-2，准星指向要绑定的方块
/yizhan bind station_b receive

# 建立单向路由，缓冲 300 秒（在任意子服执行）
/yizhan route station_a station_b 300
```

之后在 `survival-1` 右键 `station_a` 的方块：

1. 打开发货区，放入物品
2. 点击底部的「点击发货」按钮
3. 包裹进入在途状态，立刻收到「发货成功」提示
4. 300 秒后自动投递到 `survival-2` 的 `station_b` 收件箱，发出「包裹已到达」提示（发件人离线则下次上线补发）
5. 在 `survival-2` 右键 `station_b`，领取收件箱里的物品

## 命令

主命令 `/yizhan`，别名 `/yz`、`/yizhanstation`。

| 命令 | 说明 |
|---|---|
| `/yizhan bind <名称> <send\|receive\|both> [昵称]` | 把准星指向的方块（6 格内）绑定为驿站；可选昵称支持中文和 `&` 颜色码，不填则昵称=名称 |
| `/yizhan unbind <名称> [--force]` | 删除驿站（需 `yizhan.admin`）。站内还有货物、关联路由或在途快件时会拒绝并列出数量；确认要一起清掉时加 `--force` |
| `/yizhan setname <驿站ID> <昵称>` | 修改驿站昵称（支持中文和 `&` 颜色码），各类提示消息和 GUI 显示都用昵称 |
| `/yizhan route <起点> <终点> [缓冲秒] [快递费]` | 建立或更新单向路由，省略秒数则用默认缓冲 |
| `/yizhan route remove <起点> <终点>` | 删除路由 |
| `/yizhan fee <起点> <终点> <数量>` | 设置路由的快递费（需 `yizhan.route`） |
| `/yizhan buffer <驿站> <秒>` | 单独设置某个驿站的缓冲时间 |
| `/yizhan open <名称>` | 远程打开驿站容器 |
| `/yizhan list` | 列出所有驿站 |
| `/yizhan info <名称>` | 查看驿站详情 |
| `/yizhan mailbox <bind\|unbind\|info> [玩家]` | 绑定/解绑/查看自己的邮箱方块（解绑后方块恢复成普通方块，可正常挖掉）（需 `yizhan.mail`）；带 `[玩家]` 表示替该玩家操作（需 `yizhan.admin`） |
| `/yizhan mailbox public <bind\|unbind\|info>` | 把准星方块设为本服公共邮箱方块：所有玩家右键它都能打开自己的邮箱，每台子服各设一个（需 `yizhan.admin`） |
| `/yizhan mail send <玩家> [数量]` | 把主手物品发到目标玩家邮箱，省略数量则发整组 |
| `/yizhan mail give <玩家> <物品ID\|代号> <数量> [消息]` | 发送指定物品到目标玩家邮箱；`<物品ID>` 可填原版材质名或 `/yz item add` 登记的代号；可选 `[消息]` 自定义通知内容（支持 `&` 颜色码和 `%amount%` `%item%` 占位符），不填则用 `messages.mail-received` |
| `/yizhan dailyreward add` | 把主手物品登记为每日奖励模板（支持 Nexo 等自定义物品，需 `yizhan.admin`） |
| `/yizhan dailyreward list` | 查看已登记的每日奖励模板 |
| `/yizhan dailyreward remove <槽位>` | 移除某个登记的每日奖励模板 |
| `/yizhan dailyreward clear` | 清空全部登记的每日奖励模板 |
| `/yizhan item add <代号>` | 手持物品登记为可按代号发放的模板（需 `yizhan.admin`） |
| `/yizhan item list` | 列出已登记的物品模板代号 |
| `/yizhan item remove <代号>` | 删除某个物品模板 |
| `/yizhan gift set <id> [显示名...]` | 把主手物品设为礼物（字节快照存数据库，覆盖同名礼物）（需 `yizhan.admin`） |
| `/yizhan gift add <id>` | 把主手物品追加到已有礼物（上限 `gift.max-items`，默认跟随 `mailbox.size`） |
| `/yizhan gift <list\|info\|remove>` | 查看 / 删除礼物目录 |
| `/yizhan gift give <玩家> <id> [份数]` | 手动发放礼物（走邮箱） |
| `/yizhan discarded` | 打开丢弃物品仓库 GUI，取出投递超时被暂存的物品（需 `yizhan.admin`） |
| `/yizhan debugitem` | 诊断主手物品：打印 PDC / `custom_data` 键值对、CustomModelData 与拦截判定（需 `yizhan.admin`） |
| `/yizhan reload` | 重载配置文件 |

驿站名称只允许字母、数字、下划线和短横线，长度 1-32。

`mail send` / `mail give` 的玩家参数支持**玩家名或 UUID**。玩家名只能解析到本子服有记录的玩家；如果目标玩家从未进过本子服，请直接填 UUID。

## 玩家邮箱

每个玩家绑定自己的邮箱方块，各自独立：

1. 玩家对准方块执行 `/yizhan mailbox bind`，把这个方块设为自己在该子服的邮箱方块（每台子服需各自绑定）
2. 右键该方块，打开的是**自己的**邮箱（45 格）
3. 邮箱内容按玩家 UUID 存库，因此所有子服共用同一份数据 —— 在 A 服收到的邮件，到 B 服打开同样能看到
4. 关闭界面时异步保存；保存落地前再次右键会提示「邮箱正在保存」，防止读到旧数据后重复取件

投递到邮箱的途径有三种：`/yizhan mail send`、`/yizhan mail give`、每日奖励。

### 管理员代绑 / 公共邮箱方块

- **代绑**：`/yizhan mailbox bind <玩家>` —— 管理员对准方块执行，就把这个方块绑成**该玩家**在该子服的邮箱；`unbind` / `info` 同样支持带玩家名。玩家在线时会收到一条提示。
- **公共邮箱**：`/yizhan mailbox public bind` —— 管理员对准方块执行，把这个方块设为本服的公共邮箱方块；此后**任何有 `yizhan.mail` 权限的玩家右键它都会打开自己的邮箱**，不用各自绑定。适合放在出生点、驿站旁。`public unbind` / `public info` 用于解除与查看。
- 公共邮箱每台子服只能设一个（存 `yz_mailbox_blocks` 表，主键 `server_id`），所以要在每台子服分别设置。
- **方块校验**：绑定只接受容器类方块，默认 `CHEST` / `TRAPPED_CHEST` / `BARREL` / 任意潜影盒（`mailbox.allowed-blocks` 可改）；驿站方块、公共邮箱方块、以及**别人已经绑过的方块**都会被拒绝，避免把别人的箱子占成自己的邮箱。
- **邮箱各自独立**：邮箱只认你自己绑定的方块（或本服公共邮箱）。右键别人的邮箱方块不会打开任何界面，只会把对方加进你的通讯录，所以谁也看不到别人的邮件。
- 代绑按玩家 UUID 写入（与玩家自己绑定完全等价），玩家离线也能操作；找不到该玩家名字时会直接报错。

### 通讯录 / 邮箱内寄件

- **加通讯录**：右键**别人的**邮箱方块（绑过个人邮箱的方块），就把对方的邮箱地址加进自己的通讯录，对方在线与否都可以。重复右键只会提示「已经在你的通讯录里了」。
- **发邮件**：打开自己的邮箱，点右侧「发送邮件」（书本图标）打开通讯录 —— 列表每格是一个联系人，**用对方的头像 + 名字**展示，点一下进入寄件界面，把东西放进上方 36 格后点绿色染料确认发送。物品会走正常邮件投递流程进入对方邮箱，对方收到一条「来自 XXX」的通知。
- **只限本子服**：通讯录按 `server_id` 隔离读写，只有在**当前这台子服**右键加过的人才会出现在列表里，所以寄件自然限定在本服认识的玩家之间。
- 寄件界面没确认就关掉（`Esc` / 关闭按钮）时，放进去的物品会**原样退回背包**（背包满了掉落脚下）；背包里 shift 点击也能直接塞进寄件区，禁运物品会被拦下。

## 链接邮件 / 视频分享

邮件箱除了搬物品，还能搬**一条视频链接**（B 站分享链接那种）。链接不占邮箱物品格，单独一个列表。

- **怎么寄**：打开邮箱 → 「发送邮件」→ 通讯录里点一个人的头像 → 在寄件界面点「**寄一条链接**」，会拿到一本「链接邮件」书 → 把链接写进书里 → 把书**放回上面 36 格邮寄区** → 点「确认发送」。
- **怎么收**：打开自己邮箱 → 「**链接邮件**」按钮（书本图标）→ 列表里是「来自 XXX 的链接」→ 点开先看正文（发件人 / 时间 / 完整链接）→ 再点「**打开链接**」，聊天栏会出现可点的那一行，点它才跳浏览器（Minecraft 的 GUI 按钮没法直接调起浏览器，所以要多点一下）。
- **白名单**：只有 `bilibili.com`（含 www./m./live./space./t. 等子域）、`b23.tv`、`bili2233.cn` 会被认出来，其它链接一律丢弃并提示。白名单在 `config.yml` 的 `mail-link.whitelist`，逗号分隔。
- **限流**：单条最长 512 字符，每人每天最多 20 条（`mail-link.max-length` / `mail-link.max-per-day`），可以整体用 `mail-link.enabled: false` 关掉。
- **安全**：投递物品前会**剥掉组件里除白名单 `open_url` 以外的所有点击动作**（`run_command`、`suggest_command`、`change_page`…），所以不能靠寄一本写着命令的书骗别人点。链接邮件本身只会生成 `open_url`。
- **隔离**：和通讯录一样按子服隔离，列表只显示本服收到的链接。


## 每日奖励

玩家每天首次登录时，自动把奖励投递到自己的邮箱（离线期间不补发）。奖励有两个来源，**会叠加发放**：

1. **配置原版材质**：在 `daily-reward.items` 里按 `material` + `amount` 配，适合原版物品
2. **登记模板物品**：管理员手持真实物品执行 `/yizhan dailyreward add`，插件把该物品完整序列化存库，每天照发一份。适合 Nexo / ItemsAdder 等自定义物品（无法用材质名描述）

登记的模板物品存在 `yz_daily_rewards` 表，用 `/yizhan dailyreward list` 查看、`remove <槽位>` 删除、`clear` 清空。两个来源都为空时不发也不标记领取。

## 快递费

快递费**按数量计费**，金额配置在路由上：

```text
/yizhan fee station_a station_b 5        # 这条路由每次发货需要 5 个货币物品
/yizhan route station_a station_b 300 5  # 建路由时一并设置
```

发货界面的**费用槽（底部左起第 2 格）**用于放货币物品。判定货币的方式：

- 物品的 PDC / `custom_data` 键名等于 `ship-fee.currency-key`（默认 `currency`）
- 若 `ship-fee.currency-value` 留空，只要键名匹配即视为货币（任何带该键的物品都算）
- 若 `ship-fee.currency-value` 填了值，则**键和值都必须匹配**才算货币

Nexo 等插件常让多个物品共用同一个键、靠值区分（例如 `nexo:item_id` 键下分别是 `coin`、`gem`…），这种情况下 `currency-value` 必须填，否则会把所有同类物品都误判为货币。用 `/yizhan debugitem` 可查看手持货币物品的实际键值。例如：

```text
/give @p minecraft:gold_nugget[minecraft:custom_data={currency:1}]
```

发货时从费用槽扣除固定个数，不足则禁止发货并提示。**费用槽里的物品不参与运输**，未发货就关闭界面会原样退回背包；发货后剩余的数量也会退回。

## 权限

| 权限 | 默认 | 说明 |
|---|---|---|
| `yizhan.bind` | op | 绑定 / 解绑驿站 |
| `yizhan.route` | op | 管理路由与缓冲时间 |
| `yizhan.open` | true | 打开驿站容器 |
| `yizhan.mail` | true | 右键邮箱方块打开自己的邮箱、绑定自己的邮箱方块 |
| `yizhan.mail.send` | op | 用 `/yizhan mail` 给其他玩家邮箱发物品 |
| `yizhan.admin` | op | 重载配置、管理每日奖励等管理操作 |

## 配置说明

```yaml
server-id: "survival-1"          # 本子服标识，每个子服必须不同
debug: false                     # 开启后输出拦截/发货等诊断日志到控制台
poll-interval-seconds: 3         # 投递轮询间隔（秒）
default-buffer-seconds: 300      # 默认缓冲时间（秒）
allow-cancel-shipment: false     # 预留项，当前版本未在界面提供取消入口
default-station-size: 27         # 新建驿站的虚拟容器容量（9 的倍数，最大 45）
max-station-size: 45             # 预留项，当前版本仅做上限换算，未参与校验
language:
  prefix: "&8[&6驿站&8] &r"      # 消息前缀，支持 & 颜色代码
messages:
  ship-start: "&a发货成功 &7#%id% &7目的地 &f%to% &7预计 &f%buffer%&7后到达"
  ship-arrived: "&a你的包裹 &7#%id% &a已到达 &f%station% &a，请前往领取"
  ship-waiting: "&e目标驿站 &f%station% &e已满，包裹 &7#%id% &e正在等待空位，请提醒接收方清理收件箱"
  ship-discarded: "&c目标驿站 &f%station% &c已满超过 &f%hours% &c小时，包裹 &7#%id% &c投递失败已暂存，请联系管理员领取"
database:
  host: "127.0.0.1"
  port: 3306
  database: "yizhan"
  user: "root"
  password: "change_me"
  table-prefix: "yz_"            # 表名前缀
  pool-size: 6                   # HikariCP 连接池大小
  use-ssl: false
  connection-timeout-ms: 10000
item-filter:
  blocked-namespaces:            # 命中这些命名空间的自定义数据即拦截
    - "nexo"
    - "itemsadder"
    - "ia"
  blocked-keys: []               # 精确拦截，例如 "nexo:item_id"
  allowed-items: []              # 白名单，优先级最高；按 key + value 精确放行，例如见下方
  blocked-materials: []          # 原版物品黑名单，按材质名，例如 ["paper","diamond_sword"]
  block-custom-model-data: false # 是否额外拦截带 CustomModelData 的物品
mailbox:
  size: 45                       # 每个玩家独立邮箱的容量（9-45，会向上取整到整行）
daily-reward:
  enabled: false                 # 每天首次登录时自动投递到玩家邮箱（离线期间不补发）
  message: "&a每日奖励已发放到你的邮箱"
  items: []                      # 原版物品，形如 [{material: "diamond", amount: 1}]；自定义物品用 /yizhan dailyreward add 登记
ship-fee:
  currency-key: "currency"       # 快递费货币的识别键名（PDC / custom_data）
  currency-value: ""             # 留空只按键名判定；填值后必须键和值都匹配（Nexo 共用键名靠值区分时必填）
shipment:
  discard-after-hours: 24        # 目标驿站满后一直重试，超过该小时数仍投不进则物品暂存到丢弃仓库（最小 1）
```

**缓冲时间优先级**：路由设置 > 驿站设置 > `default-buffer-seconds`。

> 升级提示：服务器上**已存在**的 `config.yml` 不会自动补齐新增配置段（代码有内置默认值，运行不受影响）。如需调整 `mailbox`、`daily-reward`、`ship-fee`，请手动把对应段落补进配置文件，然后 `/yizhan reload`。

**消息占位符**：`ship-start` 支持 `%id%`、`%to%`、`%buffer%`；`ship-arrived` 支持 `%id%`、`%station%`；`ship-waiting` 支持 `%id%`、`%station%`；`ship-discarded` 支持 `%id%`、`%station%`、`%hours%`。所有模板都支持 `&` 颜色代码。

### 邮箱方块白名单

```yaml
mailbox:
  size: 45
  # 允许被 /yizhan mailbox bind 绑定的方块（大写 Material 名）
  # SHULKER_BOX 代表所有颜色的潜影盒
  allowed-blocks: CHEST,TRAPPED_CHEST,BARREL,SHULKER_BOX
```

## 物品过滤

插件读取物品 `ItemMeta` 的 PersistentDataContainer（对应 1.20.5+ 的 `minecraft:custom_data` 组件），逐个检查 key：

- key 的命名空间命中 `blocked-namespaces` 时拦截
- key 的完整字符串命中 `blocked-keys` 时拦截
- 物品材质名命中 `blocked-materials` 时拦截（原版物品也可拦，如 `paper`、`diamond_sword`）
- `block-custom-model-data: true` 且物品带 CustomModelData 时拦截

**白名单优先**：`allowed-items` 中的条目**优先于以上全部黑名单规则**，命中即放行。每个条目由 `key` 和 `value` 组成，两者都相等（key 忽略大小写，value 区分大小写）才生效。它对 PersistentDataContainer 与 `custom_data` 两条匹配路径都适用：

```yaml
item-filter:
  blocked-namespaces:
    - "nexo"
  allowed-items:
    - key: "nexo:item_id"   # 黑名单会拦下所有 Nexo 物品
      value: "coin"         # 但只放行这一个
```

**按外观放行（26.3 的数据包物品）**：很多数据包物品（例如森罗物语 `kaleidoscope:*`）没有 PDC、也没有 `custom_data`，只有 `minecraft:item_model`。这类物品用 `key: "minecraft:item_model"` 放行，`value` 支持 `*` 通配或前缀匹配：

```yaml
allowed-items:
  - key: "minecraft:item_model"
    value: "kaleidoscope*"   # 覆盖 kaleidoscope / kaleidoscope_road / kaleidoscope_cookery
```

拦截发生的时机有两处，双重校验：

1. 物品放入发货区的瞬间
2. 点击「发货」时的全量扫描

默认放行，只有配置中列出的标记才会被拒绝。

**排查物品键值**：手持目标物品执行 `/yizhan debugitem`，会直接打印该物品的 PDC 键值对与 `custom_data` 键值对（形如 `nexo:item_id = "coin"`）、CustomModelData 和拦截判定。把命名空间补进 `blocked-namespaces` 即可拦截，或把 `key` / `value` 填进 `allowed-items` 精确豁免。开启 `debug: true` 后，拦截与发货事件也会写入控制台日志。

## HTTP API（礼物投递）

给外部网站用：网站只能传「礼物 id + 数量」，物品由管理员在游戏里用 `/yz gift set` 定义，以 `ItemStack` 原始字节存数据库（**不接受**网站传任何物品 / NBT / 组件，从根上杜绝注入）。投递路径**不反序列化**：邮箱里写入的就是设置时那串字节（自定义名、lore、附魔、PDC、custom_model_data、容器内容全都在）。投递目标是玩家**邮箱**，玩家离线也能收到，上线后在邮箱里领取。

默认**关闭**，且只在需要收礼物的那台子服上打开一份（多台同时开会出现「同一订单在两台各发一次」）。接口只监听 `127.0.0.1`，外部访问必须走 SSH 隧道。

### 配置

```yaml
api:
  enabled: false            # 打开后才启动监听
  host: 127.0.0.1           # 只监听回环地址
  port: 8791
  api-key: ""               # 必填；留空会拒绝启动并打警告（openssl rand -hex 32）
  max-body-bytes: 8192      # 请求体上限，超过返回 413
  rate-limit-per-minute: 60 # 每个来源 IP 每分钟最多请求数，0 = 不限
  max-amount-per-request: 9 # 单次 amount 上限（1..64）
# 礼物目录不在这里配置：管理员在游戏内 /yz gift set <id> 定义，存数据库（见下）

gift:
  # 单个礼物最多多少件（每件占邮箱一格）。默认跟随 mailbox.size（默认 45），夹到 1..54。
  max-items: 45
```

- **容量算式**：`slots_used = 礼物件数 × amount`。默认 `mailbox.size = 45`、`gift.max-items = 45`，所以 45 件的礼物只能 `amount = 1`；`amount > 1` 会按顺序被 `507 mailbox_full` 拒掉（这是预期行为，网站要自己按 `slots_used` 算，别盲目重试）。
- 想一次发很多件：要么把礼物拆小，要么接受 `done_overflow`（超出 45 格的部分进 `yz_mailbox_overflow` 待领取队列）。

- 重启或 `/yizhan reload` 后生效；启动日志会打印 `API 监听 http://127.0.0.1:8791（礼物目录 N 个）`，**不会**打印密钥。
- 礼物目录由管理员在游戏内定义（`/yz gift set`），物品以 `ItemStack#serializeAsBytes()` 的原始字节存进数据库；投递时把这些字节**原样写进邮箱**（不反序列化、不清洗、不 re-encode），所以 `yz_mailbox_items.item_data` 与 `yz_gift_items.item_data` 字节相同。
- 网站只能传礼物 id，**不能**传材质 / NBT / 组件，从根上杜绝注入。
- 投递是「安静入库」：只把物品写进玩家邮箱（离线玩家同样收得到，邮箱按 UUID 存），不额外推送聊天通知，避免网站批量调用时给玩家刷屏。

### 礼物定义（游戏内）

礼物目录存在数据库里（`yz_gifts` / `yz_gift_items`），由管理员用主手物品定义；API 只是把这份快照原样发出去。

| 命令 | 说明 |
|---|---|
| `/yz gift set <id> [显示名...]` | 把主手物品设为礼物（覆盖同名礼物，件数重置为 1）；显示名支持中文和 `&` 颜色码 |
| `/yz gift add <id>` | 把主手物品追加到已有礼物（上限 `gift.max-items`，默认跟随 `mailbox.size`） |
| `/yz gift list` | 列出 id / 显示名 / 件数 / 首件材质 |
| `/yz gift info <id>` | 查看每件的材质、数量和自定义名 |
| `/yz gift remove <id>` | 删除礼物及其全部物品快照 |
| `/yz gift give <玩家> <id> [份数]` | 管理员手动发放（走邮箱），用于自检 |

- 礼物 id：1-32 位小写字母、数字、下划线或短横线。
- 主手必须是物品；`set` / `add` 存的是**字节快照**，之后改配置、升级插件都不影响已存的礼物，需要变更就重新 `set`。
- 验收「完全一致」请**比数据库里的 blob sha256**，不要用「取出来重新序列化再比对」：

  ```bash
  # 1) 设一件带自定义名 + 附魔 + PDC 的钻石剑，然后发给自己
  /yz gift set test1 &b测试剑
  /yz gift give <自己> test1

  # 2) 直接比对两边的 blob（脚本见下）
  bash tools/verify-gift-bytes.sh test1 <自己 UUID> <起始 slot> <结束 slot>
  ```

  > 为什么不能比 SNBT / 重新序列化后的字节：26.3 的 `CompoundTag` 底层是 `HashMap`，**键顺序本身不稳定**，反序列化再序列化可能把 `components` 里的键换顺序（gzip 长度也会跟着变），而物品语义其实一致。只有库里的原始 blob 才是准绳；`yz_gift_items.item_data` 首字节应为 `1F 8B`（gzip 魔数）。

  `tools/verify-gift-bytes.sh` 用 `mysql --batch --raw --skip-column-names` 把 blob 落盘（`--raw` 防转义、读完 `rstrip(b'\n')` 防尾部换行污染），逐个算 sha256 并要求邮箱里的每件都能在礼物里找到同 sha256 的快照；全相同退 `0`，有差异打印 slot + 两侧 sha256 并退 `1`。

### 隧道

```bash
ssh -N -p 22 -L 8791:127.0.0.1:8791 shawn@192.168.3.239
```

之后网站访问 `http://127.0.0.1:8791`。和已有的 `azad_white_api` 一样，不额外开放端口、不配反向代理，隧道的 SSH 账号就是访问控制。

### 鉴权

每个请求都要带密钥，两种头都支持（同时带时以 `Authorization` 为准）：

```bash
curl -H "Authorization: Bearer $YIZHAN_API_KEY" http://127.0.0.1:8791/api/health
curl -H "X-API-Key: $YIZHAN_API_KEY"            http://127.0.0.1:8791/api/health
```

缺失或错误统一返回 `401 {"ok":false,"error":"unauthorized"}`（比较用常量时间，避免时序侧信道）。

### 端点

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/health` | 健康检查 |
| GET | `/api/gifts` | 礼物目录（网站用来渲染按钮） |
| POST | `/api/gift` | 投递礼物 |
| GET | `/api/order/{order_id}` | 查订单结果 |

**`GET /api/health`**

```json
{"ok":true,"version":"1.0.0","server":"survival-1","time":1765000000}
```

**`GET /api/gifts`**（`display` / `name` 已去掉颜色码，纯文本）

```json
{"ok":true,"gifts":[{"id":"daily-bonus","display":"每日礼包","item_count":2,
  "items":[{"material":"DIAMOND","count":3},{"material":"COOKED_BEEF","count":16,"name":"干粮"}]}]}
```

`items` 只暴露材质、数量与自定义名（纯文本），不返回字节 / PDC；`count` 是**单件**的数量，`item_count` 是礼物件数。

**`POST /api/gift`**

```json
{"player":"Steve","gift":"daily-bonus","amount":1,"order_id":"order-2026-001"}
```

- `player`：玩家名字（1-16 位字母数字下划线）或 36 位 UUID；回应里都会回填 `name`/`uuid`（UUID 查不到名字时 `name` 回显 UUID 字符串）。
- `gift`：数据库里由 `/yz gift set` 定义过的 id。
- `amount`：1..`max-amount-per-request`（默认 9），表示「整份礼物发几份」：每份都包含礼物的全部件数，逐件独立占一个邮箱槽位（可堆叠物品也不合并）。
- `order_id`：可选，**幂等键**，`[A-Za-z0-9._:-]` 1-64 位；不传则服务端生成 `auto-<uuid>`。

成功（`200`）：

```json
{"ok":true,"player":{"name":"Steve","uuid":"069a79f4-44e9-4726-a5be-fca90e38aaf5"},
 "gift":"daily-bonus","amount":1,"slots_used":2,"mailbox_used":12,
 "order_id":"order-2026-001","overflowed":false,"status":"done"}
```

错误（统一 `{"ok":false,"error":"..."}`）：

| HTTP | `error` | 场景 |
|---|---|---|
| 400 | `invalid_request` | 缺字段 / 类型错 / `amount` 越界 / `order_id` 字符非法 |
| 401 | `unauthorized` | 密钥缺失或错误 |
| 404 | `unknown_gift` | 礼物 id 不在目录里 |
| 404 | `unknown_player` | 玩家解析不到 |
| 404 | `not_found` | 路径不存在 / `unknown_order`（查订单） |
| 405 | `method_not_allowed` | 方法不对（带 `Allow` 头） |
| 409 | `duplicate_order` | `order_id` 重复，响应里带第一次的结果 |
| 413 | `body_too_large` | 请求体超过 `max-body-bytes` |
| 429 | `rate_limited` | 超过每 IP 每分钟限额 |
| 500 | `delivery_failed` / `gift_invalid` | 写库失败 / 礼物没有可用的物品快照 |
| 507 | `mailbox_full` | 邮箱放不下，**直接拒绝、不丢东西**；响应含 `slots_used` / `mailbox_used` / `mailbox_size` |

**`GET /api/order/{order_id}`**

```json
{"ok":true,"status":"done","player":{"name":"Steve","uuid":"..."},"gift":"daily-bonus",
 "amount":1,"slots_used":2,"order_id":"order-2026-001","created_at":1765000000123}
```

`status`：`pending`（正在投递）/ `done` / `done_overflow` / `failed`。

### 幂等语义

先插 `yz_api_orders` 再发货，`order_id` 是主键：

- 重复请求命中主键冲突 → 不重复发货，返回 **409 `duplicate_order`**，响应里带第一次的 `player` / `gift` / `amount` / `slots_used` / `status`，网站可直接认定「这单已经处理过」。
- 网站超时重试时，建议先 `GET /api/order/{order_id}` 看状态，再决定是否重发。
- 投递写库失败会把该行标成 `status='failed'`，此时用**同一个 order_id 重试会被 409 挡住**，换一个新 `order_id` 重新发起即可。

### 溢出（邮箱满）

投递前会算这次要占多少格（`slots_used`），超出邮箱剩余容量就直接 `507`，不会出现「收了一半」。但邮箱容量是 45 格、真正写库时是加锁事务，极端并发下仍可能瞬间溢出到 `yz_mailbox_overflow`（待领取队列）：这种情况**不报错**，正常返回 `200`，但：

- 响应里 `"overflowed": true`
- 订单 `status` 记为 `done_overflow`

网站可以据此提示玩家「东西太多，进待领取队列了，清理邮箱后自动补入」。查询订单时看 `status` 即可区分。

### 审计与限流

- 每次成功投递都在 `yz_api_orders` 留一行：`order_id` / `player_uuid` / `player_name` / `gift_id` / `amount` / `slots_used` / `status` / `created_at`（epoch 毫秒）。
- 限流按**来源 IP** 做 60 秒滑动窗口（隧道场景下都是 `127.0.0.1`，等于全局共享 `rate-limit-per-minute` 配额），超限 `429`。需要放宽就调 `rate-limit-per-minute`，设为 `0` 关闭限流。

### 本地冒烟（不启动服务端）

`tools/api-smoke/` 里有一份不依赖 Bukkit / MySQL 的冒烟测试：它用 `com.sun.net.httpserver` 真起一个监听 `127.0.0.1` 的假服务端，用真实 HTTP 请求覆盖配置解析、鉴权、限流、路由、请求体上限和礼物目录 JSON（玩家解析与真实投递要 Bukkit，不在覆盖范围内）。

```bash
# git-bash / Linux / macOS 均可；需要 JDK 21 和 python（用来拼 classpath）
export JAVA_HOME="/c/Program Files/Zulu/zulu-21"
export YZ_API_KEY="$(openssl rand -hex 16)"   # 可选：不设则每次随机生成，绝不写死到文件
bash tools/api-smoke/run.sh
```

默认只打 `127.0.0.1:18791`（限流用例用 `18792`），不动任何线上服务、不读线上配置，可以放心在开发机上跑。

## 数据表

插件启动时自动创建（表名带 `table-prefix`）：

| 表 | 用途 |
|---|---|
| `yz_stations` | 驿站定义：位置、模式、容量、缓冲、version |
| `yz_routes` | 单向路由：起点、终点、可选缓冲、快递费 |
| `yz_shipments` | 发货单：状态、出发时间、到达时间、发件人 |
| `yz_shipment_items` | 在途包裹内的物品快照 |
| `yz_station_items` | 驿站收件箱内的物品 |
| `yz_notifications` | 玩家待发送通知，用于离线 / 跨服补发 |
| `yz_mailbox_items` | 各玩家邮箱内的物品，按 `player_uuid` + `slot` 组织 |
| `yz_daily_claims` | 每日奖励领取记录，按玩家记录最后领取日期 |
| `yz_daily_rewards` | 登记的每日奖励模板物品（`/yizhan dailyreward add` 存入），按 `slot` 组织 |
| `yz_mailbox_overflow` | 邮箱满时暂存的待领取邮件，按写入顺序（FIFO）补入邮箱 |
| `yz_discarded_items` | 投递超时丢弃的物品暂存，管理员用 `/yz discarded` 领取 |
| `yz_item_templates` | 可按代号发放的自定义物品模板，`/yz item add` 登记，`/yz mail give <玩家> <代号> <数量>` 发放 |
| `yz_player_mailbox_blocks` | 各玩家在各子服的邮箱方块绑定位置（玩家自绑与管理员代绑都写这里） |
| `yz_mailbox_blocks` | 各子服的**公共邮箱方块**坐标（每服一条，主键 `server_id`） |
| `yz_mail_contacts` | 玩家通讯录：`owner_uuid` + `contact_uuid` + `server_id` 唯一，记录右键加过的人 |
| `yz_gifts` | 礼物目录元数据：`gift_id` 主键、显示名、定义所在服务器、创建/更新时间 |
| `yz_gift_items` | 礼物物品快照：`gift_id` + `seq` 主键，`item_data` 为 `ItemStack` 原始字节（gzip） |
| `yz_api_orders` | HTTP API 礼物投递订单：`order_id` 主键做幂等，记录玩家、礼物、数量、占用格数、状态与时间 |

物品以 `ItemStack#serializeAsBytes()` 序列化后存 `LONGBLOB`。

## 运行机制

**发货**：玩家点击「发货」时，插件创建一条 `yz_shipments` 记录（`arrive_at = 当前时间 + 缓冲秒`），并把发货区物品写入 `yz_shipment_items`。物品随后从发货区移除。

**投递**：每个子服有一个异步定时任务，按 `poll-interval-seconds` 扫描 `status='IN_TRANSIT'` 且 `arrive_at` 已到的发货单。投递前做状态 CAS：

```sql
UPDATE yz_shipments SET status='DELIVERED' WHERE id=? AND status='IN_TRANSIT'
```

只有受影响行数为 1 的子服才真正执行入库，因此多个子服同时运行也只会投递一次。

**收件箱写入**：发货前先预检 —— 「目标驿站收件箱已占槽位 + 在途包裹堆数 + 本次堆数」超过驿站容量时直接拒绝发货并提示清理。投递时再做一次空槽校验并做状态 CAS；若此刻仍放不下（并发发货或发货后被塞满），本次投递回滚、保留在途状态，给发件人推送一次「目标驿站已满」提示（只推一次，不刷屏），下一个轮询周期继续重试。超过 `shipment.discard-after-hours`（默认 24 小时）仍未投进，终止发货单（置 `DISCARDED`）并把物品暂存到 `yz_discarded_items` 表，管理员用 `/yz discarded` 打开 GUI 取出。

**并发保护**：收件箱取出物品后，关闭界面时按 `version` 乐观锁回写；若期间被其他操作修改，会提示重新打开，不会覆盖别人的数据。

**通知**：发货时直接给操作玩家发送「发货成功」消息。投递成功后把「包裹已到达」写入 `yz_notifications`；若发件人此刻恰好在本子服在线则立即发送，否则保留为未送达，玩家下次在任意子服上线时（延迟 1 秒）自动补发并标记已送达。通知领取使用 `SELECT ... FOR UPDATE` + 标记，多个子服同时上线不会重复发送。

**邮箱投递**：`mail send` / `mail give` / 每日奖励都走同一条路径 —— 把物品写入目标玩家 UUID 的 `yz_mailbox_items`，并用 `yz_mailbox_overflow` 兜底：邮箱满时放不下的邮件按写入顺序暂存，**不再丢弃**；玩家清理出空位后点邮箱界面的「重新领取」即可补入。暂存件数会写进邮件通知里。

**每日奖励**：玩家登录后 1 秒触发。先汇总奖励物品（`yz_daily_rewards` 里登记的模板物品 + `daily-reward.items` 配置的原版材质），为空则不标记领取；否则用 `yz_daily_claims` 记录最后领取日期并做当日去重（`INSERT IGNORE` + `UPDATE ... WHERE claim_date<>?`），因此多子服重复登录也只会发一次，**离线期间不补发**。

## 界面说明

| 界面 | 槽位 | 功能 |
|---|---|---|
| 选择页（both 模式） | 11 / 15 / 22 | 发货 / 收件箱 / 关闭 |
| 发货区 | 0-44 内为物品区 | 放入待发货物品 |
| 发货区 | 45 | 关闭 |
| 发货区 | 46 | 快递费槽（放入匹配 `currency-key` / `currency-value` 的货币物品） |
| 发货区 | 47 | 切换到收件箱（仅 both 模式） |
| 发货区 | 48 | 切换目的地（多路由时） |
| 发货区 | 49 | 点击发货 |
| 发货区 | 53 | 信息（在途发货单、快递费要求等） |
| 收件箱 | 0-44 内为物品区 | 取出物品，禁止放入 |
| 收件箱 | 49 | 全部领取 |
| 收件箱 | 53 | 信息（容量占用、在途到达数） |
| 邮箱 | 0 至 `mailbox.size`-1 | 取出 / 放入物品 |
| 邮箱 | 底部第 1 格 | 关闭 |
| 邮箱 | 底部第 5 格 | 全部领取 |
| 邮箱 | 底部第 7 格 | 重新领取（把暂存的邮件按序补入邮箱空位） |
| 邮箱 | 底部第 9 格 | 信息（容量占用） |

未点击「发货」就关闭界面，或切换到收件箱时，发货区内的物品会原样退回玩家背包（背包满则掉落原地）。

## 已知限制

- **发货区不持久化**：未点击发货的物品只存在于界面里，此时服务器崩溃会丢失。物品一旦点击发货写入数据库，就不会丢。
- **界面读取为同步查询**：打开收件箱或邮箱时会同步读一次数据库，数据量大时可能有短暂卡顿。
- **邮箱不实时刷新**：界面打开期间收到的新邮件不会即时出现（保存已改为按槽增量更新，不会再被覆盖丢失），关闭后重新打开即可看到，届时也会收到邮件通知。
- **邮箱暂存需手动补领**：邮箱满时收到的邮件暂存在 `yz_mailbox_overflow`，需要在邮箱界面点「重新领取」补入；不自动补入，避免打开界面时物品突然出现。
- `allow-cancel-shipment` 与 `max-station-size` 为预留配置，当前版本尚未生效。
- 驿站方块与邮箱方块会拦截原版右键交互，建议绑定在普通方块（或专用装饰方块）上，避免与原版容器功能混淆。
- 邮箱方块（含公共邮箱方块）被破坏后不会自动解绑，需要重新 `/yz mailbox bind` 或 `/yz mailbox public bind` 到新位置。

## 目录结构

```text
src/main/java/com/azadkuu/yizhan/
  YizhanPlugin.java          插件入口
  command/                   命令与 Tab 补全
  config/                    配置读取
  model/                     驿站、路由、发货单等数据模型
  storage/                   存储接口与 MySQL 实现
  service/                   物品过滤、发货逻辑、邮箱与每日奖励、到货通知
  gui/                       虚拟容器界面
  listener/                  方块交互、容器事件、上线补发通知
  task/                      投递轮询任务
  util/                      物品序列化、消息工具
src/main/resources/
  plugin.yml
  config.yml
```
