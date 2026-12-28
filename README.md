# 终抵群星 · AstraTech

从一块沙砾打出第一片石刃，再用陶炉、蒸汽机和电网建起精密工坊。按 **K** 打开科技树，按阶段筛选路线，点选前置节点查看所需材料和设备。

适用于 **Minecraft 1.20.1 · Forge 47.4.32 · JDK 17**。模组 ID 为 `astratech`，Java 根包为 `org.astratech`。

## 生存起步

1. 空出主手，潜行右击 1 块沙砾、2 丛草和 6 块树叶。双手各持一枚石核，对着石头或深板岩右击四次，打出石刃和石片。
2. 用三份植物纤维搓成植物绳。在背包的 2×2 合成格中，左上放打制石刃，右上放植物绳，右下放木棍，做成绑柄石斧。
3. 砍四根原木，一根用来做工作台，三根用来搭营火。手持取火钻，对准营火按住右键五秒，再收集石片制作烧陶台。

| 阶段 | 当前内容与后续方向 |
| --- | --- |
| 石器到电气 | 打制、生火、制陶、铜与青铜、块炼铁、钢、水力、蒸汽和发电 |
| 光刻到计算 | 从材料提纯、晶体加工到接触式光刻。现代计算机是后续目标 |
| 航天与探索 | 已有卫星装配、发射和轨道供电。载人飞船、太空与行星维度仍在规划中 |
| 星际航线 | 已有轨道集能与戴森群。后续扩展星门、星际物流与恒星级工程 |

服务器默认启用原始开局。要让其他模组接管开局，可在世界目录的 `serverconfig/astratech-primitive-start-server.toml` 中修改下列设置，重启世界或服务器后生效。

~~~toml
[primitiveStart]
enabled = false
~~~

## 本地构建

将 `JAVA_HOME` 指向 JDK 17，在仓库根目录运行。首次构建需要下载依赖。缓存齐备后可追加 `--offline`。

| 任务 | Windows PowerShell | Linux / macOS |
| --- | --- | --- |
| 编译本体和测试、生成模组包 | `.\gradlew.bat build` | `./gradlew build` |
| 启动无界面测试服务器 | `.\gradlew.bat runGameTestServer` | `./gradlew runGameTestServer` |

构建产物在 `build/libs/`。每次 GameTest 都使用 `build/gametest/` 下的新世界。构建只编译测试，游戏行为需另跑 GameTest。旧世界升级前请备份，在副本上验证。

参见 [协作指南](CONTRIBUTING.md) 和 [科技树数据](src/main/resources/assets/astratech/technology/nodes.json)。

All Rights Reserved. 第三方声明见 [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt)。
