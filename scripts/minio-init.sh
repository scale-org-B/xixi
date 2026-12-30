#!/bin/bash

# 等待 MinIO 服务启动
echo "等待 MinIO 服务启动..."
sleep 5

# 创建公开的 bucket（如果不存在）
mc alias set local http://localhost:9000 minioadmin minioadmin 2>/dev/null || true

# 创建公开访问的 bucket
mc mb local/manju-images --ignore-existing 2>/dev/null || true

# 设置 bucket policy 为公开读取
mc anonymous set download local/manju-images

# 创建其他 bucket
mc mb local/manju-agent --ignore-existing 2>/dev/null || true

echo "MinIO 初始化完成 - 所有 bucket 已设置为公开访问"
