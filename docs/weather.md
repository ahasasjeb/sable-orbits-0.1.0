# 六面太阳系的天气

使用原版命令，例如 `/weather rain 60s`、`/weather thunder 60s`、`/weather clear 60s`。**一条命令设置六面太阳系共用的主世界天气时钟，不是只设置脚下的行星。** 每个位置只接受当地能够发生的现象。计时、存档、渐变、睡眠和 `/gamerule doWeatherCycle` 保持原版语义；冻结自然轮换并不禁止手动改天气。可用同一条命令让两位玩家分别在地球和木星观察不同结果。普通主世界、飞行课主世界、下界和末地的原版天气规则不变。飞行课独立太空维度里的缩微天体保留已有云图，不额外模拟可行走的地表天气。

| 位置 | rain / thunder | clear 的效果 |
| --- | --- | --- |
| 地球 | 露天地面按原版群系和本地海拔降水：温暖群系下水雨，寒冷群系下雪，无降水群系保持干燥。雷暴时可有云闪。 | 停止降水及雷暴；原有晴天天空仍可能有零散云。 |
| 金星 | 始终有厚云，不产生地面水雨、酸雨、雪或闪电。三种命令在当地表现相同。 | **不能放晴**，原有两层云和浓雾保留。 |
| 木星、土星、天王星、海王星 | 有持续存在的分层云带；thunder 可使活动云区短暂发亮，不使用沿世界 Y 轴垂直劈落的原版闪电实体。rain 不产生地面水滴。 | 停止额外的电活动，**云带不会消失**。 |
| 土卫六 | 潮湿时可见甲烷雨，不当作水，不使实体淋水、不凭空放置流体；不额外添加闪电。 | 停雨，原有橙色霾和云层保留。 |
| 轨道真空、月球、水星、火星和其余稀薄／无大气天体 | 无新增雨、雪或雷电。火星既有的尘霾表现不等于地球式天气。 | 不清除固有地貌或稀薄大气。 |

地球读的是已保存的六面群系，不是承载星球的虚空群系。海拔使用所在面的外法线，以参考球面为海平面；降水不是统一朝世界的负 Y 轴落下。水面、房顶和移到上方的船壳能挡住该列降水，检测只查看已加载几何，不因为一场雨生成新区块。

**这一版的边界：** 地球水雨接入有坐标的 `Level.isRainingAt(pos)`，雪、甲烷及巨行星云闪不冒充水雨。其他模组如果只问无坐标的 `Level.isRaining()`，读到的仍是主世界时钟，而非某个星球的雨。暂不在旋转面上铺原版水平雪层、冻结水面、给炼药锅集雨或生成可引火伤人的原版雷击。这些行为不能直接复用世界 +Y 的高度图，尤其在地球侧面、底面与飞船内部。云闪节奏、美术亮度和云层厚度均为玩法近似，不是行星气象预报。

**天文依据：** 金星有[硫酸云层](https://www.esa.int/articles/about-us/directorates/science/venus-express/new-details-on-venusian-clouds-revealed)，[云滴下降时会蒸发](https://www.nasa.gov/centers-and-facilities/glenn/cook-crush-choke-testing-components-before-launching-to-venus/)，[闪电证据仍有争议](https://doi.org/10.1029/2026JA035680)。[木星](https://science.nasa.gov/photojournal/nasas-juno-mission-captures-lightning-on-jupiter/)和[土星](https://science.nasa.gov/photojournal/first-lightning-flashes-on-saturn/)有直接拍摄的闪电；[天王星](https://doi.org/10.1038/323605a0)与[海王星](https://ntrs.nasa.gov/citations/19910002329)有航天器记录到的电磁信号，游戏里可见的云闪是对这些间接证据的近似。土卫六的[甲烷降雨和液态烃循环](https://science.nasa.gov/mission/cassini/grand-finale/why-cassini-mattered/)也不同于地球的水循环。
