# 独立相机与 Lua 外围设备

独立相机是可单独放置的方块设备，不要求已登记的卫星或星载电脑。可放在普通世界的固定位置、行星地表的建筑、Sable 船体或卫星上。方块的安装方向决定镜头基准姿态，随所在刚体一起移动、旋转。直接右键按默认光学模式拍摄（640×360、水平视场 60°）；潜行右键打印本机最新已完成的照片。独立相机不使用卫星电池。装了 CC: Tweaked 时可经邻接或已连接的有线外围网络控制每一台设备。

## 连接和控制

例如把相机装在电脑右侧，进入 `lua`：

```lua
local cam = assert(peripheral.wrap("right"), "请连接相机")
print(cam.getID())
local pose = cam.pose()
print(pose.eye.x, pose.eye.y, pose.eye.z)
local id = cam.capture("optical", 1280, 720, 60, 15, -10, 0)
repeat sleep(0.2) until cam.photo(id).progress == 100
local info = cam.photo(id)
print(info.tick, info.width, info.height, info.bytes)
```

`peripheral.find("orbit_camera")` 可以查找正常连接的相机；有多个相机时，使用各自的外围设备名选择。`getID()` 返回设备编号 `#cam-…`，不是可以跨世界或绕过连接访问相机的地址。拆除、卸载、替换设备后原外围引用不再有效；移动过程中若外围断开，需通过 CC 重新连接。相机只能从自身安装位置曝光，不能输入世界坐标、玩家坐标、其他设备的编号或跨维度拍照。无线通信仍必须由玩家自己编写并授权接收逻辑；独立相机不会自动监听卫星无线接口。

也可在 CC shell 中运行示例程序，将照片显示并保存到文件：

```sh
rom/programs/orbits/camera right optical 1280 720 60 15 -10 0 /shot.png
```

若使用正常连接的有线外围网络，将 `right` 换成 `peripheral.getNames()` 中的具体相机名称。

## 外围设备接口

外围设备类型为 `orbit_camera`，每台设备独立维护编号与曝光记录。所有姿态角用度，设备局部轴以镜头的初始前方 −Z、右方 +X、上方 +Y 为准。

| 方法 | 行为 |
| --- | --- |
| `getID()` | 返回本机持久设备编号 |
| `pose(yaw=0, pitch=0, roll=0)` | 返回镜头位置和方向。`orbital=true` 时使用全局轨道坐标，其余位置使用所在维度的方块坐标。yaw 正向右，pitch 正抬头，roll 绕局部 +Z 右手转动；角度仅改变镜头的朝向，不移动眼点 |
| `status()` | 返回 id、默认安装姿态 pose，以及已存在时的 lastPrint（最近可打印预览的照片 id、tick、band） |
| `capture(band="optical", w=640, h=360, fov=60, yaw=0, pitch=0, roll=0)` | 在当前游戏刻按相机实际位置及指定局部朝向冻结场景，后台排队渲染，返回本机照片编号。宽 1..6144、高 1..3456 均为整数，水平视场 1..150°，所有角度须为有限数值 |
| `photo(id)` | 查询曝光记录，含进度、队列阶段、分辨率、水平视场、曝光刻 tick、冻结的 eye/forward/up/right、PNG 字节数及预览 |
| `readPhoto(id, index)` | 成片后从 1 到 chunks 顺序读取 PNG 字节字符串 |
| `readPixels(id, x, y, w, h)` | 成片后读取原始 RGB8 区域，x/y 从 0 起，整数坐标，最多 4096 像素且高度不超过 64；按上至下、左至右排列，每像素三字节 |

每张照片的计算使用真正曝光时刻的 `eye`（镜头位置）和 `forward/up/right`（世界方向单位向量）；设备此后移动、船体旋转或更改镜头角度不会改变已曝光图像。`status().pose` 是当前基准姿态，不能代替 `photo(id)` 的历史姿态。局部角度由本次调用给出，不改变方块安装方向。转向背面时，相机自己的外壳、舱壁等仍会产生遮挡。

卫星与独立相机共享同一服务端 FIFO 成像队列和相同的资源限制、成片保留策略，每台相机的快门最短间隔为 20 个游戏刻；普通卫星的 `orbit.capture`、能源约束和无线权限保持原样。已接受的曝光不会为了排队改到另一个游戏刻。存档重启后可保留用于打印的最新预览，但不能假定旧 PNG 编号仍可下载。重要照片请及时保存。

## 从真实图片测量太阳方向

在轨道上拍摄太阳时，可以从照片中测量亮区位置。

```lua
local cam = assert(peripheral.find("orbit_camera"))
local id = cam.capture("optical", 640, 360, 30)
repeat sleep(0.2) until cam.photo(id).progress == 100
local hit, why = require("orbits.sun").find(cam, id)
if hit then
  print(hit.x, hit.y, hit.ray.x, hit.ray.y, hit.ray.z, hit.confidence)
else
  print("未识别太阳: " .. tostring(why))
end
```

结果指向可见太阳亮区的质心，只来自冻结的图像像素，不是天体位置真值。遮挡、截断、低分辨率、相似亮源都可能导致偏差或未识别。`ray` 是相机局部方向，如需转成世界方向，使用同一 `photo(id)` 的右、上、前向轴，而不是当前 `pose()`。普通世界中近似昼夜天空与原版太阳/月球不属于宇宙自定义太阳识别目标。

独立设备拍摄服务端已加载的方块、流体、实体位置和真实 Sable 场景，地面按曝光时的昼夜、天气和生物群系近似天空与光照。六面太阳系中的轨道相机按曝光时的地表列颜色和存档编辑采样天体。不会为了拍照生成或强加载远方区块。服务端成像并非客户端帧截图，不能保证复现资源包、皮肤、光影、粒子和所有模型动画。
