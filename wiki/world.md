[配置 Wiki](README.md) · [开服指南](../README.md)

# 导入大厅地图与设置保护

**查默认配置**　[地图和出生点](reference.md#world) · [进厅状态和保护](reference.md#protection) · [时间和天气](reference.md#time) · [默认能看见谁](reference.md#visibility)

## 从 Paper 或 Leaf 迁移

先保留原服，可在独立目录运行新大厅。导入的是已经建好的方块区块，旧插件的数据、NPC、菜单、出生点与玩家权限需要另行配置。建议继续在建筑服编辑地图，再导出副本。

1. 从同版本建筑服导出已保存、已完整生成的主世界副本。把区域文件放在 `worlds/summer/region/`，直接下一层应看到 `r.0.0.mca` 这类文件。不要把建筑服正在写入的世界目录直接交给大厅。
2. 暂停分流并停服。复制当前 `modules/world/config.yml`、`modules/npc/config.yml`、`modules/hologram/config.yml` 到 `staging/summer/modules/` 下相同的子目录。三份都要有。若更换地图坐标，可将 travel、region、movement 的配置也放进此次暂存目录，缺省会沿用现有配置。
3. 在暂存的 world 配置里将 `source` 改为 `summer`，按实际建筑修改出生点。一起移动 NPC 和全息牌，避免还在旧坐标。先保证脚下有地面、身体与头部空间足够。
4. 在大厅运行目录逐条执行。预检成功才切换，并记下 `previous=` 后的备份 ID。

```sh
java -jar FanCraftLobby-1.0.1.jar --world-check summer
java -jar FanCraftLobby-1.0.1.jar --world-apply summer
java -jar FanCraftLobby-1.0.1.jar --world-check
```

5. 先用 `--local` 检查出生、`/spawn`、掉落救援、NPC 和全息位置，验收后再切回正式启动。出错时停服，执行 `java -jar FanCraftLobby-1.0.1.jar --world-rollback <备份ID>`。回退会恢复世界、NPC、全息和备份中已有的 travel、region、movement 配置。请另行保留原地图和装饰文件，并备份换图后做过的配置改动。

大厅只读缓存副本，忽略 level.dat，不向来源写回。为 `cache/maps/` 预留至少一份区域文件的额外空间。详见 [换图与验收](../docs/26-第八阶段部署与验收.md)。

## 旧版锁链方块

如果 `--world-check` 日志出现 `Unknown block minecraft:chain`，先检查地图是否仍含旧版锁链。1.0.1 发布包带有离线转换工具。在解压后的发布包根目录，用 JDK 25 运行下面的命令。把 `lobby-backup` 换成已停止写入的地图副本目录，里面应有 `region/`。目标目录 `lobby-fixed` 必须不存在，并且位于源目录外。

```sh
java -Xmx160m -cp lobby/FanCraftLobby-1.0.1.jar sdk/acceptance/UpgradeMap.java lobby-backup lobby-fixed
```

工具以只读方式打开源区域，把区块方块调色板里的 `minecraft:chain` 改为 `minecraft:iron_chain`。它保留方块属性，不会替换告示牌文字或物品名称。只输出 `region/*.mca`，不复制玩家数据、实体和插件。支持标准 GZIP、ZLIB 和无压缩区块，遇到不支持的压缩或外置区块会停止。转换失败时不要使用临时目录里的文件。该工具仅处理这项方块更名，其他版本问题需在对应版本的建筑服完成世界升级。

把转换结果中的 `region/` 放进上述新世界目录。继续执行 `--world-check`，检验出生点和各处 NPC 周边的区块，不要跳过安全检查或覆盖线上世界。

## modules/world/config.yml

下方是**不需要自备地图**的完整测试平台示例。实图切换时把 source 和坐标换成前述地图对应值。地图、保护与默认显隐变更需重启。

```yaml
config-version: 1
source: generated
spawn: [8.5, 65, 8.5, 0, 0]
radius: 56
min-y: 0
max-y: 140
rescue-y: 36
warmup: 1
idle-seconds: 15
time: 6000
decoration-limit: 0
```

| 字段 | 配置含义 |
| --- | --- |
| `source` | generated 为测试平台。实图填 worlds 下的目录名，最多 48 个字母、数字、下划线或连字符 |
| `spawn`、`alternatives` | 坐标为 [X, Y, Z] 或 [X, Y, Z, 水平角, 俯仰角]。可选 alternatives 为最多 16 组备选坐标。生成平台的出生 Y 用整数 |
| `radius` | 以出生点为中心，X 和 Z 各允许偏移的格数，形成方形区域。范围 4～1000000 |
| `min-y`、`max-y`、`rescue-y` | 活动高度下限、上限和掉落救援线。出生点、NPC、全息牌必须在边界内且高于救援线 |
| `warmup`、`idle-seconds` | 预热半径 0～4 个区块，空闲卸载等待 5～600 秒 |
| `time` | 世界初始时间 0～23999，6000 为正午 |

## 导入装饰

`decoration-limit` 默认 0。需要时复制同一版本的 `entities/` 到地图目录，与 `region/` 同级。上限设为 1～512 再预检。原始文件只读，启动时提取静态数据，区块加载后按周期创建展示实体，卸载时回收。超过上限会拒绝加载，请先精简建筑服副本。

支持盔甲架、普通和发光物品展示框、画、文字展示、物品展示及方块展示。保留基础坐标、类型、普通材质等信息，复杂物品组件、模型变换、富文本和原版姿势不保证还原。不会带入普通生物、交互命令或原实体背包。支持常见 GZip、Zlib 和未压缩的内置实体区块。导入后请用游戏客户端检查朝向、碰撞和光照。

## 保护、显隐和时间

- `modules/protection/config.yml` 默认 `game-mode: ADVENTURE`，也接受 SURVIVAL、CREATIVE、SPECTATOR。`allow-flight` 和 `collision` 默认 false。更改游戏模式不会让地图变为可写。入厅 `health` 为 1～20，`food` 为 0～20，`level` 为 0～10000，`extinguish` 默认 true。仍禁止方块编辑、伤害和自由搬动物品。区域例外与飞行开关见[场景配置](travel.md)。
- `modules/visibility/config.yml` 的 default 可选 all、admins、hidden。只决定没有已保存偏好的玩家初始能看见谁。玩家可用 `/settings visibility all` 调回。
- `modules/time/config.yml` 默认 fixed 使用世界初始时间。real 按 timezone 同步现实时间，cycle 按 cycle-seconds 循环，vanilla 让游戏时间自然流动。天气支持 clear、rain、thunder。以下完整示例切换到北京时间，保存后执行 `fcl reload time`。

```yaml
config-version: 1
mode: real
timezone: Asia/Shanghai
offset-ticks: 0
cycle-seconds: 1200
weather: clear
weather-schedule:
  - {at: "06:00", weather: clear}
  - {at: "21:00", weather: rain}
```

`weather-schedule` 按时区中的现实时间切换，跨午夜延续最后一个时段，删除该列表即可采用固定天气。可显示 `%weather%` 和 `%world_time%`。

`offset-ticks` 范围为 -24000～24000，`cycle-seconds` 范围为 10～86400。需要固定在正午时，设置 world 的 time 为 6000，time 模块的 mode 为 fixed。
