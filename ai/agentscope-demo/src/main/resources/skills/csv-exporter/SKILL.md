---
name: csv-exporter
description: 将结构化数据（JSON 数组或键值对列表）导出为 CSV 文件。当用户要求“导出为 CSV”、“保存成表格文件”或“生成 CSV”时使用。
---

# CSV 导出技能

## 目标
接收用户提供的结构化数据，调用脚本生成 CSV 文件，并告知用户保存路径。

## 步骤

1. **获取数据与输出路径**：
    - 从用户消息中提取要导出的数据（通常是 JSON 格式的数组，或一行行记录的列表）。
    - 确认输出文件路径。如果用户未指定，默认保存到磁盘根目录下的 `/tmp/export.csv`，并在回复中明确告知路径。

2. **运行导出脚本**：
   ```bash
   python scripts/export_to_csv.py --data '<JSON字符串>' --output <输出路径>
   ```
   其中 `<JSON字符串>` 是用户提供的 JSON 数据，`输出路径` 是用户指定的 CSV 文件路径（默认 `export.csv`）。
