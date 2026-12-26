"""收音机电台目录只读接口（客户端远程增量更新）。

- GET /api/radio/catalog/meta：返回当前目录 updatedAt / count / sha256 / size / url；
- GET /api/radio/catalog/stations.json：返回目录 JSON 原文（UTF-8）。

目录文件位于 server/data/radio/stations.json，由 tools/radio/build_radio_catalog.py
生成后同步；接口为公开只读，不包含任何写操作或敏感信息。
"""

from __future__ import annotations

import hashlib
import json
import logging
from pathlib import Path

from fastapi import APIRouter, HTTPException, status
from fastapi.responses import FileResponse, JSONResponse

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/radio/catalog", tags=["radio"])


def _catalog_path() -> Path:
    """解析服务端收音机目录文件路径（server/data/radio/stations.json）"""
    return Path(__file__).resolve().parents[3] / "data" / "radio" / "stations.json"


@router.get("/meta", status_code=status.HTTP_200_OK)
async def catalog_meta() -> JSONResponse:
    """返回最新电台目录元信息（版本、数量、sha256、大小、下载地址）"""
    path = _catalog_path()
    if not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, detail="服务端暂无电台目录")
    data = path.read_bytes()
    try:
        obj = json.loads(data.decode("utf-8"))
    except Exception:
        logger.warning("电台目录解析失败：%s", path)
        raise HTTPException(status.HTTP_500_INTERNAL_SERVER_ERROR, detail="电台目录格式错误")
    stations = obj.get("stations") if isinstance(obj, dict) else None
    count = len(stations) if isinstance(stations, list) else 0
    return JSONResponse(
        {
            "updatedAt": str(obj.get("updatedAt", "")) if isinstance(obj, dict) else "",
            "count": count,
            "sha256": hashlib.sha256(data).hexdigest(),
            "size": len(data),
            "url": "/api/radio/catalog/stations.json",
        }
    )


@router.get("/stations.json", status_code=status.HTTP_200_OK)
async def catalog_stations() -> FileResponse:
    """返回最新电台目录原文（JSON UTF-8）"""
    path = _catalog_path()
    if not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, detail="服务端暂无电台目录")
    return FileResponse(
        path=path,
        media_type="application/json; charset=utf-8",
        headers={"Cache-Control": "no-cache"},
    )
