"""快递扫码同步 API（多端共享，v0.3.021）。

设备端（REST + 设备头鉴权）：
- ``POST /api/scan/sync``      批量上报会话+记录（幂等 upsert + LWW + 墓碑），
  落库后向所有在线设备广播 ``scan_changed``（复用 connection_manager.broadcast）。
- ``GET  /api/scan/snapshot``  增量拉取（``since`` = 本地 rev，返回 rev 之后的
  会话+记录 + 当前 rev），设备进入页面 / 收到广播后对齐本地。

管理侧（只读，供后台后续接入）：
- ``GET /api/scan/sessions`` / ``GET /api/scan/records``

同步端点用 ``async def``：阻塞的 MySQL 写经 ``run_in_executor`` 转线程池，
写库后回到事件循环广播（与 data.py 的 report_sms 同款，避免阻塞事件循环）。
"""

from __future__ import annotations

import asyncio
import logging
from typing import Optional

from fastapi import APIRouter, Depends, Header, HTTPException, Query, Request, status
from pydantic import BaseModel, Field

from app.api.v1.admin import require_admin
from app.schemas.ws import Envelope

logger = logging.getLogger(__name__)

router = APIRouter(tags=["scan"])


# ----------------------------------------------------------------------
# 请求 / 响应模型
# ----------------------------------------------------------------------

class ScanRecordIn(BaseModel):
    """一条扫码记录（session_id 由外层会话提供，不重复携带）。"""

    record_id: str = Field(min_length=1, max_length=64)
    value: str = ""
    format: str = ""
    manual: bool = False
    ts: int = 0
    upload_state: str = "PENDING"
    result: str = ""
    receiver: str = ""
    town: str = ""
    updated_at: int = 0
    deleted: bool = False


class ScanSessionIn(BaseModel):
    session_id: str = Field(min_length=1, max_length=64)
    name: str = ""
    date: str = ""
    created_at: int = 0
    updated_at: int = 0
    deleted: bool = False
    records: list[ScanRecordIn] = Field(default_factory=list)


class ScanSyncRequest(BaseModel):
    sessions: list[ScanSessionIn] = Field(default_factory=list)


class ScanSyncResponse(BaseModel):
    received: int
    rev: int


# ----------------------------------------------------------------------
# 依赖与工具
# ----------------------------------------------------------------------

def _check_device_auth(request: Request, device_id: str | None, token: str | None) -> str:
    """设备鉴权（auth.enabled 时生效），返回已认证的 device_id。"""
    settings = request.app.state.settings
    if not settings.auth.enabled:
        return device_id or ""
    registry = request.app.state.device_registry
    if not device_id or not token or not registry.authenticate(device_id, token):
        logger.warning("扫码同步鉴权失败：device=%s", device_id or "unknown")
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, detail="设备鉴权失败")
    return device_id


def _store_unavailable(e: Exception) -> HTTPException:
    logger.error("扫码数据存储不可用：%s", e)
    return HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, detail="扫码数据存储暂不可用，请稍后重试")


# ----------------------------------------------------------------------
# 设备端端点
# ----------------------------------------------------------------------

@router.post("/scan/sync", response_model=ScanSyncResponse)
async def sync_scan(
    body: ScanSyncRequest,
    request: Request,
    x_device_id: str | None = Header(default=None),
    x_device_token: str | None = Header(default=None),
) -> ScanSyncResponse:
    """设备批量上报扫码会话+记录（服务端权威，幂等 upsert + LWW + 墓碑）。

    落库后向所有在线设备广播 ``scan_changed{rev}``（含发起设备自身，
    设备端凭 rev 判断是否需拉取）。
    """
    device_id = _check_device_auth(request, x_device_id, x_device_token)
    store = request.app.state.scan_store
    sessions = [s.model_dump() for s in body.sessions]

    loop = asyncio.get_running_loop()
    try:
        result = await loop.run_in_executor(None, store.sync_batch, sessions, device_id)
    except Exception as e:
        raise _store_unavailable(e) from e

    if result.get("received", 0) > 0:
        try:
            manager = request.app.state.connection_manager
            await manager.broadcast(
                Envelope.make("message", {"event": "scan_changed", "rev": result["rev"]}).to_json()
            )
        except Exception:
            logger.exception("广播 scan_changed 失败（忽略）")

    return ScanSyncResponse(**result)


@router.get("/scan/snapshot")
async def get_scan_snapshot(
    request: Request,
    since: int = Query(default=0, description="本地已同步到的 rev，返回 rev > since 的增量"),
    x_device_id: str | None = Header(default=None),
    x_device_token: str | None = Header(default=None),
) -> dict:
    """设备端增量拉取：返回 rev > since 的会话+记录（平铺）+ 当前 rev。"""
    _check_device_auth(request, x_device_id, x_device_token)
    store = request.app.state.scan_store
    loop = asyncio.get_running_loop()
    try:
        return await loop.run_in_executor(None, store.snapshot, since)
    except Exception as e:
        raise _store_unavailable(e) from e


# ----------------------------------------------------------------------
# 管理侧只读（后台后续接入）
# ----------------------------------------------------------------------

@router.get("/scan/sessions", dependencies=[Depends(require_admin)])
async def list_scan_sessions(request: Request, limit: int = Query(default=500, ge=1, le=2000)) -> dict:
    """管理侧只读：全部会话。"""
    store = request.app.state.scan_store
    try:
        return {"total": len(store.list_sessions(limit)), "items": store.list_sessions(limit)}
    except Exception as e:
        raise _store_unavailable(e) from e


@router.get("/scan/records", dependencies=[Depends(require_admin)])
async def list_scan_records(
    request: Request,
    session_id: Optional[str] = Query(default=None),
    limit: int = Query(default=2000, ge=1, le=5000),
) -> dict:
    """管理侧只读：记录（可选按会话过滤）。"""
    store = request.app.state.scan_store
    try:
        items = store.list_records(session_id or "", limit)
        return {"total": len(items), "items": items}
    except Exception as e:
        raise _store_unavailable(e) from e
