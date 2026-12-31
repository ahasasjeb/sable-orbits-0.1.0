-- One passive fix, without changing the satellite's pointing or flight mode.
assert(orbit.isOnboard(), "请在星载电脑上运行")
local nav = require("orbits.starnav")
local id = orbit.capture("optical",512,320,90)
print("正在识别星场，照片 " .. id)
repeat sleep(.1) until orbit.photo(id).progress == 100
local fix, reason = nav.solve(orbit,id)
if not fix then
    print("未匹配到足够亮星，请让镜头朝向开阔星空")
    return
end
print(string.format("曝光刻 %d  匹配 %d 星", fix.tick, #fix.hr))
print(string.format("星位残差 %.2f 角秒", fix.rmsArcsec))
local function show(label,v)
    print(string.format("%s  %.5f  %.5f  %.5f", label,v.x,v.y,v.z))
end
show("前向",fix.forward)
show("上方",fix.up)
if reason == "no_sun" then
    print("缺少直射阳光，当前仅可定姿")
    return
end
print(string.format("日心距离 %.2f 格", fix.distance))
print("卫星质心全局坐标（轨道格）")
local p = fix.position
print(string.format("X %.2f  Y %.2f  Z %.2f", p.x,p.y,p.z))
