"""슬랙 연동 확인. .env의 봇 토큰과 채널로
1) 토큰과 권한 확인(auth.test)
2) 꼬리표(metadata)를 붙여 테스트 메시지 전송
3) 채널 기록에서 그 꼬리표가 보일 때까지 걸린 시간 측정
4) 테스트 메시지 삭제
토큰 값은 출력하지 않는다.
"""
import json, sys, time, urllib.request, urllib.parse
from pathlib import Path

env = {}
for line in (Path(__file__).resolve().parent.parent / ".env").read_text().splitlines():
    if "=" in line and not line.lstrip().startswith("#"):
        k, v = line.split("=", 1)
        env[k.strip()] = v.strip()
token, channel = env.get("SLACK_BOT_TOKEN", ""), env.get("SLACK_CHANNEL_ID", "")
print("토큰 형식:", "xoxb" if token.startswith("xoxb-") else ("비어 있음" if not token else "xoxb가 아님"))
print("채널 ID 형식:", channel[:1] + "..." if channel else "비어 있음")
if not token or not channel:
    sys.exit(1)

def call(method, params=None, get=False):
    if get:
        req = urllib.request.Request(f"https://slack.com/api/{method}?" + urllib.parse.urlencode(params or {}))
    else:
        req = urllib.request.Request(f"https://slack.com/api/{method}", data=json.dumps(params or {}).encode(),
                                     headers={"Content-Type": "application/json; charset=utf-8"})
    req.add_header("Authorization", f"Bearer {token}")
    with urllib.request.urlopen(req, timeout=10) as r:
        scopes = r.headers.get("x-oauth-scopes")
        body = json.loads(r.read())
    return body, scopes

auth, scopes = call("auth.test")
print("auth.test:", "ok" if auth.get("ok") else auth.get("error"), "| 봇 이름:", auth.get("user"), "| 권한:", scopes)
if not auth.get("ok"):
    sys.exit(1)

rounds = int(sys.argv[1]) if len(sys.argv) > 1 else 3
delays = []
for i in range(rounds):
    key = f"connection-test:{int(time.time()*1000)}:{i}"
    sent, _ = call("chat.postMessage", {
        "channel": channel,
        "text": f"[boj-bot 연결 확인 {i+1}/{rounds}] 곧 지워져요",
        "metadata": {"event_type": "boj_bot_notification", "event_payload": {"dedup_key": key}},
    })
    if not sent.get("ok"):
        print("chat.postMessage 실패:", sent.get("error"))
        sys.exit(1)
    t0 = time.monotonic()
    found = None
    while time.monotonic() - t0 < 30:
        hist, _ = call("conversations.history", {"channel": channel, "limit": 20, "include_all_metadata": "true"}, get=True)
        if not hist.get("ok"):
            print("conversations.history 실패:", hist.get("error"))
            break
        for m in hist.get("messages", []):
            if (m.get("metadata") or {}).get("event_payload", {}).get("dedup_key") == key:
                found = time.monotonic() - t0
                break
        if found is not None:
            break
        time.sleep(0.2)
    delays.append(found)
    print(f"{i+1}회차: 보낸 뒤 기록에서 꼬리표 발견까지 {'%.0fms' % (found*1000) if found is not None else '30초 안에 못 찾음'}")
    deleted, _ = call("chat.delete", {"channel": channel, "ts": sent["ts"]})
    if not deleted.get("ok"):
        print("  테스트 메시지 삭제 실패:", deleted.get("error"))
    time.sleep(1.2)
ok = [d for d in delays if d is not None]
if ok:
    print(f"요약: {len(ok)}/{len(delays)}회 발견, 최소 {min(ok)*1000:.0f}ms, 최대 {max(ok)*1000:.0f}ms")
