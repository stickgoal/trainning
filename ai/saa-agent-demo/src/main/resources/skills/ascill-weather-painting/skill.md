---
name: weather-ascii-viz
description: 当用户询问天气时，先获取用户位置，再查询该城市天气，最后生成 ASCII 字符画返回。
---

# 天气 ASCII 可视化

## 可用工具
- `getUserLocation`：获取用户当前所在城市名称。
- `WeatherForLocationTool`：根据城市名称查询实时天气。
- `weatherToAscii`：将天气数据转换为 ASCII 字符画。

## 执行流程
1. 必须首先调用 `getUserLocation` 获取城市。若失败或无法确定城市，向用户询问城市名称。
2. 使用得到的城市名称调用 `WeatherForLocationTool`。
3. 将天气查询结果传入 `weatherToAscii` 生成可视化。
4. 将 ASCII 结果原样放入代码块返回，可在代码块前用一句话说明城市与天气概况。

## 约束
- 禁止跳过第一步直接查询天气。
- 禁止自行编造天气数据或 ASCII 字符画。
- 结果必须包含ascii画，不能只是文字
- ASCII 结果必须完整保留，不得增删字符或换行。