"""solved.ac 연동 확인. .env의 클라이언트 자격 증명으로
1) 사용자 조회
2) 활동 피드 응답 모양, 한도 헤더
3) nextCursor로 다음 페이지 넘기기(before 파라미터)
자격 증명 값은 출력하지 않는다.
"""
import json, sys, time, urllib.request, urllib.parse, urllib.error
from pathlib import Path

env = {}
for line in (Path(__file__).resolve().parent.parent / ".env").read_text().splitlines():
    if "=" in line and not line.lstrip().startswith("#"):
        k, v = line.split("=", 1)
        env[k.strip()] = v.strip()
cid, secret = env.get("SOLVEDAC_CLIENT_ID", ""), env.get("SOLVEDAC_CLIENT_SECRET", "")
print("클라이언트 ID:", "있음" if cid else "비어 있음", "| 시크릿:", "있음" if secret else "비어 있음")
handle = sys.argv[1]

def get(path, params=None):
    url = "https://solved.ac" + path + ("?" + urllib.parse.urlencode(params) if params else "")
    req = urllib.request.Request(url, headers={"x-client-id": cid, "x-client-secret": secret, "accept": "application/json",
                                               "user-agent": "boj-bot-check/0.1"})
    t0 = time.monotonic()
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            body = json.loads(r.read())
            return r.status, dict(r.headers), body, time.monotonic() - t0
    except urllib.error.HTTPError as e:
        raw = e.read()[:300]
        return e.code, dict(e.headers), raw.decode(errors="replace"), time.monotonic() - t0

def limits(h):
    return {k: v for k, v in h.items() if k.lower().startswith("x-ratelimit") or k.lower() == "retry-after"}

st, h, body, dt = get(f"/api/v4/users/{handle}")
print(f"\n[사용자] {st} {dt*1000:.0f}ms", limits(h))
if st != 200:
    print(body); sys.exit(1)
print({k: body.get(k) for k in ("handle", "solvedCount", "tier", "rating") if k in body})

st, h, feed, dt = get(f"/api/v4/users/{handle}/activity/feed", {"limit": 5})
print(f"\n[피드 limit=5] {st} {dt*1000:.0f}ms", limits(h))
if st != 200:
    print(feed); sys.exit(1)
print("최상위 키:", list(feed.keys()), "| nextCursor:", repr(feed.get("nextCursor"))[:60])
for e in feed.get("events", []):
    p = e.get("problem") or {}
    title = next((t["title"] for t in p.get("titles", []) if t.get("language") == "ko"), None) if p else None
    print(f"  id={e.get('id')} type={e.get('type')} at={e.get('occurredAt')} problem={p.get('problemId')} level={p.get('level')} title={title}")
if feed.get("events"):
    print("이벤트 키:", list(feed["events"][0].keys()))

cur = feed.get("nextCursor")
if cur:
    st, h, page2, dt = get(f"/api/v4/users/{handle}/activity/feed", {"limit": 5, "before": cur})
    print(f"\n[2페이지 before=nextCursor] {st} {dt*1000:.0f}ms")
    if st == 200:
        ids1 = [e["id"] for e in feed["events"]]
        ids2 = [e["id"] for e in page2.get("events", [])]
        print("1페이지 id:", ids1)
        print("2페이지 id:", ids2)
        print("겹침:", sorted(set(ids1) & set(ids2)), "| 2페이지가 더 오래됨:", bool(ids2) and max(ids2) < min(ids1))
    else:
        print(page2)
