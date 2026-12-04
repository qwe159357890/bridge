"""快递扫码数据存储层（多端同步，MySQL 权威实现，v0.3.021）。

定位：这是扫码数据的**唯一权威源（SSOT）**——同一 center-server 下所有设备
共享同一份会话/记录/上传状态，设备端本地只是缓存。

语义（与 expense_store 的关键差异）：
- **全局共享**：不按 ``device_id`` 隔离，主键就是全局 ``session_id`` / ``record_id``
  （UUID，设备端生成，跨设备唯一）。
- **幂等 upsert**：``ON DUPLICATE KEY UPDATE``，重复上传安全。
- **LWW 冲突仲裁**：``updated_at`` 最新者胜——``IF(VALUES(updated_at) > updated_at,
  ...)`` 整行判断，旧数据不覆盖新数据（解决 A/B 并发改同一条）。
- **墓碑软删**：删除 = 置 ``deleted=1``，不物理删。
- **全局版本号 rev**：每次 sync 批次整批赋同一个 ``rev = 当前 rev + 1``，
  设备端以 ``rev`` 为增量游标拉取（无时钟漂移问题）。

连接策略：与 ``expense_store`` 同款——**每操作独立连接**（contextmanager），
线程安全；启动时 MySQL 不可达不拖垮服务（首次使用报 503 由端点转译）；
库/表不存在自动创建。sync 批次在**单事务**内完成（rev 的读-改-写原子化）。

线程模型：同步阻塞实现，端点用 ``async def`` + ``run_in_executor`` 转线程池，
写库后回到事件循环广播（参考 data.py 的 report_sms 模式）。
"""

from __future__ import annotations

import logging
from contextlib import contextmanager
from typing import Any, Iterator, Optional

import pymysql

logger = logging.getLogger(__name__)


class ScanStore:
    """MySQL 扫码数据存储（库/表自动创建，惰性连接自动重连）。"""

    def __init__(self, host: str, port: int, user: str, password: str, database: str) -> None:
        self._host = host
        self._port = port
        self._user = user
        self._password = password
        self._database = database

    # ------------------------------------------------------------------
    # 连接与建库建表（与 expense_store 同款骨架）
    # ------------------------------------------------------------------

    def connect(self) -> None:
        """建库建表 + 初始化 rev（启动时调用一次）。运行期不持有连接。"""
        conn = self._new_connection()
        try:
            with conn.cursor() as cur:
                cur.execute(self._CREATE_SESSIONS_SQL)
                cur.execute(self._CREATE_RECORDS_SQL)
                cur.execute(self._CREATE_META_SQL)
                # 初始化单行 rev 元数据（幂等）
                cur.execute(
                    "INSERT IGNORE INTO scan_meta (id, rev) VALUES (1, 0)"
                )
            conn.commit()
        finally:
            conn.close()
        logger.info("扫码数据存储 schema 就绪：%s@%s:%s/%s", self._user, self._host, self._port, self._database)

    def _new_connection(self) -> pymysql.connections.Connection:
        """新建一条独立连接（建库前先不带库名连，再 select_db）。"""
        conn = pymysql.connect(
            host=self._host, port=self._port, user=self._user,
            password=self._password, charset="utf8mb4", connect_timeout=10,
        )
        with conn.cursor() as cur:
            cur.execute(
                f"CREATE DATABASE IF NOT EXISTS `{self._database}` "
                "DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
            )
        conn.select_db(self._database)
        return conn

    _CREATE_SESSIONS_SQL = """
    CREATE TABLE IF NOT EXISTS scan_sessions (
        id BIGINT AUTO_INCREMENT PRIMARY KEY,
        session_id VARCHAR(64) NOT NULL,
        name VARCHAR(128) NOT NULL DEFAULT '',
        date VARCHAR(16) NOT NULL DEFAULT '',
        created_at BIGINT NOT NULL DEFAULT 0,
        updated_at BIGINT NOT NULL DEFAULT 0,
        rev BIGINT NOT NULL DEFAULT 0,
        deleted TINYINT NOT NULL DEFAULT 0,
        UNIQUE KEY uk_session (session_id),
        INDEX idx_date (date),
        INDEX idx_rev (rev)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
    """

    _CREATE_RECORDS_SQL = """
    CREATE TABLE IF NOT EXISTS scan_records (
        id BIGINT AUTO_INCREMENT PRIMARY KEY,
        record_id VARCHAR(64) NOT NULL,
        session_id VARCHAR(64) NOT NULL,
        value VARCHAR(255) NOT NULL DEFAULT '',
        format VARCHAR(32) NOT NULL DEFAULT '',
        manual TINYINT NOT NULL DEFAULT 0,
        ts BIGINT NOT NULL DEFAULT 0,
        upload_state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
        result VARCHAR(16) NOT NULL DEFAULT '',
        receiver VARCHAR(128) NOT NULL DEFAULT '',
        town VARCHAR(255) NOT NULL DEFAULT '',
        source_device VARCHAR(64) NOT NULL DEFAULT '',
        updated_at BIGINT NOT NULL DEFAULT 0,
        rev BIGINT NOT NULL DEFAULT 0,
        deleted TINYINT NOT NULL DEFAULT 0,
        UNIQUE KEY uk_record (record_id),
        INDEX idx_session (session_id),
        INDEX idx_rev (rev)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
    """

    _CREATE_META_SQL = """
    CREATE TABLE IF NOT EXISTS scan_meta (
        id TINYINT PRIMARY KEY,
        rev BIGINT NOT NULL DEFAULT 0
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
    """

    @contextmanager
    def _connection(self) -> Iterator[pymysql.connections.Connection]:
        """每操作独立连接（线程安全），用完即关。"""
        conn = self._new_connection()
        try:
            yield conn
        finally:
            try:
                conn.close()
            except Exception:
                pass

    def close(self) -> None:
        """兼容旧签名：每操作独立连接，无需持有/关闭。"""

    # ------------------------------------------------------------------
    # 写入（幂等 upsert + LWW + 墓碑 + 整批 rev，单事务）
    # ------------------------------------------------------------------

    def sync_batch(self, sessions: list[dict], source_device: str = "") -> dict[str, Any]:
        """批量同步（设备端一次推送 N 个会话，每个内嵌 records）。

        ``sessions`` 每项：``session_id/name/date/created_at/updated_at/deleted``
        + ``records``（列表，每项 ``record_id/value/format/manual/ts/upload_state/
        result/receiver/town/updated_at/deleted``）。

        整批在单事务内：先 ``SELECT ... FOR UPDATE`` 锁 rev 行，取 ``next_rev``，
        所有行赋该 rev 后 upsert，最后回写 rev。返回 ``{"received", "rev"}``。
        """
        if not sessions:
            return {"received": 0, "rev": self.current_rev()}

        # 展平为写入行
        session_rows: list[tuple] = []
        record_rows: list[tuple] = []
        received = 0
        for s in sessions:
            session_rows.append((
                str(s.get("session_id", "")),
                str(s.get("name", "")),
                str(s.get("date", "")),
                int(s.get("created_at", 0)),
                int(s.get("updated_at", 0)),
                1 if s.get("deleted") else 0,
            ))
            received += 1
            for r in s.get("records", []) or []:
                record_rows.append((
                    str(r.get("record_id", "")),
                    str(s.get("session_id", "")),
                    str(r.get("value", "")),
                    str(r.get("format", "")),
                    1 if r.get("manual") else 0,
                    int(r.get("ts", 0)),
                    str(r.get("upload_state", "PENDING")),
                    str(r.get("result", "")),
                    str(r.get("receiver", "")),
                    str(r.get("town", "")),
                    source_device,
                    int(r.get("updated_at", 0)),
                    1 if r.get("deleted") else 0,
                ))
                received += 1

        with self._connection() as conn, conn.cursor() as cur:
            # 锁 rev 行取 next_rev（保证并发批次 rev 单调不重）
            cur.execute("SELECT rev FROM scan_meta WHERE id=1 FOR UPDATE")
            row = cur.fetchone()
            next_rev = (int(row[0]) if row else 0) + 1

            for s_row in session_rows:
                cur.execute(
                    "INSERT INTO scan_sessions "
                    "(session_id, name, date, created_at, updated_at, rev, deleted) "
                    "VALUES (%s, %s, %s, %s, %s, %s, %s) "
                    "ON DUPLICATE KEY UPDATE "
                    "name=IF(VALUES(updated_at) > updated_at, VALUES(name), name), "
                    "date=IF(VALUES(updated_at) > updated_at, VALUES(date), date), "
                    "created_at=IF(VALUES(updated_at) > updated_at, VALUES(created_at), created_at), "
                    "deleted=IF(VALUES(updated_at) > updated_at, VALUES(deleted), deleted), "
                    "updated_at=IF(VALUES(updated_at) > updated_at, VALUES(updated_at), updated_at), "
                    "rev=VALUES(rev)",
                    (s_row[0], s_row[1], s_row[2], s_row[3], s_row[4], next_rev, s_row[5]),
                )

            for r_row in record_rows:
                cur.execute(
                    "INSERT INTO scan_records "
                    "(record_id, session_id, value, format, manual, ts, upload_state, "
                    "result, receiver, town, source_device, updated_at, rev, deleted) "
                    "VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s) "
                    "ON DUPLICATE KEY UPDATE "
                    "session_id=IF(VALUES(updated_at) > updated_at, VALUES(session_id), session_id), "
                    "value=IF(VALUES(updated_at) > updated_at, VALUES(value), value), "
                    "format=IF(VALUES(updated_at) > updated_at, VALUES(format), format), "
                    "manual=IF(VALUES(updated_at) > updated_at, VALUES(manual), manual), "
                    "ts=IF(VALUES(updated_at) > updated_at, VALUES(ts), ts), "
                    "upload_state=IF(VALUES(updated_at) > updated_at, VALUES(upload_state), upload_state), "
                    "result=IF(VALUES(updated_at) > updated_at, VALUES(result), result), "
                    "receiver=IF(VALUES(updated_at) > updated_at, VALUES(receiver), receiver), "
                    "town=IF(VALUES(updated_at) > updated_at, VALUES(town), town), "
                    "deleted=IF(VALUES(updated_at) > updated_at, VALUES(deleted), deleted), "
                    "updated_at=IF(VALUES(updated_at) > updated_at, VALUES(updated_at), updated_at), "
                    "rev=VALUES(rev)",
                    (r_row[0], r_row[1], r_row[2], r_row[3], r_row[4], r_row[5],
                     r_row[6], r_row[7], r_row[8], r_row[9], r_row[10], r_row[11],
                     next_rev, r_row[12]),
                )

            cur.execute("UPDATE scan_meta SET rev=%s WHERE id=1", (next_rev,))
            conn.commit()

        logger.info(
            "扫码同步：device=%s received=%s rev=%s", source_device, received, next_rev,
        )
        return {"received": received, "rev": next_rev}

    # ------------------------------------------------------------------
    # 查询（设备端增量拉取 / 管理侧只读）
    # ------------------------------------------------------------------

    def current_rev(self) -> int:
        """当前全局 rev（供空批次返回 / 调试）。"""
        with self._connection() as conn, conn.cursor() as cur:
            cur.execute("SELECT rev FROM scan_meta WHERE id=1")
            row = cur.fetchone()
            return int(row[0]) if row else 0

    def snapshot(self, since_rev: int) -> dict[str, Any]:
        """增量快照：返回 ``rev > since_rev`` 的所有会话与记录 + 当前 rev。

        返回 ``{"rev", "sessions", "records"}``（平铺，设备端按 id 组装合并）。
        ``since_rev`` 传 0 或负数 = 全量。
        """
        with self._connection() as conn, conn.cursor(pymysql.cursors.DictCursor) as cur:
            cur.execute("SELECT rev FROM scan_meta WHERE id=1")
            row = cur.fetchone()
            current = int(row["rev"]) if row else 0

            cur.execute(
                "SELECT session_id, name, date, created_at, updated_at, rev, deleted "
                "FROM scan_sessions WHERE rev > %s",
                (since_rev,),
            )
            sessions = [
                {
                    "session_id": r["session_id"],
                    "name": r["name"],
                    "date": r["date"],
                    "created_at": int(r["created_at"]),
                    "updated_at": int(r["updated_at"]),
                    "deleted": bool(r["deleted"]),
                }
                for r in cur.fetchall()
            ]

            cur.execute(
                "SELECT record_id, session_id, value, format, manual, ts, upload_state, "
                "result, receiver, town, updated_at, rev, deleted "
                "FROM scan_records WHERE rev > %s",
                (since_rev,),
            )
            records = [
                {
                    "record_id": r["record_id"],
                    "session_id": r["session_id"],
                    "value": r["value"],
                    "format": r["format"],
                    "manual": bool(r["manual"]),
                    "ts": int(r["ts"]),
                    "upload_state": r["upload_state"],
                    "result": r["result"],
                    "receiver": r["receiver"],
                    "town": r["town"],
                    "updated_at": int(r["updated_at"]),
                    "deleted": bool(r["deleted"]),
                }
                for r in cur.fetchall()
            ]

        return {"rev": current, "sessions": sessions, "records": records}

    def list_sessions(self, limit: int = 500) -> list[dict[str, Any]]:
        """管理侧只读：全部会话（date 倒序，含墓碑）。"""
        with self._connection() as conn, conn.cursor(pymysql.cursors.DictCursor) as cur:
            cur.execute(
                "SELECT * FROM scan_sessions ORDER BY date DESC, id DESC LIMIT %s",
                (limit,),
            )
            return [self._session_row_to_dict(r) for r in cur.fetchall()]

    def list_records(self, session_id: str = "", limit: int = 2000) -> list[dict[str, Any]]:
        """管理侧只读：记录（可选按会话过滤）。"""
        with self._connection() as conn, conn.cursor(pymysql.cursors.DictCursor) as cur:
            if session_id:
                cur.execute(
                    "SELECT * FROM scan_records WHERE session_id = %s "
                    "ORDER BY ts DESC, id DESC LIMIT %s",
                    (session_id, limit),
                )
            else:
                cur.execute(
                    "SELECT * FROM scan_records ORDER BY ts DESC, id DESC LIMIT %s",
                    (limit,),
                )
            return [self._record_row_to_dict(r) for r in cur.fetchall()]

    @staticmethod
    def _session_row_to_dict(row: dict) -> dict[str, Any]:
        return {
            "id": int(row["id"]),
            "session_id": row["session_id"],
            "name": row["name"],
            "date": row["date"],
            "created_at": int(row["created_at"]),
            "updated_at": int(row["updated_at"]),
            "rev": int(row["rev"]),
            "deleted": bool(row["deleted"]),
        }

    @staticmethod
    def _record_row_to_dict(row: dict) -> dict[str, Any]:
        return {
            "id": int(row["id"]),
            "record_id": row["record_id"],
            "session_id": row["session_id"],
            "value": row["value"],
            "format": row["format"],
            "manual": bool(row["manual"]),
            "ts": int(row["ts"]),
            "upload_state": row["upload_state"],
            "result": row["result"],
            "receiver": row["receiver"],
            "town": row["town"],
            "source_device": row["source_device"],
            "updated_at": int(row["updated_at"]),
            "rev": int(row["rev"]),
            "deleted": bool(row["deleted"]),
        }


def build_scan_store(mysql_cfg) -> ScanStore:
    """按配置组装存储实例（app/main.py 装配用）。"""
    return ScanStore(
        host=mysql_cfg.host,
        port=mysql_cfg.port,
        user=mysql_cfg.user,
        password=mysql_cfg.password,
        database=mysql_cfg.database,
    )
