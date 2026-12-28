"""Tiny neural TTS sidecar: POST /synthesize {text, voice} -> audio/mpeg (Edge TTS)."""
import asyncio
import json
import logging
import sys
import time
import threading
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import edge_tts

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s", stream=sys.stdout)
log = logging.getLogger("tts")

VOICES = {
    "baidu-female",
    "zh-CN-XiaoxiaoNeural",
    "zh-CN-YunxiNeural",
    "zh-CN-YunyangNeural",
    "zh-CN-XiaoyiNeural",
}
MAX_TEXT = 2000
PORT = 8811
TTS_LOCK = threading.Lock()  # Edge 对同一出口 IP 的并发连接不稳定，串行合成更可靠


def _baidu_chunk(text: str) -> bytes:
    query = urllib.parse.urlencode({"lan": "zh", "text": text, "spd": 5, "source": "web"})
    req = urllib.request.Request("https://fanyi.baidu.com/gettts?" + query, headers={"User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(req, timeout=20) as response:
        ctype = response.headers.get("Content-Type", "")
        data = response.read()
    if not ctype.startswith("audio/") or len(data) < 500:
        raise RuntimeError("baidu invalid response")
    return data


def _split_text(text: str, limit: int = 350):
    """长段落按标点切成不超过约 350 字的小段，逐段请求后拼接 MP3 帧。"""
    parts, cur = [], ""
    for ch in text:
        cur += ch
        if len(cur) >= limit and ch in "。！？；.!?;":
            parts.append(cur)
            cur = ""
    if cur.strip():
        parts.append(cur)
    return parts


def _baidu_sync(text: str) -> bytes:
    """百度翻译 TTS：大陆速度约 0.5–2 秒，作为默认声音；偶发 503 时短暂重试。"""
    audio = bytearray()
    for index, part in enumerate(_split_text(text)):
        if index:
            time.sleep(0.6)
        last = None
        for attempt in range(4):
            try:
                audio.extend(_baidu_chunk(part))
                last = None
                break
            except Exception as exc:  # noqa: BLE001
                last = exc
                time.sleep(0.5 + attempt * 0.5)
        if last is not None:
            raise last
    if not audio:
        raise RuntimeError("empty audio")
    return bytes(audio)


async def _collect(text: str, voice: str) -> bytes:
    """收齐一段语音。若 5 秒内连第一块音频都没收到，认为这次连接卡死，交给上层重试。"""
    communicate = edge_tts.Communicate(text, voice, rate="+0%")
    audio = bytearray()
    started = time.monotonic()
    first = True
    stream = communicate.stream().__aiter__()
    try:
        while True:
            elapsed = time.monotonic() - started
            remaining = (4.5 if first else 30.0) - elapsed
            if remaining <= 0:
                raise asyncio.TimeoutError()
            try:
                chunk = await asyncio.wait_for(stream.__anext__(), timeout=remaining)
            except StopAsyncIteration:
                break
            if chunk.get("type") == "audio" and chunk.get("data"):
                audio.extend(chunk["data"])
                first = False
    finally:
        try:
            await stream.aclose()
        except Exception:  # noqa: BLE001
            pass
    if not audio:
        raise RuntimeError("empty audio")
    return bytes(audio)


async def synthesize(text: str, voice: str) -> bytes:
    """baidu-female 走百度翻译 TTS；其余声音走 Edge 神经网络 TTS（可能较慢，失败重试四次）。"""
    if voice == "baidu-female":
        return await asyncio.to_thread(_baidu_sync, text)
    last = None
    for attempt in range(4):
        try:
            return await _collect(text, voice)
        except Exception as exc:  # noqa: BLE001
            last = exc
            if attempt < 3:
                await asyncio.sleep(0.2)
    raise last


class Handler(BaseHTTPRequestHandler):
    server_version = "island-tts/1.0"

    def log_message(self, fmt, *args):
        # 不记录正文，只记录方法/路径/状态
        log.info("%s %s", self.command, self.path)

    def _json(self, status: int, payload: dict):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/health":
            self._json(200, {"ok": True, "voices": sorted(VOICES)})
        else:
            self._json(404, {"error": "not found"})

    def do_POST(self):
        if self.path != "/synthesize":
            self._json(404, {"error": "not found"})
            return
        try:
            length = int(self.headers.get("Content-Length") or 0)
            if length <= 0 or length > 16384:
                raise ValueError("invalid body")
            data = json.loads(self.rfile.read(length))
            text = str(data.get("text", "")).strip()
            voice = str(data.get("voice", "") or "zh-CN-XiaoxiaoNeural")
            if not text or len(text) > MAX_TEXT:
                raise ValueError("text length")
            if voice not in VOICES:
                raise ValueError("voice")
        except ValueError as exc:
            self._json(400, {"error": str(exc)})
            return
        try:
            # 两个引擎都串行：Edge 并发连接不稳定，百度同 IP 并发也会 503。
            with TTS_LOCK:
                audio = asyncio.run(synthesize(text, voice))
        except Exception as exc:  # noqa: BLE001
            log.warning("synthesize failed: %s", type(exc).__name__)
            self._json(502, {"error": "tts failed"})
            return
        self.send_response(200)
        self.send_header("Content-Type", "audio/mpeg")
        self.send_header("Content-Length", str(len(audio)))
        self.end_headers()
        self.wfile.write(audio)


if __name__ == "__main__":
    log.info("tts sidecar listening on :%d", PORT)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
