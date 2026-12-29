# 飞行课示例世界

[下载 Flight Lab 示例存档](../examples/Sable-Orbits-Flight-Lab.zip)

飞行课在主世界提供实验台和一台星载电脑。两端运行真正的 CC 程序。用主控台可以直接试飞、拍照、查看电量和测试推进器。只有飞行课预设会自动安装演示接收器。普通存档仍须自行编写星上授权逻辑。

## 安装与第一张照片

1. 在 Minecraft Java 1.21.1 的 NeoForge 实例中安装 Sable 2.0.6、Create 6.0.10、CC: Tweaked 1.123.0 和本版 Sable Orbits。CC: Sable 可选。
2. 在单人游戏中创建新世界，切换到「世界」页面，选择世界类型 **飞行课（和平）**。可自行填写种子。也可把上方的 ZIP 解压到 `saves` 目录，确认 `saves/Sable Orbits Flight Lab/level.dat` 存在。压缩包使用相同的飞行课预设和种子 12619。
3. 第一次进入时会生成太阳系并布置实验台。等待两台电脑开机，地面主控收到卫星回应后会显示「已连接卫星」。
4. 沿蓝色地砖走到中间，右键电脑，按数字 **3**。卫星会先转向地球，再拍一幅 320×180 光学照片。收到的是小屏预览，按数字键返回菜单。
5. 退出电脑，空手右键实验台右侧的照片打印机。取出背包里的照片，右键身后的墙面粘贴。每张照片独立保存 160×90 彩色图像，换了拍摄目标也能保留之前的照片。生存模式下可拆下照片重新张贴。普通世界的打印机可从创造模式的「Sable 轨道」标签页取得。

按键直接生效，无需回车。

| 按键 | 操作 |
| --- | --- |
| 1 | 请求遥测。查看轨道高度、质量、电池焦耳数与实时发电功率 |
| 2 | 飞入绕地倾斜椭圆，半长轴 42 格，倾角 18°，偏心率 0.1，持续跟踪地球 |
| 3、4、5、6 | 依次试拍光学、模拟红外、模拟紫外和深度图 |
| 7 | 启动台上的推进器一秒，观察喷气和实际输出 |
| 8 | 恢复半径 32 格的水平圆轨道、姿态调平和避障 |
| 9 | 切换半重力球。在地面关闭飞行后走到主控旁跳跃，再按一次关闭重力场 |
| 0 | 回到 CC 命令行。输入 `startup` 并回车可再次运行主控程序 |

如果按 1 提示「无回应」，可能是天体遮挡了链路。等卫星绕到地球另一侧再按 1。长期离线时，用 `/flightlab satellite` 到卫星旁检查机身下方的电脑是否开启。输入 `/flightlab` 返回实验台。飞行课采用和平难度、创造模式、固定白天，示例程序的无线频道 42601 和 42602 使用明文，仅供单人练习。

## 从改一行开始

### 第一课　改名字

在地面主控按 0，依次运行下面三行，每次输完一行按回车。

```sh
hello
edit hello
hello
```

在编辑器里把第一处 `"Pilot"` 换成自己的英文名。按 Ctrl，选 Save 保存，再按 Ctrl 选 Exit 退出。第三行会打印新名字、电脑编号和电脑是否在卫星上。

### 第二课　调整推力

地面主控里输入 `edit pulse`，找到 `engine.pulse(30, 20)`。第一个数是百分比，第二个数是游戏刻。改为 `engine.pulse(50, 40)`，保存并退出，再运行 `pulse`。观察喷口持续约两秒。运行 `startup` 返回菜单后，按 7 也会执行你改过的程序。

### 第三课　看电量、跟踪月球

用 `/flightlab satellite` 找到卫星。右键机身下方的电脑，按住 Ctrl+T 停止教学接收器。依次运行 `first`、`battery`、`edit aim`。把 `"earth"` 改为 `"moon"`，保存后运行 `aim`。再用以下命令试拍。完成后运行 `startup` 恢复监听。

```sh
rom/programs/orbits/survey moon optical 640 360 45 moon.png
```

想试 6K 时，在星载电脑运行 `rom/programs/orbits/survey earth optical 6144 3456 62`。这次曝光需要约 2139 焦耳，处理时间会更长。默认只看预览，完整 PNG 仍可通过 `orbit.readPhoto` 分块读取，下一张照片会替换它。要直接存盘，先检查磁盘空间，再像上一条命令一样在末尾加文件名。

要在普通存档练习，也可以直接运行 `rom/programs/orbits/hello`、`rom/programs/orbits/pulse`、`rom/programs/orbits/jump`、`rom/programs/orbits/first`、`rom/programs/orbits/battery` 或 `rom/programs/orbits/aim`。ROM 只读，需要修改时先复制，例如 `copy rom/programs/orbits/first.lua mine.lua`，然后运行 `edit mine`。

### 第四课　组装自己的卫星

实验台左侧的木桶里有 13 个铁块、两台高级电脑和一把钻石镐。把铁块投入旁边的制造机，取出卫星物品，前往宇宙维度后右键释放。给新卫星装一台电脑，从 `rom/programs/orbits/first` 开始。运行 `rom/programs/orbits/solar` 让两块板每秒追日一次，观察发电量。按 Ctrl+T 停止，板面会保持最后的角度。继续阅读 [飞控 API 与远程通信](flight-computer.md)，编写自己的任务。

### 第五课　看看村民怎么飞

在游戏聊天框输入 `/flightlab fleet` 查看本世界的飞船数量，再试 `/flightlab fleet 1`、`/flightlab fleet 2` 和 `/flightlab fleet 3`。留意船上的电脑、推进器、生活区和耕地。比较不同大小的飞船如何设置航线和避障。使用 `/flightlab` 回到地面主控台。

## 开发者复现

运行 `python3 tools/showcase/build_world.py` 可用 Python 3.10+ 标准库重建 ZIP。存档只带从飞行课预设读取的世界生成设置，不含玩家数据。模组在首次进入飞行课时布置实验台，玩家修改过的电脑不会在重进时被覆盖。

用 JDK 21 运行下面的独立开发服测试。测试会使用世界类型 `sable_orbits:flight_lab` 创建世界，启动两台真实 CC 电脑，依次测试中文遥测、拍照、打印、贴墙、照片存取和轨道控制，打印 `SHOWCASE_COMPLETE` 后停服。

```sh
bash gradlew --no-configuration-cache -Pcc -I tools/showcase/init.gradle runServer
```
