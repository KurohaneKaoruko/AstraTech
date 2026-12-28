# 终抵群星 · AstraTech

<p align="center">
  <img src="src/main/resources/assets/astratech/textures/gui/title/astratech.png" width="512" alt="终抵群星 · AstraTech 像素标题">
</p>

从一块沙砾打出第一片石刃，再用陶炉、蒸汽机和电网建起精密工坊。按 **K** 打开科技树，按阶段筛选路线，点选前置节点查看所需材料和设备。

适用于 **Minecraft 1.20.1 · Forge 47.4.32 · JDK 17**。模组 ID 为 `astratech`，Java 根包为 `org.astratech`。

## 生存起步

1. 空出主手，潜行右击 1 块沙砾、2 丛草和 6 块树叶。双手各持一枚石核，对着石头或深板岩右击四次，打出石刃和石片。
2. 用三份植物纤维搓成植物绳。在背包的 2×2 合成格中，左上放打制石刃，右上放植物绳，右下放木棍，做成绑柄石斧。
3. 砍四根原木，一根用来做工作台，三根用来搭营火。手持取火钻，对准营火按住右键五秒，再收集石片制作烧陶台。

服务器默认启用原始开局。要让其他模组接管开局，可在世界目录的 `serverconfig/astratech-primitive-start-server.toml` 中修改下列设置，重启世界或服务器后生效。

~~~toml
[primitiveStart]
enabled = false
~~~

## 科技路线

![从石器到戴森球的四阶段路线。多行星生产和星门航线汇入星际物流，构件送达恒星轨道后，才能部署戴森群并分段建造戴森球。](docs/images/technology-roadmap.png)

图中选取了主线的关键工艺。完整的 [科技树](src/main/resources/assets/astratech/technology/nodes.json) 在 Alpha.30 共标记 134 个节点，其中 52 个已实现、18 个进行中、64 个在规划中。状态按单项能力统计，部分上下游仍在开发。

| 阶段 | 现在可以做什么 | 后续目标 |
| --- | --- | --- |
| 石器到电气 | 打制石器、生火烧陶、炼铜锡、铸青铜、块炼铁、锻钢，用水轮或蒸汽机发电 | 完善选矿、化工和副产物回收，扩展精密机床 |
| 光刻到计算 | 区熔提纯、切片、刻制掩模，用接触式光刻机制作光电阵列，驱动红石继电器 | 制造晶体管和集成电路，封装测试芯片，装配现代计算机 |
| 航天与探索 | 装配并发射集光卫星，调度三条轨道接力供电 | 驾驶载人飞船探索独立的太空和行星维度 |
| 星际航线 | 本阶段尚未开放 | 多行星生产与星门航线 → 星际物流 → 恒星轨道投送 → 戴森群 → 戴森球 |

### 从轨道电网到戴森球

当前在赤道轨、斜轨、极轨各并网四颗卫星，就能组成母星的**轨道电网**。继续增加本地卫星只会扩充供电能力，无法解锁戴森球。

规划中的星际工程分三步推进。

1. **跨行星生产。** 太空中只能乘飞船航行。接近目标星球后，飞船进入该星球的独立维度。各行星的工厂分工制造承力结构、集光组件和输电部件。
2. **星际物流。** 建立星门航线，把各地构件运到集结港，按实际收到的批次配套。在途货物不能用于装配。
3. **恒星轨道施工。** 从集结港发射构件，送到恒星轨道施工站卸货。先部署戴森群，再由装配船消耗到站构件，逐段搭建戴森球骨架、安装集光组件并接通输电线路。

## 本地构建

将 `JAVA_HOME` 指向 JDK 17，在仓库根目录运行。首次构建需要下载依赖。缓存齐备后可追加 `--offline`。

| 任务 | Windows PowerShell | Linux / macOS |
| --- | --- | --- |
| 编译本体和测试、生成模组包 | `.\gradlew.bat build` | `./gradlew build` |
| 启动无界面测试服务器 | `.\gradlew.bat runGameTestServer` | `./gradlew runGameTestServer` |

构建产物在 `build/libs/`。每次 GameTest 都使用 `build/gametest/` 下的新世界。构建只编译测试，游戏行为需另跑 GameTest。旧世界升级前请备份，在副本上验证。

参见 [协作指南](CONTRIBUTING.md) 和 [科技树数据](src/main/resources/assets/astratech/technology/nodes.json)。

All Rights Reserved. 第三方声明见 [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt)。
