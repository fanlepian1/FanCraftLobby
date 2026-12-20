# 27 · NPC 系统

[文档首页](README.md) · [大厅基础](22-第四阶段大厅.md) · [权限与回退](25-第七阶段运维与扩展.md)

0.9.0 Dev · Java 25 · Minecraft Java 1.21.11 · 扩展 API 0.7

## 升级与试用

停服备份后更新大厅、官方扩展和各端 JAR 至 0.9.0。保留原模块目录。旧 NPC 配置版本 1 可继续使用，默认保持静态。执行 `java -jar FanCraftLobby-0.9.0.jar --check` 验证引用，运行中可在控制台执行 `fcl reload npc`。仅有 NPC 变更时会沿用其他模块的运行配置。绑定新动作组需一并发布共享配置。

以下内容可保存到 `modules/npc/config.yml`，坐标以默认生成大厅为例。保留自己的原文件副本。动作组沿用默认的主菜单和选服页。

```yaml
config-version: 1
npcs:
  fcl:npc/guide:
    type: mannequin
    name: "<gold>大厅向导"
    position: [8.5, 65, 11.5, 180, 0]
    distance: 5
    cooldown: 350ms
    skin: {name: Steve}
    look: viewer
    range: 8
    glow: gold
    equipment:
      main-hand: compass
      off-hand: shield
      helmet: golden_helmet
    poses: [stand, wave, stand, sneak]
    interval: 2s
    right: fcl:action/main
    shift-right: fcl:action/servers
  fcl:npc/travel:
    type: villager
    name: "<aqua>旅行商人"
    position: [12.5, 65, 9.5, 90, 0]
    route: [[14.5, 65, 9.5], [14.5, 65, 12.5]]
    speed: 1.5
    look: nearest
    distance: 4
    cooldown: 500ms
    click: fcl:action/servers
```

## 配置项

| 项 | 行为 |
|---|---|
| 类型 | mannequin、villager、armor_stand、allay、cat、interaction。新增 item_display 配合 item、block_display 配合 block、text_display 使用 name。三种展示体各附一个宽 1 高 2 的交互实体 |
| 外观 | name 为静态文本。glow 使用 gold、aqua 等标准命名颜色。equipment 适用于 mannequin、armor_stand，槽位为 main-hand、off-hand、helmet、chestplate、leggings、boots。填原版物品 ID |
| 注视 | look 默认 off，nearest 统一面向最近玩家，viewer 向各玩家独立发送朝向。range 为注视与空间事件半径，1～24 格，默认 6。distance 为独立点击距离，最大 8 格 |
| 姿态 | mannequin 的 poses 依次循环 stand、wave、sneak、sit、sleep。单姿态可以常驻。姿态发给客户端，实际坐卧外观需在目标客户端核对 |
| 特效 | particle 填简单粒子，例如 end_rod。sound 示例 entity.experience_orb.pickup。interval 为姿态、特效和 stay 的周期，250ms～1h，默认 2s。二级压力时暂停装饰粒子 |
| 巡逻 | route 填绝对坐标点，最后返回原位置。每个 NPC 最多另加 15 点，水平半径 32 格、高差 16 格，最多 16 个巡逻 NPC。speed 为每秒 0.1～6 格。直线插值，无寻路或避障，请留出通道 |
| 点击 | click、left、right、shift-left、shift-right 绑定动作组，主手触发并检查距离、视线、会话和当前窗口。held 限定主手物品，permission 限定精确权限 |
| 空间动作 | enter 进入范围、leave 离开范围、first 首次接近、stay 范围内周期、touch 距离小于 0.85 格、gaze 视线对准且无遮挡。除 stay 外以状态变化触发。多个匹配的触发器可分别执行 |
| 首次记录 | first 默认在一次大厅会话内去重。开启 persistent-first 后，按玩家和 NPC ID 存入 SQLite。删除后复用相同 ID 会沿用记录。首次记录表示已接近，动作可能因概率或条件而不执行 |
| 频率与概率 | cooldown 对点击和各类空间事件分别节流。默认每个玩家独立，global-cooldown 为 true 时跨玩家共享。chance 介于 0 和 1，默认 1，概率未命中也计入冷却。更细的条件在绑定的动作组内配置 |

动态检查间隔为 2 tick。无观察者时暂停巡逻和动画。重新加载发生变化的 NPC 会释放其旧实体、描边与巡逻区块引用。控制台 `fcl diagnostics` 中的 npcTurns、npcFrames、npcMoves、npcEvents 汇总当前 NPC 实例计数，替换或移除后可能下降。

## 皮肤和披风

原有 skin 支持 name、uuid、textures 与 signature 配对，三者选一。名称和 UUID 由客户端解析。可添加本地 PNG 补丁，资源文件不上传外部服务。

```yaml
skin: {name: Steve, png: guide.png, cape: blue.png, slim: true}
```

1. 将图片放到大厅的 `modules/npc/skins/`。身体为 64×64，披风为 64×32。文件名仅小写英文字母、数字、下划线、连字符及 .png，单张最多 256 KiB。
2. 在大厅目录执行 `java -jar FanCraftLobby-0.9.0.jar --npc-pack`。工具读取配置引用、验证文件、重新编码后生成 `data/npc-pack.zip`。错误时保留前一次成功导出。使用 Minecraft 1.21.11 的资源包格式 75.0。
3. 将生成包交给客户端加载，或合并到已有服务器资源包。大厅不会自动托管或强制下发。更新图片后重新导出并刷新客户端资源包。未加载时不能保证补丁贴图显示。原生外观和各客户端的姿态显示效果待实机验收。

## 游戏内编辑

仅授予受信任的管理员 `fcl.npc.edit`。本机离线测试不识别管理员 UUID，请勿将编辑权限作为正式服默认节点。以下命令使用短 ID，create 和 move 取执行者当前位置和朝向。

```text
/fcl npc list
/fcl npc create shop mannequin
/fcl npc name shop <gold>商店向导
/fcl npc move shop
/fcl npc look shop viewer
/fcl npc glow shop aqua
/fcl npc skin shop Steve
/fcl npc equip shop main-hand compass
/fcl npc poses shop stand,wave,sneak
/fcl npc bind shop right fcl:action/main
/fcl npc delete shop confirm
```

skin、glow、poses 可用 off 移除，equip 和 bind 在指定槽位或触发器后填 off。物品或方块展示体还需要额外字段，请用 YAML 创建。编辑器会重新序列化 NPC 文件，注释与排版可能改变。每次有效写入前备份受管配置，返回备份 ID。磁盘存在未发布修改时拒绝覆盖。可在控制台执行 `fcl config restore <id> npc` 后 `fcl reload npc` 回退。按需清理历史备份。

## 复验

在源码目录使用 JDK 25 和 Node.js 24。

```text
gradlew.bat check assemble stage
node works/npc/verify.mjs
node works/governance/verify.mjs --v09
node works/core/verify.mjs --hub --anvil --v09
node works/acceptance/run.mjs --dynamic --seconds=120
node works/features/release.mjs --v09
```

### 本机试验边界

[0.9.0 动态 NPC 报告](results/npc-0.9.0.json)采用 Windows、Zulu 25、4 个 JVM 可见处理器、SerialGC、160 MiB 最大堆、视距 3。替代 Anvil 地图、20 组四行全息、5 个 54 格菜单，15 个 mannequin 启用逐观察者注视、装备、描边和姿态循环，10 个村民注视最近玩家。50 个协议客户端持续活动 120 秒，工作集 P95 为 163.66 MiB，满载采样峰值 163.73 MiB，全程峰值 165.15 MiB。2401 个 tick 平均 1.549 ms，P99 上界 4.6 ms。压力档位 0，无动作失败。共记录 545722 次朝向更新、4189 次菜单点击和 332 次 NPC 点击。客户端合计接收约 209 MB，逐观察者注视有发包成本，建议只对近距离展示的角色开启。

巡逻、首次接近、范围进出、重登去重、游戏内编辑与撤权另用双客户端验证。压测未叠加全部特效和巡逻，协议收包不能证明客户端画面与预期一致。真实地图、图形客户端资源包与披风、不同协议组合、Debian RSS 及长期运行仍待验证。
