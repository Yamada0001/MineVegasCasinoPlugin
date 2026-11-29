# MineVegasCasinoPlugin

面向 Paper API 的赌场机器插件，提供七种展示实体机器、Vault 金币下注、消费积分商店、排行榜、CSV 流水和游戏内管理面板。当前 Maven 项目版本为 `1.1.3-reconstructed`。

> 本文依据本仓库源码、默认配置、命令路由与 CI 工作流整理。构建和独立回归不等于 Minecraft 实服验证；不据此承诺任何未验证的服务端、客户端或经济插件版本组合。

## 运行条件与下载

- **API 与 Java 要分开看**：[pom.xml](pom.xml) 当前编译依赖为 `paper-api:26.2.build.129-stable`，输出 Java 21 字节码；[plugin.yml](src/main/resources/plugin.yml) 声明 `api-version: '1.21'`。这不代表支持所有 Minecraft 1.21+ 服务端，也不代表当前 Paper 依赖能用 JDK 21 构建或运行。CI 实际使用 **Temurin JDK 25**；运行 Java 版本应同时满足所选服务端及依赖要求。
- 描述文件声明 `folia-supported: true`，源码有区域/实体调度适配；这是实现声明，不是全版本兼容认证。Folia 路径明确禁用积分商店编辑及带控制台命令的商品兑换，并跳过部分全服实体诊断。
- **Vault 和一个实际提供 Vault Economy 服务的经济插件均需准备好**，例如兼容环境下的 EssentialsX Economy。Vault 是桥接接口，不会凭空提供玩家余额；虽然描述文件写的是 `softdepend: [Vault]`，启动时找不到 Economy 服务仍会禁用本插件。Paper API、VaultAPI 均为 `provided` 依赖，不打进插件本体。
- [正式版本下载](https://github.com/Yamada0001/MineVegasCasinoPlugin/releases/latest)：只把插件本体 `.jar` 安装到服务端 `plugins/`。扫描报告不是插件，`-sources.jar` 也不是可安装本体。
- [CE 资源资产来源](https://github.com/Yamada0001/MineVegasCasinoPlugin/releases#release-ce-latest)是移动标签 **`ce-latest`**，不是 stable `/releases/latest`。当前指定资源为 `MineVegasCasino-CE-2.zip`；后续以该标签实际资产为准。

### 插件与资源包不是一回事

机器源码使用 `roulettecasino:block/...` 自定义模型键。指定 CE ZIP 是供 **CraftEngine** 加载的资源工程，不是可直接发给玩家的原版 Minecraft 资源包，不是 ItemsAdder / Oraxen 工程，也不是 Bukkit 插件或 CraftEngine 插件本身。

按 `ce-latest` 的发布说明，将 ZIP 内的 `MineVegasCasinoPlugin/` 完整解压到 CraftEngine 的 `resources/` 数据目录，使其包含 `resources/MineVegasCasinoPlugin/pack.yml` 与 `resources/MineVegasCasinoPlugin/resourcepack/`；安装兼容的 CraftEngine 后执行 `/ce reload all`。若 CraftEngine 数据目录位于 `plugins/CraftEngine/`，对应位置就是 `plugins/CraftEngine/resources/MineVegasCasinoPlugin/`。再按 CraftEngine 的资源包生成与分发配置让客户端加载，保留包内的许可与署名文件。

本插件源码没有自动下载或向玩家自动下发资源包的实现，也没有直接依赖 CraftEngine API。服主需要另外配置资源托管/下发，或让玩家自行加载正确的客户端资源包；模型缺失时先排查资源包是否实际加载、模型键是否存在，不要把 ZIP 放进 `plugins/` 当插件启动。

## 安装与首次使用

1. 备份世界、经济插件数据以及已有的 `plugins/MineVegasCasinoPlugin/`；关闭服务器后安装或替换本体 JAR，避免同一插件存在多个版本。
2. 安装 Vault 及经济实现，完成资源配置，再完整启动服务器。检查启动日志中的经济提供者名称、配置警告及机器生成日志；缺少经济服务或老虎机有效符号不足时，插件无法正常启用。
3. 首次运行生成 `plugins/MineVegasCasinoPlugin/config.yml`、`shop.yml`、语言目录及运行数据。编辑配置后可执行 `/slot 管理 重载`，但重载会中断正在进行的牌局/动画并尝试退款，不是无影响的热切换。
4. 管理员在游戏内执行 `/slot 管理 面板`，或直接创建：

   ```text
   /slot 管理 创建 大厅老虎机 老虎机
   /slot admin create poker01 poker
   ```

5. 创建锚点取玩家水平朝向前方约 1.2 格所在的方块坐标，不是远处准星选中的方块。预留足够空地，锚点不能是实心方块。名称限 1～24 个英文字母、数字、中文、`_`、`-`，且必须唯一；省略类型默认创建老虎机。
6. 玩家右键机器打开菜单，选择下注档位并启动游戏。默认档位为 `10 / 50 / 100 / 500 / 1000`，默认注额 `50`；金币由 Vault Economy 扣取和派发，积分是另一套内部余额。

## 七种机器

下表是**默认基础规则，单机派彩系数为 1 时**的说明；列出的倍率是总派彩倍数，不应再次额外加回本金。不要把配置注释中的理论回收率当作当前实测收益或获利保证。

| 机器 | 创建类型（中 / 英） | 玩法与基础结算 |
| --- | --- | --- |
| 三轴老虎机 | `老虎机` / `slot` | 从左往右前两轴相同即按 `pair` 派彩；三轴全同改按 `triple`，不叠加。符号权重、赔率、外观索引在 `symbols` 配置。 |
| 财富轮盘 | `财富轮盘` / `wheel` | 16 个扇区，按权重抽取，不是等概率；基础倍率为扇区值除以 `wheel.divisor`，默认除数 4、最高 5 倍。 |
| 鸭子赛跑 | `鸭子赛跑` / `derby` | 押四条赛道之一；默认冠军派 270%、亚军派 30%，其余不派彩，可修改 `derby` 配置。 |
| 弹珠机 | `弹珠机` / `plinko` | 8 层、9 个口袋；倍率从左到右为 `7 / 3 / 1 / 0.5 / 0.25 / 0.5 / 1 / 3 / 7`，基础落袋概率为二项分布。 |
| 轮盘赌桌 | `轮盘赌桌` / `roulette` | 37 格：18 红、18 黑、1 绿零；押颜色，红黑命中派 1.54 倍，绿零命中派 27.75 倍。 |
| 二十一点 | `二十一点` / `blackjack` | 6 副牌，庄家软/硬 17 均停；普通赢派 1.45 倍，天然两张 21 点派 2 倍，和局退注。前两张可加倍，无分牌/保险。 |
| 扑克桌 | `扑克桌` / `poker` | 可选单人对庄或 2～3 人多人局；两种模式的下注、派彩和倍率适用范围不同，见下文。 |

轮盘赌桌、二十一点、弹珠机和扑克的基础派彩表在 Java 源码中，不是任意新增 YAML 键就能更改。财富轮盘除数建议保持 4；改变基础数字或使用单机系数后，模型上印刷的倍率不会自动重画，请向玩家说明以界面实际预览为准。

## 命令与权限

主命令 `/slot`，别名 `/slots`、`/mvcs`。中文和英文命令同时可用，不随显示语言切换而失效；游戏内帮助可点击填入命令，Tab 按权限补全。下表的 `|` 表示二选一，不是输入字符。

### 玩家命令

| 中文 | 英文 | 说明 |
| --- | --- | --- |
| `/slot 帮助` | `/slot help` | 帮助；直接 `/slot` 也显示帮助。 |
| `/slot 下注 <金额>` | `/slot bet <amount>` | 必须是配置档位中的整数；保存个人选择。 |
| `/slot 回报率` | `/slot rate` | 查看各类机器累计投入/派出计算的实测回报率；不是修改概率。 |
| `/slot 总账 [今日]` | `/slot stats [today]` | 查看全服/今日账；默认仅管理员，`stats.public: true` 才向有使用权限的玩家开放。 |
| `/slot 总账 我的` | `/slot stats me` | 查看个人账，不受全服账公开开关限制。 |
| `/slot 积分 [我的]` | `/slot points [me]` | 查看积分并打开兑换商店。 |

### 管理命令

以下均需 `minevegascasino.admin`；创建、面板、商店编辑需要玩家在游戏内操作。

| 中文 | 英文 | 说明 |
| --- | --- | --- |
| `/slot 管理 [帮助]` | `/slot admin [help]` | 管理帮助。 |
| `/slot 管理 面板` | `/slot admin panel` | 打开管理 GUI，另需面板权限。 |
| `/slot 管理 创建 <名称> [类型]` | `/slot admin create <name> [type]` | 创建七种机器。 |
| `/slot 管理 删除 <名称>` | `/slot admin remove <name>` | 删除指定机器；聊天命令本身不提供 GUI 的二次确认。 |
| `/slot 管理 列表` | `/slot admin list` | 机器位置、局数、累计投入/派出。 |
| `/slot 管理 倍率 <机器> [系数]` | `/slot admin factor <machine> [factor]` | 省略系数为查询，填写则修改；亦可使用 `multiplier`。 |
| `/slot 管理 赔率` | `/slot admin odds` | 查看老虎机基础符号赔率及概率，不是某台机器系数调整后的总表。 |
| `/slot 管理 实体 [清理]` | `/slot admin entities [fix]` | 检查机器实体；可清理多余实体及补全缺件，跨区域限制以返回结果为准。 |
| `/slot 管理 体检` | `/slot admin doctor` | TPS、内存、实体诊断；Folia 下部分统计跳过。 |
| `/slot 管理 调试 [列表]` | `/slot admin debug [list]` | 查看下一局调试挂载与用法。 |
| `/slot 管理 调试 <玩家> <机器> [最高\|跟注\|编号]` | `/slot admin debug <player> <machine> [max\|hit\|number]` | 给支持的机器挂载下一局结果；目标合法性由机器类型校验，并非每种类型都支持。 |
| `/slot 管理 调试 取消 <玩家>` | `/slot admin debug off <player>` | 取消指定玩家调试。 |
| `/slot 管理 调试 清空` | `/slot admin debug clear` | 清空调试；调试取用即删除，测试后应主动清空，不要依赖重载清理。 |
| `/slot 管理 商店` 或 `/slot 积分 编辑` | `/slot admin shop` 或 `/slot points edit` | 编辑积分商店。 |
| `/slot 积分 查询 <玩家>` | `/slot points look <player>` | 查询已登录过的玩家积分/消费。 |
| `/slot 积分 发放\|扣除\|设置 <玩家> <数量>` | `/slot points give\|take\|set <player> <amount>` | 数量为非负整数。 |
| `/slot 总账 <玩家>` | `/slot stats <player>` | 查询其他玩家账目。 |
| `/slot 管理 重载` | `/slot admin reload` | 中断对局并尝试退款，重载配置、语言和商店，重建机器展示。 |

| 权限 | 默认 | 用途 |
| --- | --- | --- |
| `minevegascasino.use` | 所有人 | 使用机器、下注、个人账及积分商店等玩家功能。 |
| `minevegascasino.admin` | OP | 管理命令、账目及积分管理；不代替玩家功能的 `use` 检查。 |
| `minevegascasino.admin.panel` | OP | 与 `admin` **同时满足**才能使用管理面板。 |
| `minevegascasino.shop.commands` | `false` | 编辑执行服务器控制台命令的商品；应仅明确授权给可信管理员，不能认为有 `admin` 或 OP 就自动授予此独立权限。 |

面板包含创建/分页选择机器、删除确认、派彩系数、基础赔率、实体检查/清理、体检、下一局调试、重载确认、商店、积分查询/增减/设置和总账入口。操作会重新校验权限，普通管理操作以当前玩家身份进入命令执行器，不借控制台绕权。聊天输入可用 `取消`、`cancel` 或 `q` 退出，输入等待上限为 120 秒。

## 每台机器的派彩系数

```text
/slot 管理 倍率 大厅老虎机
/slot 管理 倍率 大厅老虎机 0.8
/slot admin factor poker01 1
```

- 默认 `1`，合法范围是 **0～100 的有限数字**，允许小数；`0` 关闭受系数影响的赌场派彩，但不会禁止下注。设置保存在 `machines.yml` 中的 `payout-factor`；旧机器缺少此字段默认 1，无效字段回退 1 并告警。
- 系数改变的是**基础结算金额**，不是抽奖权重、发牌、中奖图案概率、下注额或多人底池抽水。受影响的结算先按各游戏原有规则算出基础金额，再乘系数并按 `HALF_UP` 四舍五入到整数金币；原有基础计算本身可能先取整。
- 普通赌场中奖按**总派彩**缩放，而非只缩放净利润。例如二十一点下注 100、普通赢基础派 145，系数 2 时派 290；不是“本金 100 + 利润 45×2”。财富轮盘或弹珠机的基础 1 倍落点仍属于普通派彩，也会缩放，并非受保护的和局退款。
- **例外不缩放**：中断退款；二十一点和局退注；单人扑克和局退还的全部押注；单人扑克庄家不够牌时退还的押注部分。最后一种若有牌型奖励，只缩放奖励部分。单人扑克正常胜局则缩放整个基础总派彩。
- **多人扑克完全不使用该系数**：底池始终按下面的多人结算规则处理。单台扑克桌上的系数仅影响单人对庄。
- 机器有未完成对局时拒绝改系数，进行中的任务保留开局系数；超出安全派彩范围时会拒绝相关开局/操作。GUI 显示系数与预计金额，但模型贴图不会同步修改。

## 扑克：单人与多人

### 单人对庄

先扣 1 份底注，双方各两张底牌；看到前三张公共牌后可弃牌，或再押 **2 份底注**继续，共押 3 份。五张公共牌翻完后，从自己的底牌与公共牌中选最佳五张。

庄家至少一对 4 才够牌。系数为 1 时：普通胜局总派 `5×底注 + 牌型奖励`；庄家不够牌派 `3×底注 + 牌型奖励`；和局退 `3×底注`；输或弃牌不派。奖励按底注计：同花 1、葫芦 3、四条 8、同花顺 15、皇家同花顺 50 倍，顺子及以下为 0。实际系数适用规则见上一节，不要把多人规则用于单人模式。

### 2～3 人多人局

- 点击明确的空座入座，入座免费；首位入座者为房主，换座不会转移房主。有人入座后锁定本桌底注，房主在至少两人入座且状态检查通过后开局，此时才扣每人的底注。
- 每人两张暗牌，翻牌（三张）、转牌（一张）、河牌（一张）分别进行下注轮。无差额时可过牌，有差额时跟注补足；加注为补差额后再增加当前最小加注额，当前界面使用该最小值（每街初始为一份底注）。
- 加注后其他未弃牌玩家必须再次响应，可继续再加注；跟齐且所有人响应完才进入下一街，不是每人只做一次跟注/弃牌。每街下注目标有 `1,000,000,000,000` 上限。
- **不支持全押、边池或自定义全押金额**；余额不足不能进行对应跟注/加注，可以弃牌。30 秒不操作自动弃牌；弃牌者已投入金额留在池中。
- 最佳五张牌比较决定赢家；总派彩为底池的 **80% 向下取整**，即 20% 抽水。并列赢家平分，整数余数归结算顺序中的首名赢家；不再套单机系数或单人牌型奖励表。
- 关闭界面不等于取消整桌；可右键桌子重新查看。正常维护中断会尝试退回已收押注；退款或派彩失败会记录日志，需要服主依据经济记录人工核对，不能承诺跨插件交易自动回滚。

## 配置、积分和语言

### 常用配置

- `bet.tiers` / `bet.default`：正整数下注档位，默认值必须属于档位；界面最多显示 8 档，勿配置过多。
- `symbols`：老虎机符号 `weight / pair / triple / face / material / name`；`face` 只决定外观索引，不改变概率。权重和赔率修改后查看启动日志及 `/slot 管理 赔率`。
- `wheel.divisor`、`derby.champion-percent / second-percent`：对应基础派彩；不要用财富轮盘除数冒充单机系数。
- `broadcast.min-multiplier / min-payout`：大奖广播门槛；`rank.enabled / size`：排行榜；`stats.public`：全服账公开开关。
- `render.view-range`：展示实体可见距离系数；`render.keep-loaded`：是否常驻机器区块。机器多时同时关注客户端模型渲染量、区块常驻开销与服务端体检结果。
- `ledger.enabled / keep-days`：CSV 流水开关与保留天数，默认 60 天，0 为不清理；`points.enabled / per`：消费积分开关及兑换比例，默认消费 10 金币计 1 积分。

积分按已结算投入累计，不是按净输金额；中断退款局不按正常消费计入。积分商店最多展示 21 件商品，在 `/slot points edit` 中可上架物品原件并设置价格、数量、名称、说明、排序和发货命令。`shop.yml` 的序列化 `item` 不建议手改；控制台奖励命令中的 `{player}` 替换为兑换者名称，不要授权不可信管理员编辑命令商品。Folia 下商店编辑和命令商品兑换会被拒绝。

### 语言文件与旧配置迁移

`config.yml` 的 `language` 支持 `zh_CN`、`en`，默认简体中文；其他值告警并回退中文。两套语言均会准备到数据目录，修改后执行 `/slot admin reload` 并重新打开界面。

```text
plugins/MineVegasCasinoPlugin/lang/
  zh_CN.yml                 # prefix 等主文件内容
  en.yml
  zh_CN/                    # en/ 下有对应的相同模块
    commands.yml            # 命令与报表
    admin.yml               # 管理面板、倍率、调试
    shop.yml                # 积分商店
    machines.yml            # 机器标签、符号名
    diagnostics.yml         # 服务、配置告警与诊断
    common.yml              # 通用消息
    games/                  # slot / wheel / derby / plinko /
                            # roulette / blackjack / poker.yml
```

- 消息前缀改 `lang/<语言>.yml` 顶层 `prefix`；其余文案改对应模块，保留 YAML 结构、`{0}` 等位置参数、具名占位符和需要的颜色格式。值应为字符串，不要复制相同键到多个模块。
- 老版单文件 `lang/zh_CN.yml`、`lang/en.yml` 会先备份为 `<语言>.yml.pre-modules.bak`，再按键拆入模块；已有模块同名自定义值优先，旧文件自定义内容尽量保留。少量已过时的多人扑克默认规则文本会使用新默认值，不继续迁移旧玩法描述。
- 主文件保留前缀/语言类配置，旧 `msg.prefix` 自定义前缀有兼容迁移。旧 `machine.*`、`msg.*`、符号 `name` 等非默认自定义内容仍可能优先于语言默认值；切换语言不会自动翻译用户自定义名称、商品或任意文本。
- 缺失文案使用打包默认值回退；文件解析、重复键或读取异常会警告。升级时请连同迁移备份一起保存，不要直接覆盖整个自定义语言目录。

## 数据备份与故障排查

建议暂停玩家操作，**正常停服后**同时备份本插件目录、世界以及经济提供者的数据；本插件目录不包含 Vault 余额本体。恢复时保持这些数据的时间点一致，避免只恢复积分或机器而未恢复经济余额。

| 路径（相对 `plugins/MineVegasCasinoPlugin/`） | 内容 |
| --- | --- |
| `config.yml`、`shop.yml`、`lang/` | 玩法、商店及自定义语言。 |
| `machines.yml` | 机器位置、类型、累计投入/派出及每机 `payout-factor`。 |
| `players.yml` | 玩家个人下注选择。 |
| `ranking.yml` | 每台机器玩家累计投入排行。 |
| `points.yml` | 玩家积分、消费与兑换数据。 |
| `ledger/YYYY-MM-DD.csv` | 每日结算流水；账目查询依赖所保留的数据，删除/过期会影响历史可查范围。 |

启动还会处理 `ranking.yml.pending`、`machines.yml.pending`、`players.yml.pending`、`points.yml.pending`：备份旧正式文件为 `.bak_pending_<时间戳>`，应用待处理文件后删除它。不要把 `.pending` 当作可随意清除的缓存；还原备份时一并核对，避免下次启动覆盖刚恢复的数据。语言迁移的 `.pre-modules.bak` 也应纳入备份。

常见排查顺序：先看启动日志确认 Economy 服务及配置可用，再检查资源包；机器异常用 `/slot admin entities` 检查，确有冗余再清理；卡顿用 `/slot admin doctor` 区分服务端 TPS 与客户端模型渲染压力。日志出现扣款、派彩或退款失败时，保留 CSV、服务器日志及经济提供者记录，逐笔核对后补偿，不要反复触发整局结算。

## 构建、回归与发布

在具备 Maven、Python 3 和合适 JDK 的环境下，从仓库根目录执行；与当前 CI 对齐时使用 **JDK 25**：

```sh
mvn --batch-mode --no-transfer-progress -Dmaven.compiler.release=21 clean verify
python3 verification/verify_build.py
python3 -B -m unittest discover -s verification -p 'test_*.py'
```

Windows 可按本机安装将 `python3` 替换为 `python`。Maven 当前输出 `target/MineVegasCasinoPlugin-1.1.3-reconstructed.jar` 和对应 `-sources.jar`；只安装前者。

[构建验证脚本](verification/verify_build.py)检查 JAR 版本/入口、未被过滤的配置与语言资源、包布局、源码附件及 Java 21 字节码；随后对源码执行严格 javac lint，并基于实际分发 JAR 运行命令、语言、经济防护、商店、Qodana 修复、文本 API 和管理/倍率等独立回归。Python 用例覆盖发布与报告处理。`CompareCore.java` 在该脚本中仅编译，不应描述为已经执行了原版对比。上述流程**不会启动 Minecraft 服务端或真实 Vault 经济实现**；上线前仍需在目标环境测试七种机器、资源显示、扣款/退款、多人牌局、权限、重载及重启恢复。

[GitHub Actions 工作流](.github/workflows/build-release.yml)对分支推送、PR 和手动触发执行构建、回归及新的完整 Qodana Community JVM 扫描；正式发布仅在默认分支为 `main` 且事件是 `main` 推送/手动触发时进行。扫描产物保留供检查；报告包含实际发现，不应把“有报告”解释为“零问题”或实服验收通过。

正式 Release 附件只发布：

1. 本次构建的可安装插件本体 JAR。
2. 原始 `qodana.sarif.json` 扫描报告。
3. 用户指定的 `ce-latest` 最新 CE 资产快照（当前为 `MineVegasCasino-CE-2.zip`）。

发布脚本从 `releases/tags/ce-latest` 解析 CE 资产，以 **asset ID、大小和 SHA-256** 固定下载快照，并在准备前后核对移动标签的资产清单；不是从 stable Latest 随意选 ZIP。`-sources.jar`、校验和、派生报告及发布 metadata 等保留在 CI 内部产物中，不额外上传为正式 Release 附件；发布说明中的校验信息可用于核对本次下载。
