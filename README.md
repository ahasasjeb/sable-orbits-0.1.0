# Sable Orbits 0.1.0

Minecraft Java 1.21.1 · NeoForge 21.1.265（测试目标）· Sable 2.0.6 · Java 21。
客户端和服务端的 mods 目录都放 Sable 和本模组。不需要 Create 或机械动力航空学；不要解包 JAR。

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

- Sable 的物理子步前，用有效质量和世界质心计算软化引力。每一对相反冲量累加，再按刚体转换为局部向量，交给原版 Sable/Rapier；无 Mixin、无 Sable fork。
- 仅对太空维度已加载的 Sable sub-level 生效。远程轨道存档、任意方向的原版玩家重力、行星地表、穿维度飞船、性能大场景都不在这个版本里。
- 原型的引力常数按游戏尺度调整；近距离有软化和单对加速度限制，不能拿它做天体测算。玩家最好用飞行或旁观，不会随船引力场漂浮。
- 两体演示测试时不要先放其它刚体：同一个太空维度里所有已加载刚体都会参与引力。大批量刚体并非优化目标。

## 从源码构建

JDK 21，运行 `./gradlew build`（Windows：`gradlew.bat build`）。产物在 `build/libs`。
`./gradlew runServer` 或 `./gradlew runClient` 是开发启动入口。第一次下载的依赖来自 NeoForge、Mojang 和 Modrinth。
`tools/smoke.py` 需要 Python 3 和一套已经安装的 NeoForge 21.1.265 专用服务端；在测试服中完成 EULA 设置，把两个模组放进 mods，再传入一个没有 world 文件夹的测试服务端目录。脚本会创建测试世界，验证两圈和独立组装，再关闭服务端。测试服务器应仅绑定环回地址，勿开放到公网。

如果已安装同版本专用服，也可以用 `JAVA_HOME=/path/to/jdk21 python3 tools/build-from-server.py /path/to/server` 直接编译。它只读取该安装的 NeoForge/Minecraft/Sable 依赖，不把它们打进输出 JAR。
