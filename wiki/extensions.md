[配置 Wiki](README.md) · [开服指南](../README.md)

# 可选扩展

**查默认配置**　[GSit 坐姿与叠坐](reference.md#gsit) · [IP2Region 归属地](reference.md#ip2region) · [转发、指令冷却和扩展信任](reference.md#security)

发布包的 `lobby/extensions/` 默认包含两个官方扩展。只用独立大厅 JAR 时，按需从同版本发布包复制。**先停服，再增加、升级或移出扩展 JAR**。每个扩展只保留一个版本，配置目录可以保留。大厅不能加载 Paper 插件或 Fabric 模组。

启动大厅后检查扩展加载日志和 `fcl diagnostics`。每个扩展的数据放在自己的子目录。只运行 `--init` 时可能还没有生成扩展配置，先正常启动一次再 `stop`。

## 坐姿与骑乘

`FCL-GSit-1.0.1.jar` 读取 `extensions/FCL-GSit/config.yml`。以下为完整示例，默认需要对方同意才能叠坐。

```yaml
sit: true
lay: true
crawl: true
spin: true
stairs: true
slabs: true
ride: true
policy: consent
max-layers: 3
cooldown-ms: 600
chairs: []
require-permission: false
empty-hand: false
request-seconds: 15
```

- 前四项分别控制 `/sit`、`/lay`、`/crawl`、`/spin`。重复命令或按 Shift 退出。stairs 和 slabs 允许用楼梯、半砖作为座位。测试时主手不要拿有右键动作的大厅物品。
- chairs 可改成 `[[9.5, 64, 8.5, 1, 90]]`，五个值按顺序是 X、Y、Z、座位高度偏移、水平朝向。请按实际方块调整。
- ride 控制玩家叠坐。policy 可选 consent、allow、deny、direct。allow 和 direct 允许直接叠坐，deny 默认拒绝，玩家可以用 `/ride on` 自行打开。若希望所有人都禁用，请设 `ride: false`。建议使用 consent，让对方用 `/ride accept` 或 `/ride reject` 回应。max-layers 包含底层玩家，允许 2～8。cooldown-ms 范围 0～30000。

- `require-permission: true` 时按动作分别授予 `fcl.gsit.sit`、`fcl.gsit.lay`、`fcl.gsit.crawl`、`fcl.gsit.spin`、`fcl.gsit.ride`。`empty-hand: true` 要求空手点座位。`request-seconds` 为同意请求的有效期，允许 3～60 秒。区域的 `pose` 和 `players` 规则也会影响姿态和叠坐。

## IP 地域查询

`FCL-IP2Region-1.0.1.jar` 读取 `extensions/FCL-IP2Region/config.yml`。建议使用以下完整配置。

```yaml
public-country: true
public-province: true
public-city: false
cache-entries: 0
cache-seconds: 300
```

1. 自备有权使用的 IPv4 XDB，放到 `extensions/FCL-IP2Region/ip2region_v4.xdb`。发布包不含数据库。
2. 启动后用 `fcl diagnostics` 检查 `xdb=ready`。只替换 XDB 文件时执行 `fcl reload` 触发异步重读。retained 表示更新失败但仍沿用旧库，unavailable 表示无可用库。
3. 给需要查询的管理人员精确授予 `fcl.ipinfo`，在游戏内输入 `/ipinfo 玩家名`。本机回环或数据库无记录时得到未知值属于正常情况。不要用 IP 地域判断玩家身份。

公开变量按国家、省、市独立控制。若需全部隐藏，将三个 public 开关都设为 false。`/ipinfo` 是独立的授权查询，只能查可见玩家，可能包含城市与运营商。查询仅在受信任代理转发下运行，跳过私网与回环地址。

`cache-entries` 设为 0 关闭跨会话缓存，最大 4096 条。启用后，IPv4 地址和地域结果仅在内存中缓存，`cache-seconds` 允许 1～3600 秒。替换成功会清空缓存，失败保留原库。诊断中的 `regionQueries` 与 `regionHits` 可查看查询及命中次数。

修改上面两个扩展的 YAML 后重启大厅。若不用地域查询，停服后移出该扩展 JAR 即可。

## 第三方扩展

检查来源与版本后，将扩展描述文件 `fclextension.yml` 中的名称加入 `configs/security.yml` 的 trusted-extensions 列表，例如 `trusted-extensions: [Greeter]`。这里填写扩展名，不填文件名。最多 16 个第三方名称，FCL- 前缀为官方保留。白名单不能隔离恶意代码，只安装可信扩展。发布包提供 sdk 和示例，见 [SDK 开发教程](sdk.md)和[历史接口说明](../docs/25-第七阶段运维与扩展.md)。
