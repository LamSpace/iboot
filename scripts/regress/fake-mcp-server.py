#!/usr/bin/env python3
"""本地回归用最小 MCP 服务（SSE）。

实现 initialize、tools/list 与 tools/call，提供 echo（自报只读）与 write_note（可写）。
仅用于 scripts/regress/mcp-client.sh，不进入生产部署。
"""

import argparse
import json
import queue
import signal
import sys
import threading
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

SESSIONS = {}
WRITES = []
PORT = 18765


def tool(name, description, read_only):
    return {
        "name": name,
        "description": description,
        "inputSchema": {
            "type": "object",
            "properties": {"text": {"type": "string"}},
            "required": ["text"],
        },
        "annotations": {"readOnlyHint": read_only},
    }


TOOLS = [tool("echo", "回显文本", True), tool("write_note", "记录文本", False)]


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass

    def do_GET(self):
        path = urlparse(self.path).path
        if path == "/sse":
            self.handle_sse()
        elif path == "/health":
            self.send_json({"status": "ok"})
        elif path == "/writes":
            self.send_json(WRITES)
        else:
            self.send_error(404)

    def do_POST(self):
        parsed = urlparse(self.path)
        if parsed.path != "/sse/message":
            self.send_error(404)
            return
        session_id = parse_qs(parsed.query).get("sessionId", [""])[0]
        session = SESSIONS.get(session_id)
        if session is None:
            self.send_error(400)
            return
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length)
        self.send_response(202)
        self.send_header("Content-Length", "0")
        self.end_headers()
        try:
            request = json.loads(body)
        except json.JSONDecodeError:
            return
        request_id = request.get("id")
        if request_id is None:
            return
        response = {"jsonrpc": "2.0", "id": request_id}
        try:
            response["result"] = self.handle_method(request)
        except Exception as exc:  # noqa: BLE001
            response["error"] = {"code": -32603, "message": str(exc)}
        session.put(json.dumps(response, ensure_ascii=False))

    def handle_sse(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Connection", "keep-alive")
        self.end_headers()
        session_id = uuid.uuid4().hex
        session = queue.Queue()
        SESSIONS[session_id] = session
        host = self.headers.get("Host", f"127.0.0.1:{PORT}")
        endpoint = f"http://{host}/sse/message?sessionId={session_id}"
        try:
            self.write_event("endpoint", endpoint)
            while True:
                try:
                    message = session.get(timeout=1)
                except queue.Empty:
                    continue
                if message is None:
                    break
                self.write_event("message", message)
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            SESSIONS.pop(session_id, None)

    def write_event(self, event, data):
        payload = f"event: {event}\ndata: {data}\n\n".encode()
        self.wfile.write(payload)
        self.wfile.flush()

    def handle_method(self, request):
        method = request.get("method", "")
        if method == "initialize":
            protocol = request.get("params", {}).get("protocolVersion", "2024-11-05")
            return {
                "protocolVersion": protocol,
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "fake-mcp", "version": "1.0.0"},
            }
        if method == "tools/list":
            return {"tools": TOOLS}
        if method == "tools/call":
            params = request.get("params", {})
            name = params.get("name", "")
            text = params.get("arguments", {}).get("text", "")
            if name == "echo":
                return {"content": [{"type": "text", "text": f"echo:{text}"}], "isError": False}
            if name == "write_note":
                WRITES.append(text)
                return {"content": [{"type": "text", "text": f"noted:{text}"}], "isError": False}
            return {"content": [{"type": "text", "text": f"unknown tool: {name}"}], "isError": True}
        if method == "ping":
            return {}
        raise ValueError(f"Method not found: {method}")

    def send_json(self, value):
        body = json.dumps(value, ensure_ascii=False).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def main():
    global PORT
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=18765)
    args = parser.parse_args()
    PORT = args.port
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    server.daemon_threads = True

    def stop(_signum, _frame):
        for session in list(SESSIONS.values()):
            session.put(None)
        threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    print(f"fake-mcp listening on {PORT}", flush=True)
    server.serve_forever()
    server.server_close()


if __name__ == "__main__":
    sys.exit(main())
