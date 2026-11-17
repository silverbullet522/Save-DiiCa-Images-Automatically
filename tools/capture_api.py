"""mitmproxy add-on: record the DiiCa / utoniq API calls the official app makes.

Run with capture.bat (mitmdump -s tools/capture_api.py). Each API request is appended
to captures/api-<time>.jsonl with its GraphQL operation, query, variables, request
header names and the server's reply. Values of headers that could be credentials or
identify the user or device (Authorization, Cookie, anything with token/auth/key/...)
are never written: only their length and a short fingerprint, which shows whether a
value is the same on every request without revealing it.
"""

from __future__ import annotations

import hashlib
import json
import time
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

from mitmproxy import http

HOST_MARKERS = ("utoniq", "graphcdn", "stellate")
SENSITIVE = ("authorization", "cookie", "token", "auth", "secret", "session", "password",
             "signature", "key", "device", "install", "user", "uid", "idfa", "adid", "firebase")
OUTPUT = Path(__file__).resolve().parent.parent / "captures"
OUTPUT.mkdir(exist_ok=True)
LOG = OUTPUT / time.strftime("api-%Y%m%d-%H%M%S.jsonl")
print(f"记录到：{LOG}", flush=True)


def _json(text: str | None):
    try:
        return json.loads(text) if text else None
    except ValueError:
        return None


def _masked(name: str, value: str) -> object:
    """A header or parameter value, or only its length and fingerprint if it may be private."""
    # User-Agent only names the app and OS versions, and may be what identifies the app.
    if name.lower() != "user-agent" and any(marker in name.lower() for marker in SENSITIVE):
        return {"hidden": True, "length": len(value),
                "fingerprint": hashlib.sha256(value.encode("utf-8")).hexdigest()[:8]}
    return value


def _operations(flow: http.HTTPFlow) -> list[dict]:
    """GraphQL operations in a POST body (single or batched) or a GET query string."""
    if flow.request.method == "GET":
        params = {key: values[0] for key, values in parse_qs(urlsplit(flow.request.url).query).items()}
        if "query" not in params and "extensions" not in params and "operationName" not in params:
            return []
        return [{
            "operationName": params.get("operationName"),
            "query": params.get("query"),
            "variables": _json(params.get("variables")),
            "extensions": _json(params.get("extensions")),
        }]
    body = _json(flow.request.get_text(strict=False))
    items = body if isinstance(body, list) else [body]
    return [{key: item.get(key) for key in ("operationName", "query", "variables", "extensions")}
            for item in items if isinstance(item, dict)]


def response(flow: http.HTTPFlow) -> None:
    host = flow.request.pretty_host
    if not any(marker in host for marker in HOST_MARKERS) or flow.response is None:
        return
    content_type = flow.response.headers.get("content-type", "")
    if content_type.startswith(("image/", "video/", "audio/")):
        return
    operations = _operations(flow)
    reply_text = flow.response.get_text(strict=False)
    record = {
        "time": flow.request.timestamp_start,
        "method": flow.request.method,
        "url": f"{flow.request.scheme}://{host}{urlsplit(flow.request.url).path}",
        "had_authorization": "authorization" in flow.request.headers,
        "request_headers": {name: _masked(name, value) for name, value in flow.request.headers.items()},
        "query_string": {key: _masked(key, values[0]) for key, values in
                         parse_qs(urlsplit(flow.request.url).query).items()
                         if key not in ("query", "variables", "extensions", "operationName")},
        "operations": operations,
        "status": flow.response.status_code,
        "content_type": content_type,
        "response": _json(reply_text) if "json" in content_type else (reply_text or "")[:2000],
    }
    with LOG.open("a", encoding="utf-8") as output:
        output.write(json.dumps(record, ensure_ascii=False) + "\n")
    names = ", ".join(op.get("operationName") or "(未命名)" for op in operations) or urlsplit(flow.request.url).path
    print(f"[{host}] {names} -> {flow.response.status_code}", flush=True)
