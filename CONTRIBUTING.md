# 参与开发

开发基线为 **dev**。从该分支创建 `feature/<module>`，已有模块分支和负责人时先协调。按独立玩法或修复拆分提交，提交信息可用 `feat(steam): 增加冷凝水回流`。发布分支由维护者管理。

## 目录

| 路径 | 维护内容 |
| --- | --- |
| [content](src/main/java/org/astratech/content) | 开局、矿床、冶金、动力、精密加工、轨道等玩法 |
| [material](src/main/java/org/astratech/material) | 物料身份、批次、质量账本和校准数据 |
| [platform](src/main/java/org/astratech/platform) | Forge 平台接入、存档读取和能力接口 |
| [client](src/main/java/org/astratech/client) | 客户端渲染、界面与科技树 |
| [assets](src/main/resources/assets/astratech) | 模型、贴图、翻译、指南与科技树节点 |
| [data](src/main/resources/data/astratech) | 配方、标签、进度和战利品 |
| [gameTest](src/gameTest) | 独立测试代码和测试结构，禁止打入生产包 |

## 变更要求

- 原版有等价物品时复用其注册项。新矿源需要自然生成、可执行的加工流程和实际用途。通用克与千克物料只用于元素。
- 物料以整数微克记账，保留实际批次。检查产物、尾料、水、气体、容器、能量和已付进度。覆盖满输出、非法输入、模拟调用、同刻重复、重载和拆机。
- 开局变更要分别测试开关启用和关闭。创造模式保持自由，已有机器和物品应保留。存档迁移只在副本上验证。
- 贴图沿用原版像素尺度。同步简体中文和英语，检查真实界面的行宽、占位符及缩放。科技树标明已实现、进行中和规划内容。
- 仓库只收录本体、测试和开发文档。不要加入游戏目录、账号、本机绝对路径、构建产物、整合包或装备附属。

## 提交前

按 [构建说明](README.md#本地构建) 检查编译与相关游戏行为。自动化客户端验收须使用隔离的非输入桌面。外部模组缺失导致的跳过需单列。提交前查看 `git diff --cached --check` 和暂存文件清单。

合并请求请描述玩家可见的变化、复现步骤、验证结果、未验证项和存档影响。涉及共享注册、语言、物料或版本号时先与维护者协调。版本号以 [gradle.properties](gradle.properties) 的 `mod_version` 为准。
