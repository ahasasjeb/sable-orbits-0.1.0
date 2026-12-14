# Sable Orbits 0.1.0

Minecraft Java 1.21.1 · NeoForge 21.1.265（测试目标）· Sable 2.0.6 · Java 21。
客户端和服务端的 mods 目录都放 Sable 和本模组。不需要 Create 或机械动力航空学；不要解包 JAR。

## 进入太阳系

首次有玩家进入宇宙维度时会生成太阳系。用创造飞行或旁观模式进入，下面的位置可以看到内行星。最后一条命令显示主要天体的实时坐标和 UUID。

```mcfunction
/gamemode spectator
/sableorbit view sun
/sableorbit system
```

新太阳系按每个天文单位 250 格换算，初始质心在 (0, 156, 0)。太阳边长 40 格，地球 13 格，土星 25 格。用 `/sableorbit view saturn` 查看土星与冰环，用 `/sableorbit view moon` 查看月球，按 Tab 可选择其他天体。已生成的旧太阳系沿用原来的尺寸和轨道。

切换到创造模式可以直接在行星和卫星表面搭建，建筑会随天体运动并改变其质量。小行星和环冰由可采掘的原版方块组成。使用下方的组装命令可以创建独立的黑曜石刚体，观察近距离引力扰动或碰撞。

## 跑一次内置演示

用新测试存档，开启作弊或拿 OP。切到旁观或开启创造飞行，避免自己掉进虚空。

```mcfunction
/gamemode spectator
/execute in sable_orbits:space run tp @s 0.5 120 0.5
/sableorbit demo
/sableorbit status
```

指令会在附近造一组 4 块和一组 1 块圆石，再把它们转成两个刚体。稍微飞远一点看，两者都绕共同质心转，重的幅度更小。再次输 status 可看圈数、质心漂移和半径。
两个演示刚体会自动 pin，离开后也会继续占用服务器资源。命令回显有两个 UUID；可以分别运行 `/sableorbit unpin <UUID>` 解除强制加载，不会删除刚体。演示统计仅在当前开服/开档会话保留。

返回原世界，例如 `/execute in minecraft:overworld run tp @s 0 100 0`。先保持飞行，再降落。

## 把自己建的方块物理化

1. 在测试存档里搭一个与地面、脚手架分离的小结构。第一轮用完整的实心方块，方便观察。
2. 执行 `/sableorbit assemble <x1> <y1> <z1> <x2> <y2> <z2>`，填选区两个对角。比如在太空中：
   ```mcfunction
   /fill 30 120 30 31 120 30 minecraft:cobblestone
   /sableorbit assemble 30 120 30 31 120 30
   ```
   命令会**搬走原选区的方块**来创建刚体，而不是复制。先用测试存档，别圈到原建筑或重要机器。仅接受已加载区块、每轴最多 32 格、共最多 4096 个格子的一个面相连结构，无流体、方块实体（箱子、熔炉等）或基岩等不可破坏方块。
3. 可用 `/sableorbit velocity <UUID> <vx> <vy> <vz>` 指定世界速度（格/秒），`/sableorbit pin <UUID>` 强制加载，`/sableorbit unpin <UUID>` 解除。指令要求 OP 权限。其它维度也可用组装命令，但只有 Space 开启本模组的相互引力。

## 实现和范围

- 每个 Sable 物理子步按世界质心计算软化引力，再将冲量转换到刚体局部坐标。超过 96 个刚体时对远处物体分组，近处保留逐对计算。演示双星之间沿用原来的引力强度。
- 系统包含太阳、八大行星、五颗矮行星、13 颗卫星、10 组岩石、28 组环冰和 6 组外围冰岩。Sable 的持久加载票据保存这些刚体，存档 Mixin 保留线速度和角速度。太阳参与质心运动，轨道只在生成时初始化。
- 木卫一、二、三按 1∶2∶4 的初始周期设置。地球、火星和木星附近使用加强的近距离引力，对玩家组装的刚体同样有效。土星环的冰块按稀疏冰粒群折算质量。
- 玩家组装的刚体在加载期间参与引力。需要持续模拟时使用 `/sableorbit pin <UUID>`。玩家仍使用原版重力，适合创造飞行和旁观。

## 从源码构建

JDK 21，运行 `./gradlew build`（Windows：`gradlew.bat build`）。产物在 `build/libs`。
`./gradlew runServer` 或 `./gradlew runClient` 是开发启动入口。第一次下载的依赖来自 NeoForge、Mojang 和 Modrinth。
`tools/smoke.py` 需要 Python 3 和一套已经安装的 NeoForge 21.1.265 专用服务端；在测试服中完成 EULA 设置，把两个模组放进 mods，再传入一个没有 world 文件夹的测试服务端目录。脚本会创建测试世界，验证两圈和独立组装，再关闭服务端。测试服务器应仅绑定环回地址，勿开放到公网。

如果已安装同版本专用服，也可以用 `JAVA_HOME=/path/to/jdk21 python3 tools/build-from-server.py /path/to/server` 编译专用服版本。包含宇宙渲染器的双端 JAR 使用 Gradle 构建。
