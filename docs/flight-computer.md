# 卫星飞控与 CC 电脑

支持 Minecraft 1.21.1 NeoForge。普通玩家无需安装电脑模组。要编程，请两端安装 CC: Tweaked，最低支持 1.123.0。可选装 CC: Sable 1.3.4，继续使用它的 `sublevel` 等 API。本模组提供 `orbit`、`satcom`、[船载导航](fleet.md) 和两类外设 `orbit_thruster`、[`orbit_gravity`](gravity.md)。刚接触 CC 的玩家可以先打开[飞行课示例世界](example.md)。

## 中文 Lua 终端

原版 CC: Tweaked 的终端以单字节字符格工作，并不原生支持完整 UTF-8 输入、颜色布局和换行。Nadir 保留不安装兼容模组时内置程序的基础汉字显示；要在电脑、监视器等终端正常使用中文 Lua，请在客户端和服务器同时安装 [CC: Tweaked Unicode Support 1.0.4](https://modrinth.com/mod/cc-tweaked-unicode-support/version/uhTiPJvG)。已验证 Minecraft 1.21.1、NeoForge 21.1.265、CC: Tweaked 1.123.0 的组合。此模组不打包或强制依赖该插件。

在 CC 电脑进入 `lua` 后试运行：

```lua
print("你好，地球！")
local name = read()
print("欢迎，" .. name)
```

Unicode 兼容模组会改变 Lua 字符串长度的部分行为。处理卫星照片、无线报文等二进制数据时，必须按**字节**计算长度，不要用字符数作为长度：

```lua
local byteLen = unicode and unicode.byte_len or string.len
local text = "中文"
print(byteLen(text)) -- 6 个 UTF-8 字节
```

Nadir 的内置通信和照片下载程序已兼容这两种环境。兼容模组对 CJK 字形按单个终端格渲染；它仍依赖 Minecraft 字体资源，并非完整的 Unicode 字素布局或双宽终端实现。第三方 CC 程序若假定 `#字符串` 恒为字节数，也需要检查兼容性。

开发环境可用 `./gradlew -PccUnicode runClient` 或 `./gradlew -PccUnicode runServer` 启动包含 CC、CC: Sable 和 Unicode 兼容模组的独立组合。

## 第一次读数

在卫星上装好 CC 电脑，右键开机，输入 `lua` 回车，再逐行运行下面的命令。

```lua
print(orbit.isOnboard())
local p = orbit.power()
print(p.charge, p.capacity, p.generated)
local earth = orbit.relative("earth")
print(earth.distance, earth.closingSpeed)
```

第一行应显示 `true`。第三行依次是剩余电量、总容量和发电功率。最后一行的第二个数大于零表示正在接近地球。输入 `exit()` 回到命令行，运行 `rom/programs/orbits/battery` 可连续读五次电量。

## 第一次拍摄

1. 用 `/sableorbit view satellite` 找到人造卫星。潜行放置 CC 电脑，让它和卫星属于同一 Sable 刚体。建议装在机身后方，前面的浅蓝色小窗是镜头。
2. 在电脑的 Lua 交互环境输入 `orbit.isOnboard()`，应返回 `true`。退出 Lua，在 shell 运行下面的第一条命令。程序转动机身跟踪地球并在屏幕显示预览。
3. 第二条命令拍摄 6K 图像。末尾可追加保存路径，如 `/disk/earth.png`。不填路径也会留下最近一次拍摄，可从地面按编号下载。

```sh
rom/programs/orbits/survey earth optical
rom/programs/orbits/survey earth infrared 6144 3456 60
rom/programs/orbits/mission earth 160 20 0.1
```

`survey` 是已知目标的辅助构图程序，不是无辅助的天文导航。它根据 `orbit.inspect` 同刻给出的镜头位置、坐标轴和目标显示几何中心控制姿态，横纵两个方向都须落在画面中央 10% 区域，且至少连续三次采样（跨四刻）构图稳定才请求拍摄。快门接单时还会重新检查构图，避免采样到曝光之间的漂移；30 秒内无法稳定对准时，可改用较宽视场。过小的视场仍可有意拍摄天体表面局部，并不强制目标整体入镜。

例如远离内太阳系时可运行 `rom/programs/orbits/survey sun optical 1024 576 5` 缩小视场。光学拍摄完成后，程序另从真实成片识别太阳亮区；亮区中心并非目标的几何真值。未检测到太阳可能是遮挡、目标太小或颜色不明确；部分遮挡、画面边缘截断、相似亮源都会降低识别可信度。几何对准和成功曝光均不保证看见太阳。

`mission` 会设定倾斜椭圆轨道并打印高度、相位、太阳辐照度和避障警报。电脑仍开机时，结束脚本后轨道仍有效。自然生成卫星的右键面板在修改同一目标的半长轴时保留倾角，必要时降低偏心率来保证近心点净空。

## 用恒星和太阳定位

让机头朝向开阔星空，在星载电脑运行 `rom/programs/orbits/starnav`。程序按当前朝向拍一张 512×320、水平视场 90° 的光学照片，消耗约 31.4 J。屏幕显示曝光刻、匹配星数、星位残差、机身前向与上方、日心距离和卫星质心的全局轨道坐标。太阳可在画面外。

```lua
local id = orbit.capture("optical", 512, 320, 90)
repeat sleep(0.1) until orbit.photo(id).progress == 100
local fix, reason = require("orbits.starnav").solve(orbit, id)
if fix then print(fix.tick, #fix.hr, fix.rmsArcsec) end
if fix and fix.position then
    print(fix.position.x, fix.position.y, fix.position.z)
else
    print(reason)
end
```

Lua 从曝光的 RGB 像素测量星点质心和亮度，按星间夹角匹配至少五颗亮星，求出 `right`、`up`、`forward`。返回的 `hr` 列出匹配的 HR 星号，`rmsArcsec` 是星位拟合的均方根角误差。窄视场、镜头遮挡或星点混叠可能导致 `too_few_stars` 或 `no_match`，此时换个朝向重拍。

星载光学快门同步读取质心处的理想全向太阳传感器。照片的 `sunSensor.ray` 是机身坐标系中指向太阳的单位向量，`flux` 是相对 1 AU 的直射辐照度，独立于太阳能板朝向。Lua 把光线转到全局方向 `sun`，用 `149597.8707 / sqrt(flux)` 算出日心距离 `distance`，再沿相反方向得到日心坐标 `heliocentric`。加上曝光刻的太阳星历位置 `sunSensor.origin` 即为 `position`。天体挡住太阳中心时只返回姿态和 `no_sun`。结果对应曝光刻，距离越远，同一角误差造成的位置偏差越大。

客户端和轨道相机共用 [BSC5P 亮星星表](https://heasarc.gsfc.nasa.gov/W3Browse/catalog/bsc5p.html)（Hoffleit 与 Warren，1991，NASA HEASARC），`rom/orbits/bsc5.csv` 收录 9,096 条有星等的记录。恒星方向固定在 J2000，亮度取 V 星等，色调由 B−V 近似。银河底图用 NASA [COBE/DIRBE 去黄道光全天观测](https://lambda.gsfc.nasa.gov/product/cobe/c_zsma.html)的 1.25 和 2.2 微米亮度作伪彩色显示。数据随模组离线提供。

## 从地球轨道排队拍行星

在星载电脑运行 `rom/programs/orbits/telescope mars jupiter neptune`，卫星会依次对准火星、木星和海王星。用 `rom/programs/orbits/telescope all` 拍八大行星，包括回拍地球。程序只控制姿态和相机，绕飞目标沿用当前设置。结束或按 Ctrl+T 暂停时，飞控转回自动调平。

也可以先排队，再统一开始。下面的命令分两次加入目标，查看队列后开始拍摄。

```sh
rom/programs/orbits/telescope add mars jupiter
rom/programs/orbits/telescope add neptune
rom/programs/orbits/telescope list
rom/programs/orbits/telescope run
```

卫星先尝试拍摄宽视场星空。取得定位后，程序用日心定位换算出的全局坐标和目标星历计算远行星的初始指向。日食、缺少导星、定位过期或拍摄近处天体时，改用飞控持续跟踪。机头进入目标方向 1° 范围后，望远镜在曝光刻微调光轴，按距离和天体尺寸自动变焦。遇到遮挡时先拍其余可见目标，再等下一次观测窗口。

每张 512×512 光学照片耗电约 41.2 J，成片逐张写入星载电脑的 `/telescope/天体名-曝光刻-编号.png`。任务在 PNG 写完后才出队。暂停或重启后用 `run` 继续，用 `clear` 清空待拍列表。星上需留出足够的磁盘空间。六面太阳系中的照片取自实际方块场景。镜头在地球包围球外时，光学相机按行星尺度将地球上的水源方块渲染为不透明海面。

## 从主世界或其他维度遥控

**默认没有无线指令处理程序。** 地面电脑不能调用卫星飞控。只有装在卫星上的电脑才能读传感器、控制任务、读取照片。玩家必须在星上编写 Lua 接收逻辑，也可以用下面的示例作为起点。自然生成和自制卫星都有持久加载票据，轨道附近没有玩家时，卫星自身和已开启的星载设备仍会继续运行。地面电脑也必须保持开机且所在区块已加载。

常加载不等于始终联网：地球等天体会遮挡信号，单跳上限为 8192 格，电量不足也可能断联。卫星经过遮挡区后可自动恢复通信，或部署有电且视线可达的[中继卫星](#收发器)绕过盲区。

先在卫星电脑运行 `edit /uplink.lua`，自己编写允许哪些数据和指令通过的函数。例如下面的实验设置仅放行状态、跟踪和拍照相关请求。把示例口令换成自己的无空格字符串。

```lua
local allowed = { status=true, power=true, plan=true, relative=true, link=true,
                  track=true, capture=true, photo=true, chunk=true }
return function(channel, reply, token, action, args, link)
  return channel == 4815 and token == "change-me" and allowed[action] == true
end
```

在星上运行 `rom/programs/orbits/onboard 4815`。按住 Ctrl+T 可停止接收。之后在地面电脑依次运行以下命令。跟踪需要几秒钟，拍照返回编号。把示例中的 1 替换成该编号，等进度到 100 后再下载。

```sh
rom/programs/orbits/ground change-me status
rom/programs/orbits/ground change-me power
rom/programs/orbits/ground change-me relative earth
rom/programs/orbits/ground change-me track earth
rom/programs/orbits/ground change-me capture optical 6144 3456 60
rom/programs/orbits/ground change-me photo 1
rom/programs/orbits/ground change-me download 1 earth.png
```

- 内建链路无需外设。在地面电脑接上 CC 无线调制解调器并运行 `set orbits.modem true` 可切换至无线模式。卫星自带跨维度收发器，普通无线调制解调器也能与它通信。自定义频道时地面运行 `set orbits.channel 4815`。
- 示例协议用明文广播。频道、口令和回复编号不能防窃听、伪造或重放。只在可信环境使用，避免包含敏感数据。飞行动作默认未获上述示例授权。按需在星上扩展白名单、限定目标和参数，或自行编写完整协议。永远不要执行来自无线电的代码。
- 接收程序另有 `inspect <名称>`、`orbit <名称> <半长轴> [相位 倾角 升交点 偏心率]`、`meet <目标> [速度]`、`impact <目标> [速度]`、`resume`。允许前先评估风险。撞击可能损伤玩家建筑。星上电脑可直接编写任务，不必使用无线电。
- PNG 大小取决于画面，6K 可能超过 CC 默认存储空间。先查 `bytes`，准备足够容量或用自己的程序逐块处理。要保留多张原图，请在缓存淘汰前存盘。

## Lua 接口

在六面太阳系执行 `/sableorbit mission landing` 后，可以用 `orbit.telemetry().mode` 观察自然生成的人造卫星。任务依次经过 `transfer`、`descent`、`landed`、`ascent`、`rejoin` 和 `verify`，结束后恢复 `orbit`。试飞期间，自动驾驶接管轨道、推进、姿态和避障设置。用 `/sableorbit mission status` 查看最终结果。

角度用度，时间用模拟秒，速度用格/秒，推力用 N。向量返回 `{x=...,y=...,z=...}`，坐标和方向采用全局轨道参考系，1 个轨道格对应 1000 公里。六面太阳系中的原版区块使用局部坐标，跨越分区时飞控的位置保持连续。名称可填 `earth`、`moon`、`sun` 等唯一标识，冰环、小行星带及玩家刚体用 UUID。

| 星上接口 | 行为 |
| --- | --- |
| `orbit.isOnboard()` | 所有电脑可查询本机是否在卫星上。其余飞控接口每次都校验位置 |
| `orbit.telemetry()` | 返回位置、镜头坐标 eye、速度、质量、角速度 spin、前向 forward、上方 up、引力加速度 gravity、推力 force、喷口位掩码 jets、航态和轨道参数。着陆试飞期间位置、速度、镜头和船体方向均使用全局轨道坐标 |
| `orbit.power()` | 电量 charge、容量 capacity（J）、percent、发电 generated 和耗电 draw（W）、本次加载以来总耗能 consumed 及其中的平移推进耗能 propulsionConsumed（J）、面板数 panels、相对辐照度 flux、是否完全遮光 eclipse、是否自制 manufactured |
| `orbit.panels()` | 自制卫星返回 left 和 right 两块板的 pitch、tilt 及 automatic=false。自然卫星返回 automatic=true |
| `orbit.panel("left", pitch, tilt)` | 仅用于自制卫星。left、right、both 分别选择机身局部 −X、+X 或两块板。俯仰角 pitch 为 −180° 至 180°，倾角 tilt 为 −90° 至 90°，省略时取 0° |
| `orbit.panel("both", "sun")` | 按当前姿态和各自的支点对准太阳一次。持续追日可运行 `rom/programs/orbits/solar` |
| `orbit.plan()` | maxCruiseSpeed 是可指定的最高巡航速度，maxAcceleration 是当前质量下的最大加速度，deltaV 是剩余电量全部用于电推时的理想速度增量。会合或航点任务另有本航段的巡航设定 cruiseSpeed。已有轨道时还返回目标 UUID、近远心距 periapsis / apoapsis、参考半径 referenceRadius、实际半径减参考半径 radialError 和参考周期 period（秒） |
| `orbit.relative(name)` | 相对位置 delta、相对速度 velocity、距离 distance、接近速度 closingSpeed、视线可达 visible。closestTime 和 closestDistance 按当前相对速度预测未来 120 秒内最近接近的秒数和距离 |
| `orbit.history()` | 飞行记录仪，每秒一行，保存最近两分钟的位置、速度、质量、太阳辐照度、任务、喷口和避障状态，重启清空 |
| `orbit.scan(range=512, offset=0)` | 每页最多 64 个目标，含休眠小行星与加载中的玩家刚体。下一页将 offset 增加 64 |
| `orbit.inspect(name)` | 返回目标的 id、type、position、velocity、mass、radius 和 distance。具有六面地表的天体还提供 surfaceGravity（地球重力倍数）、gravityRange（格）和 escapeSpeed（当前位置相对该天体的逃逸速度，格/秒）。`surface` 返回最近面的 `face`、面宽 `width`、垂直格距 `kmPerBlock`、距参考面的 `altitudeKm`、介质 `layer`、压力 `pressureBar` 和相对地球海平面密度 `relativeDensity`。`j2000` 包含参考轨道的半长轴（公里）、偏心率、倾角和周期（天）。opticalCenter 为几何参考中心，camera 包含同一游戏刻的 tick、eye、forward、up、right、spin |
| `orbit.setOrbit(name, a, phase=0, inclination=0, node=0, e=0.012)` | 半长轴允许小数，最大 8192 轨道格，偏心率须满足 0 < e ≤ 0.85，近心点须留出空间。倾角 180 度可逆行 |
| `orbit.fly("rendezvous", name [, speed])` | 接近并匹配目标速度，在包围球外留出余量。可指定 (0, 2048] 格/秒的巡航速度；省略时就近采用经济巡航，深空航段按距离和电量提速 |
| `orbit.fly("impact", name, speed=12)` | 速度范围仍为 (0, 48] 格/秒。持续追击目标，忽略对该目标的避障。其他障碍仍会触发修正。可指定另一个刚体的 UUID |
| `orbit.fly("waypoint", x,y,z [, speed])` | 前往全局轨道坐标并刹停，巡航速度与会合使用同一套规则 |
| `orbit.fly("velocity", x,y,z)` | 跟随全局轨道速度向量，模长最大 2048 |
| `orbit.fly("burn", fx,fy,fz, seconds)` | 施加有界世界推力 0.05 至 60 秒，结束回到已设轨道 |
| `orbit.fly("localBurn", fx,fy,fz, seconds)` | 与 burn 相同，改用机身局部坐标。沿 +Z 施力会点燃正面喷口 |
| `orbit.fly("hold")`、`orbit.fly("coast")`、`orbit.fly("orbit")` | 定点、滑行、恢复绕轨。滑行时避障仍可介入 |
| `orbit.fly("freefall")` | 关闭飞控的平移推进与姿态控制，不取消引力、不限物理速度。避障只报警不施力；离开此模式后原有的避障及姿态设置重新生效 |
| `orbit.setAvoidance(enabled)` | 允许或禁止默认避障 |
| `orbit.attitude("level")`、`"damp"`、`"free"` | 自动调平并消旋、仅消旋、放开姿态控制 |
| `orbit.attitude("rate", x,y,z)` | 跟随机身坐标系角速度，模长最大 1 弧度/秒 |
| `orbit.attitude("track", name)`、`orbit.attitude("point", x,y,z)` | 持续跟踪目标或让机头朝向世界方向向量。镜头沿机身局部 −Z 轴 |
| `orbit.capture(band="optical", w=640, h=360, fov=60 [, centerTarget])` | 快门在调用的游戏刻曝光并返回编号，后台排队出片。宽 1 至 6144、高 1 至 3456、水平视场 1 至 150 度均由玩家选择；可选目标名称/UUID 仅用于检查曝光当刻其几何参考中心位于画面中央 10%，未对准不拍摄 |
| `orbit.telescope(name, size=512)` | 按天体名精跟踪并曝光，返回照片编号。机头须先转到目标方向 1° 内，镜头与目标中心间须视线畅通。边长 1～3456，视场可小于 1°。与普通快门共用冷却、电池、队列和相册。`orbit.photo(id).telescope` 含 `target`、曝光距离 `distance` 和成片中落在目标深度范围内的不透明像素数 `pixels` |
| `orbit.photo(id)` | tick 是曝光刻；eye、forward、up、right 是曝光当刻镜头的世界坐标和方向，horizontalFov 与 fov 同为水平视场角；stage 为 queued（等待）、rendering（处理中）或 ready（可读取）；queuePosition 从 1 起，不在等待中为 0。另有 band、width、height、fov、progress、bytes、chunks 与 preview。预览为最多 48×18 的 term.blit 背景色行 |
| `orbit.readPhoto(id, i)` | 从 1 到 chunks 顺序读取 PNG 二进制串，每块至多 12288 字节。按返回的曝光编号取图，缓存有界，重启丢失 |
| `orbit.readPixels(id, x, y, w, h)` | 读取已完成照片的原始 RGB8 矩形，坐标从左上角 (0,0) 起；逐行从左到右、每个像素依次 R/G/B 三字节。每次最多 4096 像素、64 行，与下载原图的对应像素完全相同 |

`telemetry().hazard` 空表表示未发现风险，否则含 id、seconds、clearance 和 escape。太阳方向向量 sun 指向太阳中心。solarFlux 是以 1 AU 为单位的相对辐照度，按距离平方反比和两块面板的实际可见比例计算。altitude 是相对母星包围球的高度。jets 的低六位依次是下、上、北、南、西、东。tick 为当前时刻，sampleTick 为最近一次导航采样。

星载电脑执行 `orbit.capture` 的游戏刻就是曝光时刻：先固定镜头姿态、视场内的服务端场景和太阳光照，再交全服共用的单线程按接单顺序渲染。前一张正在渲染时不用重试；等待期间卫星或目标移动，不会改变已经曝光的构图。每颗卫星的快门最短间隔为 20 刻；冷却结束不必等上一张出片。地面无线指令以**星上收到并执行**为准，不是地面按键时刻。

光学 `optical`、模拟热红外 `infrared`、模拟紫外反射 `ultraviolet` 和对数距离 `depth` 均输出所选分辨率的 RGB PNG。红外根据发光强度、光照与表面颜色估算，推进器喷口按实际输出增加热信号，并保留物理遮挡；紫外仍模拟反射。没有真实温度或热传导，也没有客户端材质包、玩家皮肤或光影效果。

为保护服务器，最多同时保留 64 个待处理或正在处理的曝光，冻结快照预算单张 32 MiB、全服 128 MiB。超限会明确报错，不扣电、不降分辨率，也不会改到另一个时刻再拍。每颗卫星保留最近 4 个已处理的编号，全服成片缓存最多 128 个编号、160 MiB PNG，先淘汰最早完成的；淘汰后不能再下载，但最新的可打印预览单独随存档保存。重要原图请及时存盘。

### 直飞深空天体

在卫星上运行以下 Lua 命令即可直飞冥王星，无需沿途保持无线连接：

```lua
orbit.fly("rendezvous", "pluto")       -- 自动选速；只需下令一次
print(orbit.plan().cruiseSpeed)        -- 本航段设定值，不是实际速度
-- 若要自己选择速度，改用 orbit.fly("rendezvous", "pluto", 2048)
```

飞控不会传送卫星或加快天体时钟。它靠自身推力加速，追踪移动中的目标并在末段制动。`waypoint` 与 `rendezvous` 都只在下令时选一次巡航速度；会合速度相对目标计算。

- **本地飞行**：余程不超过 8192 格时保持 3～12 格/秒的经济巡航，综合质量、距离、当前接近速度和待机耗电。
- **深空飞行**：每多 3600 格，自动巡航设定在本地值上增加 1 格/秒；若已朝目标飞得更快，可沿用当前接近速度。额外提速按起步和刹停的理想推进预算估算，最多使用出发电量的 80%，不会超过 2048 格/秒。这优先缩短长途航程，既不是严格的最省电解，也不保证一小时内到达。光照、修正和待机都会改变实际用电。
- **手动选速**：显式传入速度可覆盖自动预算，但不能凭空增加推力或电量。2048 格/秒是导航指令上限，不是引力飞掠的物理限速。航电始终按工作时间耗电，电推只按实际交付的冲量计费：加速、制动、转向都耗电，匀速无动力滑行不会因速度高而额外扣电。

**高速接近保护**：飞控结合相对位置、速度、刚体外形范围和当前质量允许的制动力，提前降低相向高速航段的目标速度；减速仍通过原来的有限推力与电池完成，不会在附近直接钳制实际速度。高速卫星在接近已加载的 Sable 刚体（包括有实体方块的天体）时，额外扫掠下一物理子步内的实体碰撞形状；没有实际预测接触时不产生碰撞响应。自由飞掠及断电状态不获得免费推进。该保护并非通用的精确连续刚体求解器（转动采用有界近似），也不覆盖普通世界静态方块、实体或仅用于渲染的气态云层；请为高速飞行预留足够净空和电量。

长途卫星仍保留必要的区块与计算机加载。深空飞行速度提高并不会消除沿途生成空区块带来的磁盘和服务端负担，大跨度航线请留意存档空间。

### 在木星附近无动力飞掠

先让卫星进入从木星侧面掠过、有足够净空的航线，再在星载电脑关闭推进。不要用一直指向木星的会合命令来代替飞掠。下面的读数只做观测，不控制卫星：

```lua
orbit.fly("freefall")
local before = orbit.power().propulsionConsumed
local function speed(v) return math.sqrt(v.x*v.x + v.y*v.y + v.z*v.z) end
for i = 1, 10 do
    local j, s = orbit.relative("jupiter"), orbit.relative("sun")
    print(j.distance, speed(j.velocity), speed(s.velocity), orbit.power().propulsionConsumed - before)
    sleep(1)
end
```

比较进入和离开时**距木星相同**的位置：木星系速度主要改变方向；日心系的速度大小可能增加，也可能减少。在最低点比进场快，本身不能证明弹弓助推。最后一列是自切换以来卫星飞控的平移推进耗能，纯引力飞掠为 0 J；太阳能充电和电脑待机是另一笔账。自装的外部推进器须另行停机。自由落体不保证避开行星和卫星，`closestDistance` 只是直线预测。需要结束时下达新的飞行命令，例如已设轨道的卫星可执行 `orbit.fly("orbit")`。明确选择的 `freefall` 会保存，服务器重启后也不会擅自点火；旧档和其他临时飞行命令仍按原规则恢复。推进耗能计数在重载后从零开始。

### 电量预算

电池容量 120,000 J，工作待机功耗 1.5 W。两块板分别计算，每块在 1 AU 时发电 90 W，最近处限为 180 W。完全进入阴影时停止发电。星体按转动后的立方体检测，碎块按剩余的方块检测。传感器读取免费，设置轨道、切换飞行任务、设置姿态、开关避障依次消耗 12、3、2、1 J；切入 `freefall` 断推免费。每 1 N·s 实际交付的平移冲量仍消耗 0.6 J；较小的速度改变量自然少用推进电能，但更长的飞行可能增加待机耗电。拍照消耗 `15 + 宽 * 高 / 10000` J。

自制卫星的板面初始朝机身局部 +Y。先绕局部 Z 轴转动 tilt，再绕 X 轴转动 pitch。板面正对太阳时获得全部光照，倾斜时按入射角余弦降低发电，背光时发电为零。关机、拆除电脑和重载存档都会保留最后的局部角度。调节太阳能板无需电量，电池耗尽时可以重新对准太阳充电。

空白卫星在 CC 电脑关闭或拆除后停止主动控制。重启时先滑行。可将自己的飞行任务写入 `startup.lua`，例如每次开机执行 `orbit.setOrbit("earth", 160, 0, 15)`。命令电量不足会报错，可以用 `pcall` 处理。

### 收发器

想跨过地球背面的盲区，可以在另一颗同时看得见地面站和目标的卫星上运行 `rom/programs/orbits/relay`。它每五秒显示一次地面站连接和电量。按 Q 关闭。中继不必知道目标卫星允许哪些指令。

- `satcom.link()` 在星上返回到主世界出生点地面站的连接状态 connected、中继数 relays、单跳距离上限 range 和本机中继开关 repeater。找不到路径时 relays 为 −1。与各面地面电脑实际通信时，会按电脑所在天体、面和坐标计算遮挡。
- `satcom.relay(true)` 让当前卫星参与转发，传入 false 可关闭。普通存档默认关闭，电脑关机也会停止中继。中继只转发数据，收端仍须自行编写处理程序。
- 六面太阳系的天线按地表、船体或轨道位置通信。其他维度共用地球 +X 一侧的模拟站点。单跳不超过 8192 格，优先直连，否则经最多六颗有电的卫星绕过天体。星上发送消耗 `1 + 字节数 / 1024` J，接收消耗 0.1 J，每次中继消耗 `0.5 + 字节数 / 2048` J。
- `satcom.open(channel)` 和 `satcom.close(channel)` 订阅或关闭频道，可同时开 16 个，频道范围 0 至 65535。
- `satcom.transmit(channel, replyChannel, message)` 发送至另一端。消息为最多 16384 字节的字符串。地面之间不互通，卫星的下行同时广播给 CC 无线调制解调器。
- `local event, ch, reply, message, link = os.pullEvent("satcom_message")`。link 为 `"link"` 或 `"modem"`。使用物理调制解调器时照常处理 CC 的 `modem_message`。复杂结构可自行序列化。
- 最小星上示例只回传质量，不接受操作。

```lua
satcom.open(42)
while true do
  local _, channel, reply, msg = os.pullEvent("satcom_message")
  if channel == 42 and msg == "mass?" then
    satcom.transmit(reply, 42, tostring(orbit.telemetry().mass))
  end
end
```

### 玩家推进器

右键熔岩或创造推进器，面板上方直接显示短 ID。启用高级模式才可写入。切换模式将油门归零。电脑可直接相邻或用 CC 有线网络连接，按 ID 或别名选择已连接设备。没有全服远程寻址权限。

```lua
local engine = assert(peripheral.find("orbit_thruster"))
print(textutils.serialize(engine.status()))
engine.setAlias("port")
engine.setThrottle(40, true) -- true 在安装点施力，false 在质心施力
engine.pulse(75, 20)         -- 20 刻后归零
```

`status()` 返回 id、alias、advanced、creative、rpm、lava、power、output、force、localThrust 和 nozzle。油门范围为 0 到 100，脉冲持续 1 到 1200 刻，`stop()` 立即请求停机。持续油门保存至存档，定时脉冲重载后自动停止。实际输出仍需动力和燃料。短 ID 以 # 开头。别名跨维度唯一，统一转小写，字母开头，最多 24 个英文字母、数字、下划线或连字符，传空串释放。运行 `rom/programs/orbits/engine` 列出接入设备，`rom/programs/orbits/engine port 25 10` 运行短脉冲。

### 控制周期与限制

内置 Cobalt 解释器只运行模组自带的 [autopilot.lua](../src/main/resources/lvjia/nadir/autopilot.lua)，每四刻根据导航采样决定任务、接近速度、避让力度和姿态控制。玩家程序运行在 CC 自身的 Lua 环境中。Java 负责逐物理步施力、传感器计算和图像处理。系统按加装后的质量限推，避障用四秒相对直线预测和包围球，不能保证避开高速、突发或密集碰撞。轨道和明确设置的断推状态保存到存档，其他临时任务、姿态和避障覆盖在重启时清除。未设置断推时，预置卫星回到已保存轨道，自制卫星等待 CC 命令。

### 冥王星协作着陆垫任务（机载 CraftOS）

在普通 Workshop 空白卫星的核心**背后**（本体 +Z，镜头在 −Z）放一台 CC 电脑，开机后运行：

```
/rom/programs/orbits/pluto
```

机载程序直接使用本机的飞控与真实 optical 相机，不需要地面电台持续在线。普通交会指令负责航程和制动；接近冥王星时速度没有降下来就不进巡检。搜索不再逐面悬停。卫星沿冥卫一轨道之外的安全壳层，在冥王星随体坐标系中飞过两条相互垂直的完整环线，靠现有推进器维持约 4.2 格/秒的横向巡检速度，镜头持续朝向冥王星中心。这是耗电的主动巡检，不是更改天体质量或推进时间来缩短开普勒轨道。按实际飞过的角度切换圈次，不按倒计时假定飞到。

巡检只在镜头对准、确实在飞、距离上张至少 80 tick（4 秒）且观察方向已变化至少 14°时才申请一张 192×192、34° 视场的 optical 曝光。同一时刻只等一张图，排队渲染时卫星仍在飞。着色可疑的小块只会提名**曝光刻**可见的固定六面小区，按格去重，最多保留 8 个复核任务；不会以渲染完成时的卫星位置代替曝光位置。飞完两个方向后才按优先级回访，复核最短间隔 40 tick。每趟最多 96 张（其中巡检最多 64 张），保留返航电量；遇到相机繁忙错过大片弧段、单帧疑点过多或任务列表截断时会提示采样不完整，不等于该处没有着陆标。

用同一材料（钻石块或蓝色羊毛）搭一个完整十字：中心一块、四边各至少两块，最小共 9 块。初筛只认颜色斑块；复核必须在新照片中完整识别十字，再在对应安全格上用两个不同视场独立对准确认。方块 ID 不参与图像识别；地图色相同的材料无法区分。遮挡、太小、多个相混的十字、弱色块和不可靠的轮廓均不给着陆许可。

直达巡检位仅用于同侧低速情形，否则先到外层绕行减速。卫星只有在固定巡检格上停稳，拍摄两次、用不同视场确认十字位于格中心，并确认实体有支撑、进出通道无阻挡后才会下降。下降限速 0.72 格/秒，最后 2 格限 0.20 格/秒。由原有推力、转动、耗电和碰撞工作，不瞬移、不破坏方块。接地由实际机体碰撞外形相对支撑面的间隙、漂移与速度确认；连续停留 100 tick 后起飞，调平并进入冥卫一之外的绕冥轨道。没找到、安全性不明或低于返航储备，只尝试安全驻轨。轨道控制及机载计算机均依赖剩余电力，不能永续产能。程序不改写玩家的 `startup.lua`；切断 CC 电源/重启不会自动恢复已许可的下降，开机后可手动重跑。

专用 `orbit.plutoBerth(...)` 仅供本机标准套件。新增 `transfer/stopTransfer`（取得交会指令收据；仅可取消自己的交会）、`survey`（附近启动）、`surveyArrive`（由当前冥王星交会交接）、`sample`（移动采样）、`still`（悬停复核）；原 `status/select/arrive/move/dock/park/widen` 保持固定格缓慢停靠的用途。没有任意世界坐标或目标追踪接口。`select` 接受六个原版方向名和两个 -9…9 的整数格号；`dock` 不接受坐标，快速、偏移、障碍、低电或冥卫一过近均拒绝。离开后仍使用普通绕轨/避碰机制；`widen` 仅可扩大仍在执行的本次绕冥停泊轨道，不会启动或恢复飞行，机组改轨或断推后失效。

正常取消请优先用 `orbit.plutoBerth("park")` 撤回并驻轨；发生紧急情况可用 `orbit.fly("freefall")` 即时断推，电量为零仍可执行。断推会撤销巡检/停靠，旧程序不得自动重开引擎；惯性和引力仍会继续作用。
