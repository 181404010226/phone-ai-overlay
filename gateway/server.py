"""Universal + Golden Spatula S19 Antigravity Neon LAN Gateway (v4.0 — Zero-Timeout Async Jobs).

Key Upgrades in v4.0 (paired with Android APK v1.4.2):
1. ZERO HTTP TIMEOUT EVER:
   - `POST /api/jobs` returns `job_id` in <100ms; client polls `GET /api/jobs/<id>` every 1.5s!
   - Live step/progress streaming parsed directly from `agy --output-format stream-json`.
   - Unlimited execution duration (`timeout_s=None`) so long coding/research/deep tasks NEVER time out!
   - `POST /api/jobs/<id>/cancel` lets the user cleanly stop any running job at any time.
2. DUAL-SCENE SMART ROUTING (TFT S19 + General Assistant):
   - Auto-detects `scene = "tft"` vs `scene = "general"` (non-TFT / coding / long tasks / daily Q&A).
   - Zero 180-char truncation! Full Markdown replies up to 8,000 chars for general/long requests.
3. CUSTOM DYNAMIC PIECE & SYNERGY PLAN (User v1.4.2 Spec):
   - Replaces rigid 20-template comp walls with dynamic per-board recommendations:
     `synergies` (发展羁绊方向), `core_roles` (主C / 主坦 + 核心装),
     `add_units` (补抓棋子), `swap_out` (低费替换建议), and optional `augment` (海克斯3选1).
"""

from __future__ import annotations

import argparse
import base64
import json
import mimetypes
import os
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
import uuid
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Callable
from urllib.parse import parse_qs, unquote, urlparse

from s19_comp_db import S19_COMP_DB, build_universal_system_prompt
from s19_knowledge import CHAMPS_4COST, ITEM_CATALOG

BASE_DIR = Path(__file__).resolve().parent
SHOTS_DIR = BASE_DIR / "shots"
ASSETS_DIR = BASE_DIR / "assets"
LOGS_DIR = BASE_DIR / "logs"

DEFAULT_MODEL = os.environ.get("AI_OVERLAY_MODEL", "gemini-4-neon-medium")
HIGH_MODEL = os.environ.get("AI_OVERLAY_HIGH_MODEL", "gemini-4-neon-xhigh")
DEFAULT_PORT = int(os.environ.get("AI_OVERLAY_PORT", "18765"))
APK_LATEST_PATH = BASE_DIR / "PhoneAIOverlay-latest.apk"
APK_VERSION_PATH = BASE_DIR / "apk_version.json"

COMP_BY_ID = {c["id"]: c for c in S19_COMP_DB}
SYSTEM_PROMPT = build_universal_system_prompt()

# Build canonical champion cost/locked lookup from S19_COMP_DB + CHAMPS_4COST
UNIT_META: dict[str, dict[str, Any]] = {}
for _c in S19_COMP_DB:
    for _u in _c["units"]:
        _nm = _u["name"]
        if _nm not in UNIT_META:
            UNIT_META[_nm] = {"cost": int(_u["cost"]), "locked": bool(_u.get("locked"))}
for _nm, _info in CHAMPS_4COST.items():
    UNIT_META[_nm] = {"cost": 4, "locked": bool(_info.get("locked"))}


def log_line(msg: str) -> None:
    ts = datetime.now().strftime("%H:%M:%S")
    line = f"[{ts}] {msg}\n"
    try:
        sys.stdout.write(line)
        sys.stdout.flush()
    except Exception:
        pass
    try:
        LOGS_DIR.mkdir(parents=True, exist_ok=True)
        with (LOGS_DIR / "gateway_live.log").open("a", encoding="utf-8") as f:
            f.write(line)
    except Exception:
        pass


def find_agy_bin() -> str | None:
    env_bin = os.environ.get("AGY_BIN", "").strip()
    if env_bin and Path(env_bin).is_file():
        return env_bin
    for c in (
        Path(os.environ.get("LOCALAPPDATA", "")) / "agy" / "bin" / "agy.exe",
        Path.home() / ".local" / "bin" / "agy.exe",
        Path.home() / ".agy" / "bin" / "agy.exe",
    ):
        if c.is_file():
            return str(c)
    return shutil.which("agy")


def detect_lan_ip() -> str:
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        try:
            return socket.gethostbyname(socket.gethostname())
        except Exception:
            return "127.0.0.1"


def agy_env() -> dict[str, str]:
    env = os.environ.copy()
    env["PYTHONIOENCODING"] = "utf-8"
    proxy_url = os.environ.get("AGY_PROXY_URL", "").strip()
    if proxy_url:
        env["HTTP_PROXY"] = proxy_url
        env["HTTPS_PROXY"] = proxy_url
        env["http_proxy"] = proxy_url
        env["https_proxy"] = proxy_url
    env.setdefault("NO_PROXY", "localhost,127.0.0.1,::1")
    return env


def check_agy_auth(agy_bin: str | None) -> tuple[bool, str]:
    if not agy_bin:
        return False, "agy binary not found"
    try:
        proc = subprocess.run(
            [agy_bin, "login", "--status"],
            env=agy_env(), capture_output=True, text=True,
            encoding="utf-8", errors="replace", timeout=15,
        )
        msg = (proc.stdout or proc.stderr or "").strip()
        return proc.returncode == 0, msg or ("authenticated" if proc.returncode == 0 else f"exit={proc.returncode}")
    except Exception as exc:
        return False, str(exc)


def resolve_agy_model(raw_model: str) -> str:
    m = (raw_model or "").strip().lower()
    if "xhigh" in m or "high" in m or "reasoner" in m or m == "deep":
        return HIGH_MODEL
    return DEFAULT_MODEL


def extract_json_object(raw_text: str) -> dict[str, Any]:
    text = (raw_text or "").strip()
    if not text:
        raise ValueError("empty Antigravity response")
    try:
        obj = json.loads(text)
        if isinstance(obj, dict):
            return obj
    except Exception:
        pass
    m = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", text, flags=re.S)
    if m:
        try:
            obj = json.loads(m.group(1))
            if isinstance(obj, dict):
                return obj
        except Exception:
            pass
    first = text.find("{")
    last = text.rfind("}")
    if first != -1 and last > first:
        try:
            obj = json.loads(text[first : last + 1])
            if isinstance(obj, dict):
                return obj
        except Exception:
            pass
    # Graceful full-text fallback for general / long Markdown responses (NO 160-char truncation!)
    return {
        "scene": "general",
        "understood": "AI 助手回复",
        "reply": text[:8000],
        "augment": None,
        "plan": None,
    }


def _clean_unit_name(name: str) -> str:
    nm = str(name or "").strip()
    if nm == "烈娜塔":
        nm = "烈娜塔·戈拉斯克"
    return nm


def _norm_unit_obj(u: Any, default_cost: int = 3) -> dict[str, Any] | None:
    if isinstance(u, str):
        nm = _clean_unit_name(u)
        if not nm:
            return None
        meta = UNIT_META.get(nm, {})
        return {
            "name": nm,
            "cost": int(meta.get("cost", default_cost)),
            "locked": bool(meta.get("locked", False)),
            "tag": "",
        }
    if not isinstance(u, dict):
        return None
    nm = _clean_unit_name(u.get("name") or "")
    if not nm:
        return None
    meta = UNIT_META.get(nm, {})
    try:
        cost = int(u.get("cost") or meta.get("cost", default_cost))
    except Exception:
        cost = int(meta.get("cost", default_cost))
    return {
        "name": nm,
        "cost": max(1, min(5, cost)),
        "locked": bool(u.get("locked")) or bool(meta.get("locked", False)),
        "tag": str(u.get("tag") or u.get("role") or "").strip()[:10],
    }


def _norm_items(raw_items: Any, limit: int = 3) -> list[dict[str, str]]:
    out: list[dict[str, str]] = []
    if not isinstance(raw_items, list):
        return out
    for it in raw_items[:limit]:
        if isinstance(it, dict):
            it_id = str(it.get("id") or "").strip().lower()
            it_nm = str(it.get("name") or ITEM_CATALOG.get(it_id, it_id)).strip()
        else:
            it_id = str(it).strip().lower()
            it_nm = ITEM_CATALOG.get(it_id, it_id)
        if it_id in ITEM_CATALOG:
            out.append({"id": it_id, "name": it_nm.split("(")[0][:4]})
    return out


def normalize_advice(raw: dict[str, Any], fallback_heard: str = "") -> dict[str, Any]:
    raw_scene = str(raw.get("scene") or "").strip().lower()
    raw_aug = raw.get("augment")
    raw_plan = raw.get("plan")
    raw_comps = raw.get("comps")

    has_tft_struct = bool(
        (isinstance(raw_aug, dict) and str(raw_aug.get("pick_name") or "").strip())
        or (isinstance(raw_plan, dict) and any(raw_plan.get(k) for k in ("synergies", "core_roles", "add_units", "swap_out", "direction")))
        or (isinstance(raw_comps, list) and len(raw_comps) > 0)
    )
    if raw_scene in ("general", "chat", "task", "other") and not has_tft_struct:
        scene = "general"
    elif raw_scene == "tft" or has_tft_struct:
        scene = "tft"
    else:
        scene = "general"

    understood = str(raw.get("understood") or fallback_heard or ("AI 回复" if scene == "general" else "一起看这把")).strip()[:40]
    reply = str(raw.get("reply") or "").strip()
    if scene == "general":
        reply = reply[:8000]
    else:
        reply = reply[:600]

    aug_out = None
    if scene == "tft" and isinstance(raw_aug, dict) and str(raw_aug.get("pick_name") or "").strip():
        try:
            pidx = max(1, min(3, int(raw_aug.get("pick_index") or 1)))
        except Exception:
            pidx = 1
        aug_out = {
            "pick_index": pidx,
            "pick_name": str(raw_aug.get("pick_name")).strip()[:24],
            "reason": str(raw_aug.get("reason") or "").strip()[:60],
        }

    plan_out = None
    if scene == "tft" and isinstance(raw_plan, dict):
        direction = str(raw_plan.get("direction") or "").strip()[:30]
        synergies = [str(s).strip()[:12] for s in (raw_plan.get("synergies") or []) if str(s).strip()][:5]

        core_roles = []
        for cr in (raw_plan.get("core_roles") or [])[:3]:
            if not isinstance(cr, dict):
                continue
            u = _norm_unit_obj(cr, default_cost=4)
            if not u:
                continue
            role = str(cr.get("role") or "核心").strip()[:6]
            core_roles.append({
                "role": role,
                "name": u["name"],
                "cost": u["cost"],
                "locked": u["locked"],
                "items": _norm_items(cr.get("items") or cr.get("core_items") or [], limit=3),
                "note": str(cr.get("note") or "").strip()[:24],
            })

        add_units = []
        seen_add: set[str] = set()
        for au in (raw_plan.get("add_units") or [])[:6]:
            u = _norm_unit_obj(au, default_cost=3)
            if u and u["name"] not in seen_add:
                seen_add.add(u["name"])
                add_units.append(u)

        swap_out = []
        for sw in (raw_plan.get("swap_out") or [])[:4]:
            if not isinstance(sw, dict):
                continue
            drop_nm = _clean_unit_name(sw.get("drop") or sw.get("from") or "")
            to_nm = _clean_unit_name(sw.get("to") or sw.get("replace_with") or "")
            if not drop_nm and not to_nm:
                continue
            d_meta = UNIT_META.get(drop_nm, {})
            t_meta = UNIT_META.get(to_nm, {})
            try:
                drop_cost = max(1, min(5, int(sw.get("drop_cost") or d_meta.get("cost", 1))))
            except Exception:
                drop_cost = int(d_meta.get("cost", 1))
            try:
                to_cost = max(1, min(5, int(sw.get("to_cost") or t_meta.get("cost", 4)))) if to_nm else 0
            except Exception:
                to_cost = int(t_meta.get("cost", 4)) if to_nm else 0
            swap_out.append({
                "drop": drop_nm,
                "drop_cost": drop_cost,
                "to": to_nm,
                "to_cost": to_cost,
                "to_locked": bool(sw.get("to_locked")) or bool(t_meta.get("locked", False)),
                "reason": str(sw.get("reason") or "").strip()[:28],
            })

        unlock_tip = str(raw_plan.get("unlock_tip") or "").strip()[:48]
        if direction or synergies or core_roles or add_units or swap_out or unlock_tip:
            plan_out = {
                "direction": direction,
                "synergies": synergies,
                "core_roles": core_roles,
                "add_units": add_units,
                "swap_out": swap_out,
                "unlock_tip": unlock_tip,
            }

    if not reply:
        reply = "按住金球随时跟我聊（金铲铲或任何长需求都能直接发）！"

    # Native fallback compatibility fields (used only if WebView isn't ready)
    fallback_units = []
    fallback_items = []
    if plan_out:
        for cr in plan_out["core_roles"]:
            fallback_units.append({"name": cr["name"], "cost": cr["cost"], "locked": cr["locked"], "role": cr["role"]})
            for it in cr["items"]:
                if len(fallback_items) < 4:
                    fallback_items.append({"id": it["id"], "name": it["name"], "tag": cr["role"]})
        for au in plan_out["add_units"]:
            fallback_units.append({"name": au["name"], "cost": au["cost"], "locked": au["locked"], "role": au["tag"] or "补强"})

    return {
        "scene": scene,
        "mode": "general" if scene == "general" else ("augment" if aug_out else "buddy"),
        "stage": "通用" if scene == "general" else ("海克斯" if aug_out else "S19"),
        "stage_tier": 4,
        "stage_label": "全能助手" if scene == "general" else "自定义棋子搭子",
        "user_heard": understood,
        "reply": reply,
        "augment": aug_out,
        "plan": plan_out,
        "augment_pick": f"第{aug_out['pick_index']}个 · {aug_out['pick_name']}" if aug_out else "",
        "augment_rank": [f"选第{aug_out['pick_index']}个 {aug_out['pick_name']}（{aug_out['reason']}）"] if aug_out else [],
        "route": (plan_out["direction"] if plan_out and plan_out["direction"] else (" · ".join(plan_out["synergies"]) if plan_out else ("AI 助手" if scene == "general" else "边聊边看"))),
        "headline": reply,
        "economy_tip": "",
        "slam_items": fallback_items,
        "recommend_units": fallback_units[:7],
        "final_comp": [],
        "warning": (plan_out["unlock_tip"] if plan_out else ""),
        "comps": [],
    }


def mock_advice() -> dict[str, Any]:
    return normalize_advice({
        "scene": "tft",
        "understood": "自定义棋子预览 · 4主唱3海之歌",
        "reply": "你这把羊刀起手、俄洛伊又胡，没必要死套整套模板——主线往 4主唱 + 3海之歌 发展，艾希当主C、俄洛伊当主坦，上8后把前期 1 费打工卡换成希瓦娜和烬就行！",
        "augment": None,
        "plan": {
            "direction": "4主唱 · 3海之歌 攻速物理体系",
            "synergies": ["4主唱", "3海之歌", "2护卫"],
            "core_roles": [
                {"role": "主C", "name": "艾希", "cost": 2, "locked": True, "items": ["guinsoo", "ie", "lw"], "note": "羊刀无尽轻语拉满"},
                {"role": "主坦", "name": "俄洛伊", "cost": 2, "locked": False, "items": ["warmogs", "gargoyle"], "note": "带2件装顺便解锁艾希"},
            ],
            "add_units": [
                {"name": "萨勒芬妮", "cost": 2, "locked": False, "tag": "凑主唱"},
                {"name": "雷克顿", "cost": 3, "locked": False, "tag": "补前排"},
                {"name": "烬", "cost": 4, "locked": False, "tag": "副C"},
            ],
            "swap_out": [
                {"drop": "奥拉夫", "drop_cost": 1, "to": "希瓦娜", "to_cost": 4, "reason": "8级换高质量4费前排"},
                {"drop": "凯南", "drop_cost": 1, "to": "巴德", "to_cost": 3, "reason": "补功能与辅助羁绊"},
            ],
            "unlock_tip": "给1个海之歌弈子装2件装备即可解锁艾希",
        },
    })


class PersistentAgySession:
    def __init__(self, agy_bin: str, model: str, workdir: Path | None = None, full_permissions: bool = False):
        self.agy_bin = agy_bin
        self.model = model
        self.workdir = workdir or BASE_DIR.parent
        self.full_permissions = full_permissions
        self.lock = threading.Lock()
        self.proc: subprocess.Popen[str] | None = None
        self.game_id = uuid.uuid4().hex[:8]
        self.conversation_id = ""
        self.turn_count = 0
        self.primed = False

    def _kill_proc(self) -> None:
        proc = self.proc
        self.proc = None
        self.conversation_id = ""
        self.primed = False
        if proc is not None:
            try:
                if proc.stdin:
                    proc.stdin.close()
            except Exception:
                pass
            try:
                proc.terminate()
                proc.wait(timeout=3)
            except Exception:
                try:
                    proc.kill()
                except Exception:
                    pass

    def force_abort_current(self) -> None:
        """Immediately kill active agy process (for user cancel/new_game without deadlocking)."""
        self._kill_proc()

    def reset_game(self) -> dict[str, Any]:
        self._kill_proc()
        with self.lock:
            self._kill_proc()
            self.game_id = uuid.uuid4().hex[:8]
            self.turn_count = 0
            return {"ok": True, "game_id": self.game_id, "engine": "agy", "model": self.model}

    def _ensure_started(self) -> None:
        if self.proc is not None and self.proc.poll() is None:
            return
        self._kill_proc()
        SHOTS_DIR.mkdir(parents=True, exist_ok=True)
        cmd = [
            self.agy_bin,
            "--input-format", "stream-json",
            "--output-format", "stream-json",
            "--model", self.model,
            "--print-timeout", "0",
        ]
        if self.full_permissions:
            cmd.extend(["--mode", "auto", "--dangerously-skip-permissions"])
        self.proc = subprocess.Popen(
            cmd, cwd=str(self.workdir), env=agy_env(),
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            text=True, encoding="utf-8", errors="replace", bufsize=1,
        )
        self.primed = False

    def _send_turn(
        self,
        prompt: str,
        timeout_s: float | None = None,
        progress_cb: Callable[[str, int], None] | None = None,
        cancel_event: threading.Event | None = None,
    ) -> dict[str, Any]:
        self._ensure_started()
        proc = self.proc
        assert proc is not None and proc.stdin is not None and proc.stdout is not None
        try:
            proc.stdin.write(json.dumps({"event": "user", "message": {"content": prompt}}, ensure_ascii=False) + "\n")
            proc.stdin.flush()
        except (BrokenPipeError, OSError) as exc:
            self._kill_proc()
            raise BrokenPipeError(f"agy pipe closed: {exc}") from exc

        result_box: dict[str, Any] = {}
        err_box: list[str] = []
        tool_counter = [0]

        def notify(msg: str) -> None:
            if progress_cb:
                try:
                    progress_cb(msg, tool_counter[0])
                except Exception:
                    pass

        def reader() -> None:
            try:
                assert proc.stdout is not None
                for line in proc.stdout:
                    line = line.strip()
                    if not line:
                        continue
                    try:
                        evt = json.loads(line)
                    except Exception:
                        continue
                    et = str(evt.get("event") or evt.get("type") or "").lower()
                    if et == "init":
                        self.conversation_id = evt.get("conversation_id", self.conversation_id)
                        notify("会话已连接，正在读取输入...")
                    elif et == "result":
                        result_box["result"] = evt.get("result") or {}
                        return
                    elif "tool" in et or evt.get("tool_name") or evt.get("tool"):
                        tool_counter[0] += 1
                        tname = str(evt.get("tool_name") or evt.get("name") or evt.get("tool") or "").lower()
                        if "read" in tname:
                            notify(f"正在读取截图/语音/文件 (第{tool_counter[0]}步)...")
                        elif "edit" in tname or "write" in tname:
                            notify(f"正在修改代码/文件 (第{tool_counter[0]}步)...")
                        elif "run" in tname or "command" in tname:
                            notify(f"正在执行命令构建/验证 (第{tool_counter[0]}步)...")
                        else:
                            notify(f"正在调用工具执行任务 (第{tool_counter[0]}步)...")
                    elif "think" in et or "reason" in et:
                        notify("正在深度思考与推理中...")
                    elif "message" in et or "assistant" in et or "delta" in et:
                        notify("正在组织回复内容...")
            except Exception as exc:
                err_box.append(str(exc))

        t = threading.Thread(target=reader, daemon=True)
        t.start()
        t_start = time.monotonic()
        while t.is_alive():
            if cancel_event is not None and cancel_event.is_set():
                self._kill_proc()
                raise RuntimeError("用户已取消当前任务")
            if timeout_s is not None and (time.monotonic() - t_start) > timeout_s:
                self._kill_proc()
                raise RuntimeError(f"任务超时（>{int(timeout_s)}s）")
            t.join(timeout=0.25)

        if err_box or "result" not in result_box:
            err_tail = ""
            try:
                if proc.stderr and proc.poll() is not None:
                    err_tail = proc.stderr.read()[:240].strip()
            except Exception:
                pass
            self._kill_proc()
            if cancel_event is not None and cancel_event.is_set():
                raise RuntimeError("用户已取消当前任务")
            detail = err_box[0] if err_box else (err_tail or "pipe_closed_or_exit")
            raise RuntimeError(f"Neon 执行中断: {detail}")

        res = result_box["result"]
        if res.get("status") != "SUCCESS":
            self._kill_proc()
            raise RuntimeError(f"Neon 返回异常: {res.get('error') or res.get('status')}")
        return res

    def analyze(
        self,
        shot_path: Path | None,
        audio_path: Path | None = None,
        text_in: str = "",
        model: str | None = None,
        timeout_s: float | None = None,
        progress_cb: Callable[[str, int], None] | None = None,
        cancel_event: threading.Event | None = None,
    ) -> dict[str, Any]:
        with self.lock:
            t0 = time.perf_counter()
            target_model = resolve_agy_model(model or self.model)
            if target_model != self.model:
                self.model = target_model
                self._kill_proc()
            self.turn_count += 1

            instr_parts = [f"【第{self.turn_count}轮请求】"]
            if shot_path is not None and audio_path is not None:
                instr_parts.append(
                    f"请并行调用 read_file 读取屏幕截图 `{shot_path}` 和用户原声语音 `{audio_path}`，"
                    "先自动判断这是金铲铲 S19 对局（scene=tft）还是通用/开发/长需求（scene=general），再给出高质量响应！"
                )
            elif shot_path is not None:
                instr_parts.append(
                    f"请调用 read_file 读取屏幕截图 `{shot_path}`，自动判断 scene=tft 或 scene=general 并回复。"
                )
            elif audio_path is not None:
                instr_parts.append(
                    f"请调用 read_file 直接听取用户原声语音 `{audio_path}`，自动判断 scene=tft 或 scene=general 并回复。"
                )

            if text_in:
                instr_parts.append(f"【用户文字补充】{text_in}")

            instr_parts.append(
                "请优先返回规范 JSON（scene / understood / reply / augment / plan）；"
                "若为金铲铲对局，用 plan 给出自定义羁绊方向、主C/主坦+核心装、补抓棋子和低费替换建议，不要套用死板整阵模板！"
            )
            turn_prompt = "\n".join(instr_parts)

            if progress_cb:
                progress_cb("正在读取语音与屏幕画面...", 0)

            last_exc: Exception | None = None
            res: dict[str, Any] | None = None
            for attempt in range(2):
                if cancel_event is not None and cancel_event.is_set():
                    raise RuntimeError("用户已取消当前任务")
                full_prompt = (SYSTEM_PROMPT + "\n\n" + turn_prompt) if not self.primed else turn_prompt
                try:
                    res = self._send_turn(
                        full_prompt,
                        timeout_s=timeout_s,
                        progress_cb=progress_cb,
                        cancel_event=cancel_event,
                    )
                    break
                except (BrokenPipeError, OSError, RuntimeError) as exc:
                    last_exc = exc
                    if cancel_event is not None and cancel_event.is_set():
                        raise
                    self._kill_proc()
                    low = str(exc).lower()
                    if attempt == 0 and ("pipe" in low or "exit" in low or isinstance(exc, (BrokenPipeError, OSError))):
                        if progress_cb:
                            progress_cb("会话自动重连中，正在重试...", 0)
                        continue
                    raise
            assert res is not None, str(last_exc)
            self.primed = True
            parsed = extract_json_object(res.get("response", ""))
            advice = normalize_advice(parsed, text_in or ("语音提问" if audio_path else "看图分析"))
            llm_ms = int((time.perf_counter() - t0) * 1000)
            return {
                "ok": True,
                "engine": "agy",
                "model": self.model,
                "game_id": self.game_id,
                "turn": self.turn_count,
                "llm_ms": llm_ms,
                "latency_ms": llm_ms,
                "has_audio": audio_path is not None,
                "advice": advice,
            }


class JobManager:
    """Thread-safe async job store so mobile clients NEVER hit HTTP read timeouts."""

    def __init__(self) -> None:
        self.lock = threading.Lock()
        self.jobs: dict[str, dict[str, Any]] = {}
        self.cancel_events: dict[str, threading.Event] = {}
        self.latest_job_id: str = ""

    def submit(
        self,
        session: PersistentAgySession,
        shot_path: Path | None,
        audio_path: Path | None,
        text_in: str,
        model: str | None,
    ) -> dict[str, Any]:
        job_id = f"j_{datetime.now().strftime('%H%M%S')}_{uuid.uuid4().hex[:6]}"
        target_model = resolve_agy_model(model or session.model)
        cancel_ev = threading.Event()
        now = time.time()
        rec: dict[str, Any] = {
            "job_id": job_id,
            "status": "running",
            "model": target_model,
            "has_audio": audio_path is not None,
            "has_image": shot_path is not None,
            "created_at": now,
            "updated_at": now,
            "stage_msg": "已收到请求，正在读取语音和画面...",
            "tool_count": 0,
            "result": None,
            "error": "",
        }
        with self.lock:
            # Keep last 40 jobs in memory
            if len(self.jobs) > 40:
                oldest = sorted(self.jobs.keys(), key=lambda k: self.jobs[k]["created_at"])[:-30]
                for k in oldest:
                    self.jobs.pop(k, None)
                    self.cancel_events.pop(k, None)
            self.jobs[job_id] = rec
            self.cancel_events[job_id] = cancel_ev
            self.latest_job_id = job_id

        def progress_cb(msg: str, tool_cnt: int) -> None:
            with self.lock:
                j = self.jobs.get(job_id)
                if j and j["status"] == "running":
                    j["stage_msg"] = msg
                    j["tool_count"] = tool_cnt
                    j["updated_at"] = time.time()

        def worker() -> None:
            log_line(f"JOB START {job_id} model={target_model} img={bool(shot_path)} audio={bool(audio_path)} text={text_in[:40]!r}")
            try:
                res = session.analyze(
                    shot_path=shot_path,
                    audio_path=audio_path,
                    text_in=text_in,
                    model=target_model,
                    timeout_s=None,  # ZERO artificial timeout for long tasks!
                    progress_cb=progress_cb,
                    cancel_event=cancel_ev,
                )
                with self.lock:
                    j = self.jobs.get(job_id)
                    if j:
                        j["status"] = "cancelled" if cancel_ev.is_set() else "done"
                        j["result"] = res
                        j["stage_msg"] = "完成"
                        j["updated_at"] = time.time()
                log_line(f"JOB DONE {job_id} scene={res['advice'].get('scene')} {res['llm_ms']}ms")
            except Exception as exc:
                with self.lock:
                    j = self.jobs.get(job_id)
                    if j:
                        j["status"] = "cancelled" if cancel_ev.is_set() else "error"
                        j["error"] = str(exc)
                        j["stage_msg"] = "已取消" if cancel_ev.is_set() else "执行异常"
                        j["updated_at"] = time.time()
                log_line(f"JOB ERR {job_id}: {exc}")

        threading.Thread(target=worker, daemon=True).start()
        return self.get_public(job_id) or {"ok": True, "job_id": job_id, "status": "running", "model": target_model}

    def get_public(self, job_id: str) -> dict[str, Any] | None:
        with self.lock:
            if job_id == "latest":
                job_id = self.latest_job_id
            j = self.jobs.get(job_id)
            if not j:
                return None
            elapsed = round(max(0.0, (time.time() if j["status"] == "running" else j["updated_at"]) - j["created_at"]), 1)
            out = {
                "ok": True,
                "job_id": j["job_id"],
                "status": j["status"],
                "model": j["model"],
                "has_audio": j["has_audio"],
                "elapsed_s": elapsed,
                "stage_msg": j["stage_msg"],
                "tool_count": j["tool_count"],
                "error": j["error"],
            }
            if j["status"] == "done" and j["result"] is not None:
                out["result"] = j["result"]
            return out

    def cancel(self, job_id: str, session: PersistentAgySession | None) -> dict[str, Any]:
        with self.lock:
            if job_id == "latest":
                job_id = self.latest_job_id
            ev = self.cancel_events.get(job_id)
            j = self.jobs.get(job_id)
            if ev:
                ev.set()
            if j and j["status"] == "running":
                j["status"] = "cancelled"
                j["stage_msg"] = "已停止"
                j["updated_at"] = time.time()
        if session is not None:
            session.force_abort_current()
        return {"ok": True, "job_id": job_id, "status": "cancelled"}

    def cancel_all(self, session: PersistentAgySession | None) -> None:
        with self.lock:
            for jid, ev in self.cancel_events.items():
                ev.set()
                j = self.jobs.get(jid)
                if j and j["status"] == "running":
                    j["status"] = "cancelled"
                    j["stage_msg"] = "已重置"
                    j["updated_at"] = time.time()
        if session is not None:
            session.force_abort_current()


INDEX_HTML = """<!doctype html>
<html lang="zh-CN">
<head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Antigravity Neon · S19 / 通用无超时助手网关 v4.0</title>
<style>
body{font-family:system-ui,sans-serif;background:#0D1020;color:#F4F7FF;margin:0;padding:18px}
.card{background:#171C33;border:1px solid #C77DFF;border-radius:14px;padding:16px;max-width:780px;margin:0 auto 14px}
h1{color:#F5C451;font-size:19px;margin:0 0 8px}
input[type=text]{width:100%;padding:10px;border-radius:8px;border:1px solid #3D4B7A;background:#0D1020;color:#F4F7FF;margin:8px 0}
button{background:#F5C451;color:#0D1020;border:0;border-radius:8px;padding:9px 14px;font-weight:700;cursor:pointer;margin-right:8px}
button.sec{background:#283158;color:#F4F7FF}
pre{background:#090C18;padding:12px;border-radius:8px;overflow:auto;font-size:12px;white-space:pre-wrap}
</style></head><body>
<div class="card">
  <h1>✦ Antigravity Neon · 无超时异步助手网关 v4.0（S19 自定义棋子 + 通用长任务）</h1>
  <div id="status">检查状态中...</div>
  <input type="text" id="txt" placeholder="随便问金铲铲（自定义主C/主坦/羁绊/换低费）或任意通用/开发长需求...">
  <button onclick="askAsync()">异步无超时测试</button>
  <button class="sec" onclick="askMock()">Mock 预览</button>
  <button class="sec" onclick="newGame()">新开对话</button>
</div>
<div class="card"><pre id="out">等待测试...</pre></div>
<script>
async function refresh(){
  const r = await fetch('/health'); const j = await r.json();
  document.getElementById('status').innerText =
    `主机:${j.host} | LAN:${j.lan_ip}:${j.port} | 模型:${j.model} | 登录态:${j.auth_ok?'已登录':'未登录'} | 异步Job:v4.0无超时`;
}
async function askAsync(){
  const out = document.getElementById('out'); out.innerText = '已提交异步任务...';
  const r = await fetch('/api/jobs', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({text:document.getElementById('txt').value})});
  const j = await r.json();
  if(!j.ok){ out.innerText = JSON.stringify(j, null, 2); return; }
  const jid = j.job_id;
  while(true){
    await new Promise(res=>setTimeout(res, 1200));
    const pr = await fetch('/api/jobs/' + jid);
    const pj = await pr.json();
    if(pj.status === 'running'){
      out.innerText = `执行中 (${pj.elapsed_s}s) · ${pj.stage_msg}`;
    } else {
      out.innerText = JSON.stringify(pj, null, 2);
      refresh();
      break;
    }
  }
}
async function askMock(){
  const r = await fetch('/api/analyze?mock=1', {method:'POST', body:'mock'});
  document.getElementById('out').innerText = JSON.stringify(await r.json(), null, 2);
}
async function newGame(){
  const r = await fetch('/api/new_game', {method:'POST'});
  document.getElementById('out').innerText = JSON.stringify(await r.json(), null, 2); refresh();
}
refresh();
</script></body></html>
"""


class GatewayState:
    def __init__(self, port: int, model: str, workdir: Path | None = None, full_permissions: bool = False):
        self.port = port
        self.lan_ip = detect_lan_ip()
        self.host = socket.gethostname()
        self.model = resolve_agy_model(model)
        self.workdir = workdir or BASE_DIR.parent
        self.full_permissions = full_permissions
        self.agy_bin = find_agy_bin()
        self.auth_ok, self.auth_msg = check_agy_auth(self.agy_bin)
        self.agy_session = (
            PersistentAgySession(self.agy_bin, self.model, workdir=self.workdir, full_permissions=self.full_permissions)
            if self.agy_bin else None
        )
        self.jobs = JobManager()

    def refresh_auth(self) -> None:
        if not self.agy_bin:
            self.agy_bin = find_agy_bin()
        self.auth_ok, self.auth_msg = check_agy_auth(self.agy_bin)
        if self.agy_bin and self.agy_session is None:
            self.agy_session = PersistentAgySession(
                self.agy_bin, self.model, workdir=self.workdir, full_permissions=self.full_permissions
            )


STATE: GatewayState | None = None


def _parse_input_payload(ctype: str, body: bytes) -> tuple[Path | None, Path | None, str, str | None]:
    img_bytes = b""
    audio_bytes = b""
    audio_ext = ".m4a"
    text_in = ""
    if "application/json" in ctype:
        try:
            jbody = json.loads(body.decode("utf-8"))
            if jbody.get("image_b64"):
                img_bytes = base64.b64decode(jbody["image_b64"])
            if jbody.get("audio_b64"):
                audio_bytes = base64.b64decode(jbody["audio_b64"])
            ext_in = str(jbody.get("audio_ext") or ".m4a").strip().lower()
            if ext_in in (".m4a", ".mp3", ".wav", ".ogg", ".opus", ".aac"):
                audio_ext = ext_in
            text_in = str(jbody.get("text") or jbody.get("note") or "").strip()
        except Exception as exc:
            return None, None, "", f"invalid json payload: {exc}"
    else:
        img_bytes = body

    SHOTS_DIR.mkdir(parents=True, exist_ok=True)
    stamp = f"{datetime.now().strftime('%Y%m%d_%H%M%S')}_{uuid.uuid4().hex[:6]}"
    shot_path: Path | None = None
    if img_bytes and len(img_bytes) > 100:
        ext = ".png" if img_bytes[:4] == b"\x89PNG" else ".jpg"
        shot_path = SHOTS_DIR / f"shot_{stamp}{ext}"
        shot_path.write_bytes(img_bytes)

    audio_path: Path | None = None
    if audio_bytes and len(audio_bytes) > 256:
        audio_path = SHOTS_DIR / f"voice_{stamp}{audio_ext}"
        audio_path.write_bytes(audio_bytes)

    if shot_path is None and audio_path is None and not text_in:
        return None, None, "", "缺少截图、语音或文字内容"
    return shot_path, audio_path, text_in, None


class AdvisorHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt: str, *args: Any) -> None:
        # Quiet high-frequency job polls in stdout, still log important requests
        msg = fmt % args
        if "GET /api/jobs/" not in msg:
            log_line(f"{self.address_string()} {msg}")

    def _send_json(self, code: int, obj: dict[str, Any]) -> None:
        raw = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store, no-cache, must-revalidate")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        self.wfile.write(raw)

    def _send_bytes(self, code: int, data: bytes, ctype: str, no_cache: bool = False) -> None:
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        if no_cache:
            self.send_header("Cache-Control", "no-store, no-cache, must-revalidate")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        self.wfile.write(data)

    def do_OPTIONS(self) -> None:
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_GET(self) -> None:
        assert STATE is not None
        parsed = urlparse(self.path)
        if parsed.path == "/":
            self._send_bytes(200, INDEX_HTML.encode("utf-8"), "text/html; charset=utf-8", no_cache=True)
            return
        if parsed.path == "/hud":
            hud_file = BASE_DIR / "hud.html"
            if hud_file.is_file():
                self._send_bytes(200, hud_file.read_bytes(), "text/html; charset=utf-8", no_cache=True)
            else:
                self._send_bytes(404, b"hud.html missing", "text/plain; charset=utf-8")
            return
        if parsed.path.startswith("/api/jobs/"):
            jid = parsed.path[len("/api/jobs/"):].strip("/")
            pub = STATE.jobs.get_public(jid)
            if pub is None:
                self._send_json(404, {"ok": False, "error": f"job not found: {jid}"})
            else:
                self._send_json(200, pub)
            return
        if parsed.path == "/api/version":
            meta: dict[str, Any] = {
                "ok": True,
                "version_code": 7,
                "version_name": "1.4.2",
                "apk_available": APK_LATEST_PATH.is_file(),
                "apk_size": APK_LATEST_PATH.stat().st_size if APK_LATEST_PATH.is_file() else 0,
                "apk_url": "/api/apk",
                "hud_url": "/hud",
            }
            if APK_VERSION_PATH.is_file():
                try:
                    meta.update(json.loads(APK_VERSION_PATH.read_text(encoding="utf-8")))
                except Exception:
                    pass
            self._send_json(200, meta)
            return
        if parsed.path == "/api/apk":
            if APK_LATEST_PATH.is_file():
                data = APK_LATEST_PATH.read_bytes()
                self.send_response(200)
                self.send_header("Content-Type", "application/vnd.android.package-archive")
                self.send_header("Content-Disposition", 'attachment; filename="PhoneAIOverlay-latest.apk"')
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Cache-Control", "no-store")
                self.send_header("Access-Control-Allow-Origin", "*")
                self.end_headers()
                self.wfile.write(data)
            else:
                self._send_json(404, {"ok": False, "error": "PhoneAIOverlay-latest.apk not found"})
            return
        if parsed.path == "/health":
            qs = parse_qs(parsed.query)
            if qs.get("recheck") == ["1"]:
                STATE.refresh_auth()
            self._send_json(200, {
                "ok": True,
                "gateway_version": "4.0",
                "async_jobs": True,
                "host": STATE.host,
                "lan_ip": STATE.lan_ip,
                "port": STATE.port,
                "engine": "agy",
                "deepseek_ready": STATE.auth_ok,
                "agy_ready": bool(STATE.agy_bin),
                "auth_ok": STATE.auth_ok,
                "auth_msg": f"Neon ({STATE.model}) 无超时异步模式就绪" if STATE.auth_ok else STATE.auth_msg,
                "asr_device": "native-audio",
                "ocr_status": "native-vision",
                "comp_count": len(S19_COMP_DB),
                "model": STATE.model,
                "game_id": STATE.agy_session.game_id if STATE.agy_session else "",
                "turn_count": STATE.agy_session.turn_count if STATE.agy_session else 0,
            })
            return
        if parsed.path.startswith("/assets/"):
            rel = unquote(parsed.path[len("/assets/"):]).lstrip("/\\")
            target = (ASSETS_DIR / rel).resolve()
            if ASSETS_DIR.resolve() in target.parents and target.is_file():
                ctype = mimetypes.guess_type(str(target))[0] or "application/octet-stream"
                self._send_bytes(200, target.read_bytes(), ctype)
                return
            self._send_json(404, {"ok": False, "error": "asset not found"})
            return
        self._send_json(404, {"ok": False, "error": "not found"})

    def do_POST(self) -> None:
        assert STATE is not None
        parsed = urlparse(self.path)
        qs = parse_qs(parsed.query)
        length = int(self.headers.get("Content-Length") or "0")
        body = self.rfile.read(length) if length > 0 else b""

        if parsed.path == "/api/new_game":
            STATE.jobs.cancel_all(STATE.agy_session)
            if STATE.agy_session:
                self._send_json(200, STATE.agy_session.reset_game())
            else:
                self._send_json(500, {"ok": False, "error": "agy 未安装"})
            return

        if parsed.path.startswith("/api/jobs/") and parsed.path.endswith("/cancel"):
            jid = parsed.path[len("/api/jobs/"):-len("/cancel")].strip("/")
            self._send_json(200, STATE.jobs.cancel(jid, STATE.agy_session))
            return

        if parsed.path == "/api/jobs":
            if (qs.get("mock") or [""])[0] == "1":
                mock_res = {
                    "ok": True,
                    "engine": "agy-mock",
                    "model": DEFAULT_MODEL,
                    "turn": 1,
                    "has_audio": True,
                    "latency_ms": 18,
                    "advice": mock_advice(),
                }
                self._send_json(200, {
                    "ok": True,
                    "job_id": "mock",
                    "status": "done",
                    "model": DEFAULT_MODEL,
                    "elapsed_s": 0.0,
                    "stage_msg": "预览完成",
                    "result": mock_res,
                })
                return

            if not STATE.agy_session or not STATE.auth_ok:
                STATE.refresh_auth()
            if not STATE.agy_session or not STATE.auth_ok:
                self._send_json(401, {"ok": False, "error": f"Antigravity 未登录或不可用: {STATE.auth_msg}"})
                return

            ctype = (self.headers.get("Content-Type") or "").lower()
            shot_path, audio_path, text_in, err = _parse_input_payload(ctype, body)
            if err:
                self._send_json(400, {"ok": False, "error": err})
                return

            model_q = (qs.get("model") or [""])[0].strip()
            pub = STATE.jobs.submit(
                session=STATE.agy_session,
                shot_path=shot_path,
                audio_path=audio_path,
                text_in=text_in,
                model=model_q or None,
            )
            self._send_json(200, pub)
            return

        if parsed.path == "/api/analyze":
            if (qs.get("mock") or [""])[0] == "1":
                self._send_json(200, {
                    "ok": True,
                    "engine": "agy-mock",
                    "model": DEFAULT_MODEL,
                    "turn": 1,
                    "has_audio": True,
                    "latency_ms": 18,
                    "advice": mock_advice(),
                })
                return

            if not STATE.agy_session or not STATE.auth_ok:
                STATE.refresh_auth()
            if not STATE.agy_session or not STATE.auth_ok:
                self._send_json(401, {"ok": False, "error": f"Antigravity 未登录或不可用: {STATE.auth_msg}"})
                return

            ctype = (self.headers.get("Content-Type") or "").lower()
            shot_path, audio_path, text_in, err = _parse_input_payload(ctype, body)
            if err:
                self._send_json(400, {"ok": False, "error": err})
                return

            model_q = (qs.get("model") or [""])[0].strip()
            t_all = time.perf_counter()
            try:
                res = STATE.agy_session.analyze(
                    shot_path=shot_path,
                    audio_path=audio_path,
                    text_in=text_in,
                    model=model_q or None,
                    timeout_s=None,
                )
                res["latency_ms"] = int((time.perf_counter() - t_all) * 1000)
                self._send_json(200, res)
            except Exception as exc:
                self._send_json(500, {"ok": False, "error": str(exc)})
            return

        self._send_json(404, {"ok": False, "error": "not found"})


def main() -> None:
    global STATE
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    global HIGH_MODEL
    parser = argparse.ArgumentParser(description="Phone AI Overlay Zero-Timeout LAN Gateway v4.0")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=DEFAULT_PORT)
    parser.add_argument("--model", default=DEFAULT_MODEL)
    parser.add_argument("--high-model", default=HIGH_MODEL)
    parser.add_argument("--workdir", default=str(BASE_DIR.parent))
    parser.add_argument(
        "--full-permissions",
        action="store_true",
        default=os.environ.get("AGY_FULL_PERMISSIONS", "").strip() == "1",
        help="Enable auto-approve full tool permissions (--mode auto --dangerously-skip-permissions). Trusted LAN only!",
    )
    args = parser.parse_args()
    HIGH_MODEL = args.high_model

    SHOTS_DIR.mkdir(parents=True, exist_ok=True)
    LOGS_DIR.mkdir(parents=True, exist_ok=True)
    STATE = GatewayState(
        port=args.port,
        model=args.model,
        workdir=Path(args.workdir).resolve(),
        full_permissions=args.full_permissions,
    )

    log_line(
        f"[S19-GATEWAY v4.0 Zero-Timeout Async] Host={STATE.host} "
        f"LAN=http://{STATE.lan_ip}:{args.port} model={STATE.model} auth={STATE.auth_ok}"
    )
    server = ThreadingHTTPServer((args.host, args.port), AdvisorHandler)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        if STATE and STATE.agy_session:
            STATE.agy_session._kill_proc()
        server.server_close()


if __name__ == "__main__":
    main()
