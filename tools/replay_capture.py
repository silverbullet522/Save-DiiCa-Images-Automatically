"""Replay captured API calls without any login, to see which ones are public.

    python tools/replay_capture.py [captures/api-....jsonl ...]

Reads captures written by capture_api.py (all of captures/*.jsonl by default), sends
each distinct GraphQL operation again with no Authorization header, and reports
whether it works anonymously and how many artist-like objects it returns. Full
results go to captures/replay-<time>.json. Standard library only.
"""

from __future__ import annotations

import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

CAPTURES = Path(__file__).resolve().parent.parent / "captures"


def load(paths: list[Path]) -> list[dict]:
    records = []
    for path in paths:
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.strip():
                records.append(json.loads(line))
    return records


def artists_in(value, found: dict) -> None:
    """Collect objects that look like artists: an id with a displayName."""
    if isinstance(value, dict):
        if isinstance(value.get("id"), str) and isinstance(value.get("displayName"), str):
            found[value["id"]] = value["displayName"]
        for child in value.values():
            artists_in(child, found)
    elif isinstance(value, list):
        for child in value:
            artists_in(child, found)


def replay(url: str, operation: dict) -> tuple[int, dict | None]:
    body = {key: value for key, value in operation.items() if value is not None}
    request = urllib.request.Request(url, data=json.dumps(body).encode("utf-8"), method="POST",
                                     headers={"Content-Type": "application/json",
                                              "Accept": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as exc:
        try:
            return exc.code, json.loads(exc.read().decode("utf-8", "replace"))
        except ValueError:
            return exc.code, None


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    paths = [Path(arg) for arg in sys.argv[1:]] or sorted(CAPTURES.glob("api-*.jsonl"))
    if not paths:
        print("没有找到抓包记录（captures/api-*.jsonl）。")
        return 1
    seen, results = set(), []
    for record in load(paths):
        for operation in record.get("operations") or []:
            key = json.dumps([record["url"], operation], sort_keys=True, ensure_ascii=False)
            if key in seen:
                continue
            seen.add(key)
            # Only reads are replayed: mutations change data (e.g. register push tokens).
            if not (operation.get("query") or "").lstrip().startswith(("query", "{")):
                print(f"{operation.get('operationName') or '(未命名)':32} 跳过（不是只读查询）")
                continue
            captured = {}
            artists_in(record.get("response"), captured)
            status, payload = replay(record["url"], operation)
            errors = (payload or {}).get("errors") or []
            anonymous = {}
            artists_in((payload or {}).get("data"), anonymous)
            if errors and not (payload or {}).get("data"):
                verdict = "失败：" + "; ".join(str(e.get("message"))[:60] for e in errors[:2])
            elif errors:
                verdict = "部分成功：" + str(errors[0].get("message"))[:60]
            elif status == 200 and payload is not None:
                verdict = "匿名可用"
            else:
                verdict = f"HTTP {status}"
            name = operation.get("operationName") or "(未命名)"
            print(f"{name:32} 抓包时带登录={record.get('had_authorization')!s:5} "
                  f"抓包艺人={len(captured):3}  匿名艺人={len(anonymous):3}  {verdict}")
            results.append({"url": record["url"], "operation": operation,
                            "had_authorization": record.get("had_authorization"),
                            "captured_artists": captured, "anonymous_status": status,
                            "anonymous_artists": anonymous, "anonymous_response": payload})
    output = CAPTURES / time.strftime("replay-%Y%m%d-%H%M%S.json")
    output.write_text(json.dumps(results, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"\n共 {len(results)} 个不同的请求，详细结果：{output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
