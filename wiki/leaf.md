[配置索引](README.md) · [地图迁移](world.md) · [动作与菜单](interactions.md)

# 从 Leaf 迁移已有大厅配置

**查默认配置**　[地图和出生点](reference.md#world) · [可点击的向导](reference.md#npc) · [箱子菜单和选服页](reference.md#menu) · [步速、飞行、二段跳与跳板](reference.md#movement)

此工具读取 Leaf 的 **plugins 目录副本**，在新大厅生成可核对的 YAML 片段。它不会执行旧命令、启动原插件或改动原目录。地图走独立的[只读导入流程](world.md)。

1. 备份原服，复制所需插件的配置。新大厅目录请放在副本以外。停掉新大厅。
2. 在新大厅运行下列命令。将最后一个参数替换成实际副本路径。
3. 打开命令返回的 `data/imports/leaf-<ID>/README.md`，核对 converted、skipped 和来源文件。
4. 将选定片段合并到对应字段。保留目标文件的 config-version、其他配置和缩进。不要用片段直接覆盖整份模块。
5. 运行 `--check`、`--world-check`，然后用 `--local` 核对菜单、出生高度、可站立位置、跳板和碰撞。完成测试后再配置 Velocity。

```sh
java -jar FanCraftLobby-1.0.1.jar --init
java -jar FanCraftLobby-1.0.1.jar --leaf-import "/srv/leaf-copy/plugins"
```

## 当前可提取的结构

| 源文件 | 读取的字段 | 合并目标 |
| --- | --- | --- |
| `SuperLobbyDeluxe/config.yml` 或 `Essentials/spawn.yml` | spawn 或 spawns.default 的 x、y、z 和可选 yaw、pitch。前者优先 | world.yml 的 spawn 合入 `modules/world/config.yml` |
| `ZNPCsPlus/npcs/*.yml` | location 坐标对象，只生成默认 mannequin 和临时名称 | npcs.yml 各条目放到 `modules/npc/config.yml` 的 npcs 下 |
| `TrMenu/menus/*.yml` | Layout 每行 9 格，1～6 行，图标为字母或数字，Icons 中取 display.material | menus.yml 各条目放入 `modules/menu/config.yml` 的 menus，items.yml 各条目放入 `modules/shared/lobby.yml` 的 items |
| `SimpleJumpPads/config.yml` | pads 数组的整数坐标，最多 64 个 | movement.yml 中的 pads 放入 `modules/movement/config.yml` |
| `TimeSyncPlugin/config.yml` | timezone 为可解析的时区，例如 Asia/Shanghai | time.yml 的 mode、timezone 合入 `modules/time/config.yml` |

例如下面两份输入能提取坐标、布局和基础材质。

```yaml
# SuperLobbyDeluxe/config.yml
spawn: {x: 8.5, y: 65, z: 8.5, yaw: 0, pitch: 0}
```

```yaml
# TrMenu/menus/Games.yml
Layout: ["    B    "]
Icons:
  B:
    display: {material: DIAMOND}
```

菜单示例生成 `fcl:menu/legacy_games`，图标 B 使用新物品。若要点击后选服，手动给图标添加 `click: fcl:action/servers`。请重新核对材质、动作、皮肤、坐标系、地图名和跳板力度。

## 边界

按表中路径大小写放置。只扫描指定目录的一层，文件名主干为 1～32 个英文字母、数字、短横线或下划线。支持 yml、yaml，单文件上限 64 KiB，每个被扫描目录最多 256 项。遇到链接或目录超限会拒绝操作。

不同插件版本的键名及存储方式可能不同。未识别的格式需手动配置。GSit、LuckPerms、IP2Region、FastAsyncWorldEdit 仅列入清单。数据库、二进制 NPC、权限、脚本、命令、个人数据和认证信息都不自动迁移。原有 Leaf 插件仍需改写为 FCL 动作或[可信扩展](sdk.md)。
