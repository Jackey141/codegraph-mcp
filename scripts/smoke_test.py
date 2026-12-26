#!/usr/bin/env python3
"""部署上线后的公网冒烟测试：python scripts/smoke_test.py https://<your-domain>"""
import json
import sys
import urllib.error
import urllib.parse
import urllib.request

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:7860").rstrip("/")


def fetch(path):
    req = urllib.request.Request(BASE + path, headers={"User-Agent": "codegraph-smoke/1.0"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.status, dict(r.headers), r.read().decode("utf-8")


def main():
    failures = []
    checks = ["/api/health", "/api/graph?q=placeOrder&depth=1", "/api/callers?symbol=placeOrder", "/api/affected-tests?symbol=placeOrder", "/api/stats", "/"]
    for path in checks:
        try:
            status, headers, body = fetch(path)
            assert status == 200, f"HTTP {status}"
            if path.startswith("/api/"):
                data = json.loads(body)
                extra = ""
                if path.startswith("/api/graph"):
                    assert data["nodeCount"] > 0, "graph nodes empty"
                    extra = f"nodes={data['nodeCount']} edges={data['edgeCount']}"
                print(f"[OK] {path} -> 200 {extra}")
            else:
                assert "liveForm" in body, "index.html missing live bar"
                print(f"[OK] / -> 200 (HTML {len(body)} chars)")
        except Exception as e:
            failures.append(path)
            print(f"[FAIL] {path} -> {e}")
    if failures:
        sys.exit(1)
    print("SMOKE OK: frontend + backend + SQLite graph all responding at", BASE)


if __name__ == "__main__":
    main()
