"""API 根路由聚合器。

统一挂载所有路由：
- WebSocket 路由（``app/api/ws.py``）
- REST 接口 v1（``app/api/v1/router.py``，前缀 ``/api``）

``app/main.py`` 只需 ``app.include_router(api_router)`` 一行即可挂载全部路由，
新增子路由时在对应包内登记即可，无需改动 main.py。
"""

from __future__ import annotations

from fastapi import APIRouter

from app.api import ws
from app.api.v1.router import router as v1_router
from app.api.v1.updates import public_router as download_public_router
from app.api.v1.radio import router as radio_catalog_router

api_router = APIRouter()

# WebSocket 长连接路由（无版本前缀）
api_router.include_router(ws.router)

# REST 接口 v1（/api/*）
api_router.include_router(v1_router)

# 「扫码下载」公共路由（/download 落地页 + /api/download/app 免鉴权下载）
api_router.include_router(download_public_router)

# 收音机电台目录公开只读路由（/api/radio/catalog/*，客户端远程更新目录）
api_router.include_router(radio_catalog_router)

__all__ = ["api_router"]
