# FanCraftLobby 0.10.0 Dev · GUI 菜单与物品

旧版菜单、物品和快捷栏保持 config-version 1。已有服务器可保留原文件，备份后替换应用包。使用 Java 25 和 Minecraft Java 1.21.11。先用 `--check` 做离线校验。

## 可直接测试的分页搜索

在新初始化的大厅里保留默认共享资源。将下面三个代码块按顺序写到对应路径。进入游戏后输入 `/menu`，点击第 5 格打开搜索，输入 survival，再点铁砧结果槽确认。第 8 格清除过滤。未筛选时每页显示一个子服。

### 新建 modules/shared/catalog.yml

```yaml
config-version: 1
actions:
  fcl:action/search: ["open-menu:fcl:menu/search"]
  fcl:action/echo: ["message:<green>收到 %argument%"]
items:
  fcl:item/trim:
    material: black_stained_glass_pane
    hide-tooltip: true
  fcl:item/trim_light:
    extends: fcl:item/trim
    material: gray_stained_glass_pane
  fcl:item/find:
    material: player_head
    head: {name: Steve}
    name: "<gold>搜索子服"
    lore: ["<gray>第 %menu_page%/%menu_pages% 页", "<gray>搜索词 %menu_search%"]
    hide-attributes: true
    enchantments: {unbreaking: 1}
    glow: false
  fcl:item/fashion:
    material: leather_helmet
    dye: "#4896DB"
    unbreakable: true
    name: "<aqua>快捷入口"
    on-held: fcl:action/main
    use: fcl:action/main
    cooldown: 1s
```

### 替换 modules/menu/config.yml

```yaml
config-version: 1
main: fcl:menu/main
templates:
  base:
    rows: 1
    fill: glass
    timeout-seconds: 60
    slots:
      "8": {item: fcl:item/close, click: fcl:action/close}
components:
  glass:
    item: fcl:item/trim
    frames: [fcl:item/trim_light]
    refresh: 1s
  find:
    item: fcl:item/find
    click: {action: fcl:action/search, cooldown: 500ms}
    number-1: fcl:action/search
menus:
  fcl:menu/main:
    extends: base
    title: "<dark_aqua>子服列表"
    slots:
      "0": {item: fcl:item/back, click: "@prev"}
      "4": find
      "6": {item: fcl:item/navigator, click: "@next"}
      "7": {item: fcl:item/visibility, click: "@clear"}
    pages:
      slots: [2]
      remember: true
      sort: true
      entries:
        - {item: fcl:item/survival, keywords: survival 生存, click: fcl:action/survival}
        - {item: fcl:item/fabric, keywords: fabric 模组, click: fcl:action/fabric}
      empty: {item: fcl:item/back, click: "@clear"}
  fcl:menu/servers:
    extends: base
    title: "快捷跳转"
    slots:
      "4": {item: fcl:item/navigator, click: "@root"}
  fcl:menu/search:
    type: anvil
    title: "输入搜索词"
    search: fcl:menu/main
    limit: 32
  fcl:menu/input:
    type: dialog
    title: "输入玩家名"
    fallback: fcl:menu/servers
    submit: fcl:action/echo
    format: username
    limit: 16
```

### 替换 modules/hotbar/config.yml

```yaml
config-version: 1
selected: 1
slots:
  "1": fcl:item/navigator
  "5":
    item: fcl:item/home
    states:
      - condition: {type: permission, permission: fcl.vip}
        item: fcl:item/fashion
  "9": fcl:item/visibility
profiles:
  - condition: {type: permission, permission: fcl.staff}
    slots:
      "1": fcl:item/navigator
      "2": fcl:item/fashion
      "offhand": fcl:item/home
```

## 配置约定

- 菜单支持 chest 的 1～6 行、hopper 的 5 格和 dispenser 的 3×3。模板可逐层 extends，最多 16 层。slots 和 icons 按键合并，同键由子级覆盖，其他字段整体替换。字符布局 layout 中空格留空，icons 和 slots 可引用 components。数字槽位从 0 起算，带引号的行列如 `"1,2"` 从 1 起算。显式槽位不能重叠，fill 只补空位。
- 菜单 permission 和 condition 在打开、存续期间和点击时检查。图标外层 condition 控制整体显示，states 按声明顺序取首个满足条件的完整图标，否则显示基础项。状态需单独配置点击。条件接受共享条件 ID 或[动作引擎](21-第三阶段动作引擎.md)的条件对象。显示条件宜使用稳定值。
- pages.slots 是按顺序排列的数字下标。entries 最多 128 条，先按可选 sort 排序，再按扩展提供的下标、关键词及条件过滤。keywords 默认用物品 ID，字面子串匹配忽略大小写。remember 只在当前连接记住未过滤页码。导航指令有 `@prev`、`@next`、`@page-3`、`@clear` 和 `@root`。越界页自动收敛。页码占位符建议放在图标中，窗口标题仅在打开时渲染。
- 图标绑定支持 click、left、right、shift-left、shift-right、middle、number-1 至 number-9、drop、control-drop、offhand、double。Shift 未绑定时回退普通左右键，再回退 click。特殊键需明确绑定，原版客户端是否发送中键与游戏模式有关。双击前客户端可能先发送单击。拖动、取出和实际交换被阻止。
- 常规容器提供 on-open、on-close、on-tick、on-page、outside。on-tick 约每秒一次，outside 对应窗口外左右键。玩家关闭或动作关闭会触发 on-close，切页替换、重载失效、超时、退出时不触发关闭动作。钩子同步重入时抑制二次触发。绑定可以写动作组 ID，也可写 `{action: fcl:action/home, condition: {type: permission, permission: fcl.vip}, cooldown: 2s}`。冷却按玩家、菜单、页码、槽位和绑定区分。
- frames 在基础 item 后依次循环，可切换整个物品的材质、数量、名称和 Lore。refresh 接受现实时间单位，最短 100ms，动画默认 1s。约每 2 tick 检查到期项。仅显示或动作状态变化时更新容器版本，旧版本点击会被拒绝。为节省流量，建议优先使用 1s 以上周期，避免大量高频动画。
- 共享物品继续支持 extends、amount、glow、item-model 和 model-data。head 仅适用于 player_head，在 name、uuid、textures 三者中选一。textures 使用含 Minecraft 皮肤地址的 Base64 纹理数据，客户端负责呈现。dye 使用引号包围的 RGB 色值。附魔等级 1～255，另有 unbreakable、hide-attributes 和 hide-tooltip。仅开放上述受控组件。
- 快捷栏按顺序选中第一个满足条件的 profiles 方案，整个替换默认 slots。最多 16 套，支持空映射。槽位 1～9 或 offhand，可用条件、状态和动画。物品使用 use、left、shift-left、shift-right 和 on-held。物品 cooldown 以模板 ID 计时，客户端原版遮罩按材质显示。仅清理已识别的旧快捷栏项，保护普通物品。

## 输入与扩展

输入菜单可选 anvil、book、sign、dialog。每次选择 submit 或 search 之一。submit 通过纯文本 `%argument%` 传给动作，search 指向分页菜单。format 可用 text、username 或 integer，limit 默认铁砧 50、其余 256，timeout-seconds 为 5～600。提交、超时、重载或连接结束时清理输入状态。客户端取消书本、告示牌或 Dialog 时可能没有关闭包，超时或打开新菜单会清理。

- 铁砧修改文字后左击结果槽。书本为临时客户端物品，右击编辑并完成。告示牌为临时方块显示，不写入世界。Dialog 需要常规容器 fallback，给需兼容的玩家授予 `fcl.menu.legacy` 即可使用。代理后无法仅凭大厅协议判断原客户端版本。
- 扩展接口沿用 0.7，增加默认方法。Context.openMenu 打开已配置菜单。menuEvent 接收容器事件和从 1 开始的页码。pages.provider 填扩展注册名称，由 menuEntries 返回排序后候选集的可见下标，缺少提供器则显示空态。带 frames 的图标可配置 provider，由 itemFrame 返回模板帧下标，0 为基础项。扩展回调须快速返回，示例见 [MenuProbe](../works/gui/MenuProbe.java)。
- 只改一个菜单可执行 `fcl reload menu main`。改动影响多个菜单时执行 `fcl reload menu`，同时涉及共享物品、动作和快捷栏时执行 `fcl reload`。失败保留原配置。

## 验证范围

构建后运行 `node works/gui/verify.mjs`。协议测试覆盖翻页、回放旧点击、冷却、权限、拖动、四类输入、搜索、扩展回调、切换持有和动画重载。真实客户端的视觉呈现、材质包和跨版本代理仍需实机确认。此版未提供任意自定义容器协议、任意 NBT 编辑或独立玩家背包编辑器。

运行 `node works/acceptance/run.mjs --dynamic --seconds=60` 可复测。Windows 替代地图，4 核 JVM 配额、160 MiB 最大堆，25 个动态 NPC、20 组全息、5 个 54 格菜单，每个菜单 48 格按秒切换，5 个快捷栏项。50 人稳态约 61 秒内成功处理 1701 次菜单点击，工作集中位数 164.043 MiB，稳态最大 164.938 MiB，所有阶段峰值 165.832 MiB，20 TPS。详见[原始报告](results/gui-0.10.0.json)。真实大厅地图、Debian RSS、30 分钟和 24 小时验收尚未完成。
