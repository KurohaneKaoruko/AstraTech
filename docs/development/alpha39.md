# Alpha.39 铝冶炼与轻金属导体

本轮将矿物采选、电解浴盐、专用铝槽和导体加工连接起来。运行验证状态见文末，安装状态另见对应交付记录。

## 连续工艺

~~~mermaid
flowchart TD
    bauxite[铝土矿、勃姆石或一水硬铝石] --> crusher[颚式破碎机]
    crusher --> sorter[矿物分选台]
    sorter --> hydroxide[分离铝矿物]
    sorter --> tails[保留完整尾料]
    hydroxide --> kiln[燃料陶瓷窑煅烧]
    kiln --> alumina[氧化铝]
    kiln --> water[反应水回收]
    corundum[刚玉矿] --> crush2[破碎、重选]
    crush2 --> alumina
    cryolite[花岗岩带冰晶石矿] --> crush3[破碎、重选]
    crush3 --> cryolitebatch[冰晶石批次]
    fluorite[萤石精矿] --> acid[加硫酸制氟化氢]
    acid --> gypsum[保留硫酸钙]
    acid --> hf[氟化氢]
    hf --> fluoride[封闭矿物炉氟化]
    alumina --> fluoride
    fluoride --> alf[氟化铝]
    fluoride --> water
    cryolitebatch --> blend[洗矿槽配浴盐，240轴功]
    alf --> blend
    blend --> bath[100.8 kg实际浴盐]
    carbon[木炭、糖黏结剂、纯水] --> press[工程零件加工台压制、焙烧]
    press --> anode[焙烧碳阳极]
    alumina --> cell[5×3×3铝电解槽]
    bath --> cell
    anode --> cell
    power[瓷管配电，96 FE/t] --> cell
    cell --> bathreturn[原浴盐批次返回]
    bathreturn --> cell
    cell --> aluminium[6.102 kg铝]
    cell --> co2[7.458 kg二氧化碳]
    cell --> silica[150 g二氧化硅]
    aluminium --> reduction[锰、铬、铌、钒铝热还原]
    reduction --> alumina
    aluminium --> cast[工作台铸108 g铝杆]
    cast --> draw[每杆拉四根27 g铝线]
    draw --> wire[加瓷质绝缘子装配铝导线]
    wire --> consumer[远处实际用电设备]
~~~

## 从矿物到浴盐

1. 准备颚式破碎机、矿物分选台、燃料陶瓷窑和工艺秤。铝土矿、勃姆石和一水硬铝石分选后煅烧为氧化铝，同时回收反应水。刚玉矿分选可直接提供氧化铝。矿石和分选尾料继续保留实际矿相。
2. 在花岗岩带Y -16至64取得冰晶石矿，经颚破和重选得到冰晶石批次。当前每矿标定419.980836 kg冰晶石和2250 kg二氧化硅，重选回收率85%，未回收部分留在尾料中。
3. 萤石精矿与硫酸在既有矿物工艺中产生氟化氢和硫酸钙，分别收取。
4. 在封闭矿物电炉中先投入氧化铝，手持木棍右击选到氟化程序，再加氟化氢，制备氟化铝。另行收取水和剩余原料。新的氧化铝电解投料使用专用铝槽。
5. 清空水力洗矿槽进料，手持木棍右击选到电解浴盐配料。加入84 kg冰晶石和16.8 kg氟化铝，第三进料位留空，从洗矿槽正面接入机械轴，提供240次轴功。空手右击收取100.8 kg浴盐及全部多余原料。

| 氟化反应 | 精确投入 | 精确产出 |
| --- | --- | --- |
| Al₂O₃ + 6HF → 2AlF₃ + 3H₂O | 102 g氧化铝、119.990418 g氟化氢 | 167.990418 g氟化铝、54 g水 |

氟采用既有18.998403 g的式量标定，钠沿用23 g。氟化铝式量为83.995209 g，冰晶石式量为209.990418 g。配浴按质量取料，余量与分料的整数微克尾差必须留在原lot中。

## 阳极与电解槽

先在工程零件加工台压制木炭、糖黏结剂与18 g纯水，再切换焙烧程序制备阳极。每支焙烧阳极共2184 g，包含2034 g碳和150 g二氧化硅。

每个碳衬阴极块由四支焙烧阳极和一块铁板制作，电解槽底部需三个阴极块。建槽时共需十二支阳极作为这些结构块的材料。每炉另投入一支消耗阳极。控制器由铁板、铜线和瓷质绝缘子装配，首次建槽不需要金属铝。

下图按控制器朝北绘制，各层先列南侧后排，最后列北侧前排，左西右东。整机可随控制器水平旋转。B为莫来石砖块，C为碳衬阴极块，L和R为向控制器输出的瓷管铜导线，0为控制器，H为电解槽集气罩，点号为必须留空的槽腔，短横线为本层没有指定构件的位置。

~~~text
底层 y=-1       控制器层 y=0      顶层 y=1
BBBBB           BBBBB             -----
BCCCB           B...B             --H--
BBBBB           BL0RB             -----
~~~

共需21块莫来石砖块、3个碳衬阴极块、2段瓷管铜导线、1个集气罩和控制器。槽体占5×3×3，集气罩正上方还需一格空气。顶层其他短横线位置没有源码结构要求，建造时留空便于操作。

两段铜导线紧邻控制器左右两面，输出端都朝控制器。手持木棍点击导线面可调方向。控制器朝北时，西侧导线向东输出，东侧导线向西输出。电源从这些导线的其余面接入。导线自身也要支付沿途输电损耗，电解槽每个付费刻实际需要96 FE。

操作顺序如下。隔离客户端已用实际控制器交互完成投料和收料。

1. 手持氧化铝批次右击控制器，装入第一个进料位。每炉取其中11.526 kg，多余部分在完成时返回。
2. 手持完整100.8 kg浴盐批次右击，装入第二个进料位。再持一支焙烧碳阳极右击，装入第三个进料位。
3. 保证结构完整、电量充足且产物空间足够，机器自动加工。空手右击可收取已有产物并查看进度、电量和结构提示。
4. 开工前潜行空手右击可以取回全部投料。已经付费开工的输入继续保留为当前炉次，普通收取只拿产物。
5. 完成后空手收取铝、封装二氧化碳、150 g二氧化硅、原浴盐及余氧化铝，再装下一炉。

自动化物品接口前三格进料、后八格出料，各面共用同一库存。控制器储量64000 FE，所有面合计每刻最多接收512 FE，电力只能输入。接通电源前为所有产物和余料留出空间。

| 一炉电解 | 物料或付费 |
| --- | --- |
| 氧化铝投入 | 11.526 kg |
| 浴盐投入 | 100.8 kg，完整实际批次返回 |
| 消耗阳极 | 一支，2034 g碳和150 g二氧化硅 |
| 程序 | 960 °C，2400刻 |
| 电力 | 每刻96 FE，共230400 FE |
| 金属产物 | 6.102 kg铝 |
| 气体产物 | 7.458 kg二氧化碳 |
| 阳极夹带物 | 150 g二氧化硅 |
| 额外原料 | 全部以实际余料返回 |

除循环浴盐外，投入和产出各为13.710 kg。浴盐保留原来的物质身份、实际子账本和批次信息，回收后可投入下一炉。2400刻指2400个已付费加工刻，之后还有一次不再扣FE的事务出料。供电不足时实际经过的世界时间会更长。

结构破损、缺电或出口放不下整批产物时暂停，保留已有进度，修复结构、补电或取走产物后继续。拆控制器会生成一件带库存、剩余FE和已付进度的机器本体，重新放置后还要重建完整结构。未知保存数据会隔离，时间回退数据也会隔离。定向 GameTest 覆盖这些事务与恢复边界，客户端另核对了加工中的保存重载。

## 铝的用途

铝可直接作为既有锰、铬、铌和钒工艺的铝热还原剂。另行收取还原产物和氧化铝，氧化铝可以回到专用电解槽。下一炉仍需新的阳极和电力。

清空工程零件加工台进料，潜行空手切换到铝线坯铸造，装入分离金属铝。黏结剂位和水位留空。每108 g铝经过750 °C程序200刻，形成一根108 g铝线坯杆，全部余铝返回。清空进料并选择铝导线拉制，每根铝杆加工160刻，得到四根27 g铝导线。两道工序按既有工作台16 FE/t分别消耗3200 FE和2560 FE。

一件瓷质绝缘子与一根铝导线装配一段瓷座铝导线。用木棍点击所需输出面，将发电机、导线和实际用电设备连接起来。铝导线沿用512 FE储量、128 FE/t收送上限及每送出32 FE消耗1 FE的配电规则。槽体左右的指定端子仍用瓷管铜导线。

## 当前边界与剩余工作

本轮交付的实现与验证范围分别记录在文末。客户端在独立平坦测试世界中使用明确供应的原料、构件和计量电源，完成真实轴功配浴、电解、铸杆和拉线。它没有覆盖从自然矿床发现到整条科技线的全生存通关，天然源和上游工艺按定向测试的实际范围记录。

960 °C、750 °C、炉次时长、FE消耗和线路损耗是所选游戏程序参数。当前设计没有连续传热、浴盐相图、蒸发损失、测温仪表、电流效率、氟化物烟气净化或真实电压电阻模型。

完整现代计算机、载人航天、独立太空与行星维度、星门航线、多行星物流和戴森球仍在后续开发范围。装备本轮保持不动。

# Alpha.39 Aluminium and Light-Metal Conductors

This round connects mineral processing, bath preparation, a dedicated aluminium cell and conductor manufacture. Runtime verification is recorded below. Installation is recorded separately in the delivery record.

## Ore and Bath Preparation

1. Prepare the jaw crusher, mineral sorter, fuel-fired ceramic kiln and process scale. Crush and separate bauxite, boehmite or diaspore, then calcine the concentrate for alumina and recovered water. Separated corundum provides another alumina source. Keep the actual mineral lots and tailings.
2. Find cryolite ore in granitic terrain from Y -16 to 64, crush it and gravity-sort the feed. Each game ore contains 419.980836 kg cryolite and 2250 kg silica. Recovery is 85%, with unrecovered matter retained in the tailings.
3. Process fluorite concentrate with sulfuric acid for hydrogen fluoride and calcium sulfate. Collect both products.
4. Load alumina into the closed mineral furnace, click with a stick to select Fluorination, then add hydrogen fluoride. Collect aluminium fluoride, reaction water and all excess feed. Use the dedicated cell for new alumina electrolysis charges.
5. Clear the washing trough and click with a stick to select Electrolysis bath blending. Load 84 kg cryolite and 16.8 kg aluminium fluoride, leaving the third feed slot empty. Connect shaft work at the trough front and supply 240 steps. Empty-hand use collects 100.8 kg bath plus all excess feed.

| Fluorination | Exact input | Exact output |
| --- | --- | --- |
| Al₂O₃ + 6 HF → 2 AlF₃ + 3 H₂O | 102 g alumina and 119.990418 g hydrogen fluoride | 167.990418 g aluminium fluoride and 54 g water |

The existing fluorine basis remains 18.998403 g, with sodium at 23 g. Aluminium fluoride has a formula basis of 83.995209 g and cryolite 209.990418 g. Bath blending takes specified masses. Preserve the actual sampled lots and their integer-microgram remainders.

## Anodes and Cell Assembly

At the component workstation, press charcoal with sugar binder and 18 g of pure water, then bake the compact. Each baked anode weighs 2184 g, containing 2034 g carbon and 150 g silica.

Each carbon cathode lining takes four baked anodes and one iron plate. Fit three lining blocks in the cell floor. These structural blocks use twelve anodes during construction. Prepare one additional consumable anode for each electrolysis charge. The controller uses iron plate, copper wire and porcelain insulators, so initial construction requires no metallic aluminium.

The layer diagram below uses a north-facing controller. Each layer lists its southern back row first and its northern front row last, with west on the left and east on the right. The complete structure rotates with the controller. B is mullite brick, C carbon cathode lining, L and R inward-facing porcelain copper conduits, 0 the controller and H the cell hood. Dots are required air. Dashes indicate positions without a required component.

~~~text
Floor y=-1      Controller y=0     Top y=1
BBBBB           BBBBB             -----
BCCCB           B...B             --H--
BBBBB           BL0RB             -----
~~~

Use 21 mullite brick blocks, 3 carbon cathode linings, 2 porcelain copper conduits, 1 hood and the controller. The body occupies 5×3×3, with one additional air block directly above the hood. Leave the other top-layer positions clear for access.

Both copper terminals touch the controller sides and output toward it. With a north-facing controller, the western terminal outputs east and the eastern terminal outputs west. Click a conduit face with a stick to set its output. Feed power into its other faces. Budget for conductor losses as well as the 96 FE needed per paid processing tick.

Use the following interaction sequence. The isolated client completed loading and collection through the actual controller interactions.

1. Use the controller with an alumina packet to fill feed slot 1. Each charge reserves 11.526 kg and returns any excess on completion.
2. Insert the complete 100.8 kg bath packet into feed slot 2, then a baked carbon anode into feed slot 3.
3. Processing starts automatically with a complete structure, sufficient FE and room for every output. Empty-hand use collects existing products and displays progress, energy and structure status.
4. Before processing starts, sneak-use with an empty hand to recover all inputs. After paid work begins, inputs remain reserved for the charge and ordinary collection takes only products.
5. On completion collect aluminium, sealed carbon dioxide, 150 g silica, the original bath and excess alumina before loading the next charge.

The item capability exposes three feed slots and eight output slots shared by all faces. The controller stores 64,000 FE and receives at most 512 FE/t across all faces, with no electrical extraction. Reserve room for every product and excess feed before powering the machine.

| One charge | Material or payment |
| --- | --- |
| Alumina input | 11.526 kg |
| Bath input | 100.8 kg, returning the complete actual lot |
| Consumable anode | One, containing 2034 g carbon and 150 g silica |
| Program | 960 °C for 2400 ticks |
| Electrical input | 96 FE/t, totaling 230,400 FE |
| Metal output | 6.102 kg aluminium |
| Gas output | 7.458 kg carbon dioxide |
| Anode mineral content | 150 g silica |
| Excess feed | Returned as the actual remainder |

Excluding the circulating bath, both input and output total 13.710 kg. Retain the bath identity, actual component ledger and lot information when returning it for another charge. The duration counts 2400 paid processing ticks, followed by a material commit that takes no additional FE. Insufficient supply increases elapsed world time.

An incomplete structure, insufficient FE or output space that cannot hold the complete product set pauses processing. Paid progress remains available after repairs, power delivery or collection. Dismantling the controller produces one saved body containing inventory, remaining FE and paid progress. Replacing it still requires the complete surrounding structure. Unknown state and future-clock state are quarantined. Focused GameTests cover these transaction and recovery boundaries. The client also checked an in-process save and reload.

## Using the Aluminium

The existing manganese, chromium, niobium and vanadium processes consume aluminium as an aluminothermic reductant. Collect their metal products and alumina separately. Return the alumina to the dedicated cell, supplying a new anode and electrical work.

Clear workstation inputs and sneak-use with an empty hand to select Aluminium wire-rod casting. Load separated aluminium and leave binder and water slots empty. Each 108 g takes 200 ticks under the 750 °C program, producing one 108 g wire rod and returning excess metal. Clear inputs and select Aluminium wire drawing. One rod takes 160 ticks for four wires of 27 g each. At the existing 16 FE/t workstation rate, the steps cost 3200 FE and 2560 FE.

Assemble one porcelain insulator and one aluminium wire into a porcelain aluminium conductor. Click the output face with a stick, then connect the generator, conductors and a real consumer. Each section stores 512 FE, receives and delivers up to 128 FE/t, and consumes 1 FE as heat for every 32 FE delivered. The cell's two required terminals still use porcelain copper conduits.

## Boundaries and Remaining Work

Implementation and verification scopes are recorded separately below. In a separate flat test world, the client used explicitly supplied feed, components and metered power to complete real shaft-driven bath blending, electrolysis, rod casting and wire drawing. It did not play through the entire survival route from discovering a natural deposit. Natural sources and upstream processing are recorded within the actual scope of focused tests.

The 960 °C and 750 °C programs, charge times, FE costs and conductor loss are chosen gameplay parameters. The design does not include continuous heat transfer, bath phase diagrams, evaporative loss, temperature instrumentation, current efficiency, fluoride off-gas treatment or a physical voltage and resistance model.

Complete modern computers, crewed spaceflight, independent space and planetary dimensions, stargate routes, multi-planet logistics and Dyson engineering remain in the ongoing development scope. Equipment remains unchanged this round.


## 工艺资料

现实背景参考国际铝业协会 The Aluminium Story 的 Reduction、Anode Production、Raw Materials 三篇工艺资料，以及 USGS 1987 年 Circular 858-C 的冰晶石矿床条目。资料与读取元数据保存在工作区 dev/runtime/astratech-alpha39/drafts/sources/。

协会资料说明冰晶石与氟化铝浴盐、消耗碳阳极和碳衬阴极的工艺关系。当前木炭与糖黏结剂阳极沿用既有游戏路线，工业焦炭、沥青、残极回用和氟化物烟气治理仍待扩展。USGS 矿床条目支持天然冰晶石与碱性侵入体、伟晶质环境的关联，不用于推导游戏矿块的品位、高度和频率。

## 本轮验证记录

2026年12月30日已完成本轮构建、定向回归、正式包隔离客户端检查、备份安装与安装包版本回读。

| 检查 | 结果与范围 |
| --- | --- |
| 正式构建 | production-build-02 的 clean、jar、reobfJar 完成，退出码0 |
| 开局规则开启 | focused-on-05，选定73项必需 GameTest 全通过，退出码0 |
| 开局规则关闭 | focused-off-01，同一组73项全通过，退出码0，使用独立世界与实际配置快照 |
| 铝导线补充回归 | conduit-entities-on-01，1项通过，退出码0。真实铝导线通过 Forge FE 能力驱动自然刻拉线，2657 FE 分为2560 FE加工、80 FE线路热耗和17 FE工作台余电 |
| 正式包客户端 | production-bilingual-02 通过。中英文科技树、普通与Shift提示、动态质量单位、创造栏与搜索、真实世界配方、烘焙模型和实际加工均有记录 |
| 安装包回读 | installed-version-01 通过。从已安装文件取包，在隔离客户端模组列表确认0.1.0-alpha.39。未执行整包兼容测试 |
| 文件核验 | 文件名、mods.toml、Manifest版本一致，775个生产类、3938个资源。无测试代码、探针、嵌套jar或旧命名空间 |

正式包对应源码提交为 `714370a082d1830ca7028ba62d5f2eeb530572d8`，版本为 `0.1.0-alpha.39`，SHA-256为 `a43f1106b60a1318f789e6ce876fac677c1a749c434bd9c154ab0040a25f820e`。补充回归只增加测试，逐字节核对生产类、资源和正式包均未变化。

两轮73项回归覆盖矿物加工、电瓷与电网、配料余量、浴盐实际轴功、铝槽四向结构、满输出暂停、付费重载、带状态拆装、旧能力失效、重入和旧炉次续作。正式客户端实际提供237600 FE，电解付费230400 FE、铜线路热耗7200 FE，随后将同炉产铝自然刻铸杆、拉线，气体、浴盐和全部余料的元素账本闭合。

天然冰晶石检查是在花岗岩宿主上调用已注册生成特征，随后实际采掘、破碎与重选，没有采样普通新生区块的矿床分布。铝热下游实际执行了锰路线，铬、铌、钒三条路线及返回氧化铝再跑整炉电解未在本轮执行。旧炉兼容使用真实格式的预留炉次夹具，没有导入历史玩家存档。

两个客户端都运行于隔离的非输入桌面，前台、输入桌面和用户桌面窗口命中计数均为0。正式客户端的指针起终位置不同，记录不判断移动来源，也不据此声称指针全程静止。装备本轮保持不动，没有重跑装备专项。

首次正式候选发现两种冰晶石批次缺少模型，修复并重新构建后才安装。失败记录保留。GameTest日志仍有测试夹具的 `tag_test_a` 等缺失标签引用错误，未将日志描述为零错误。日志、冻结源码、配置、截图、备份与安装记录保存在工作区 `dev/runtime/astratech-alpha39/` 和 `dev/deployments/`。

## Verification Record

The production build, selected regression suite, isolated production client, backup installation and installed-artifact version readback completed on December 30, 2026. The same 73 required tests passed with primitive start enabled and disabled in separate worlds. One additional test used the actual aluminium conductor and registered Forge capabilities to power a naturally ticking drawing workstation. Its 2657 FE input closed into 2560 FE of work, 80 FE of line heat and 17 FE of consumer reserve.

The production client completed real shaft-driven bath preparation, all 2400 paid electrolysis ticks, rod casting and wire drawing. Its 237600 FE electrolysis supply closed into 230400 FE of cell work and 7200 FE of copper-line heat. Bilingual guides, ordinary and Shift tooltips, dynamic units, creative placement and searches, loaded recipes and baked models were checked separately. Both clients recorded zero foreground, input-desktop and caller-window hits. Pointer endpoints differed in the production run, so movement origin is not inferred.

The installed version is `0.1.0-alpha.39`, built from source commit `714370a082d1830ca7028ba62d5f2eeb530572d8` with SHA-256 `a43f1106b60a1318f789e6ce876fac677c1a749c434bd9c154ab0040a25f820e`. Its filename, mods.toml and Manifest versions match. The package contains 775 production classes and 3938 resources, with no tests, probe, nested jars or former namespaces. The supplemental test changed no production class, resource or jar bytes.

The configured cryolite feature was placed, mined, crushed and separated in a fixture. Ordinary new-chunk deposit distribution was not surveyed. Manganese aluminothermy was executed as a downstream consumer. Chromium, niobium, vanadium and a full recycled-alumina charge were not executed this round. Legacy reservations used authentic-format fixtures without importing historical player worlds. The client used supplied materials and power in an independent flat world. This was not a complete survival playthrough or full modpack compatibility test. Equipment was unchanged.

The first production candidate failed because two cryolite batch models were missing. They were fixed before the final rebuild and installation. Failed evidence remains available. GameTest logs also retain missing references to test-fixture tags such as `tag_test_a`. No zero-error-log claim is made.
