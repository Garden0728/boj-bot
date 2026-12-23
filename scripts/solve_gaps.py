"""시간 지역성 확인: 공개 사용자 피드에서 연속 풀이 사이 간격 분포를 뽑는다.
랭킹 한 페이지(호출 1)에서 사용자를 고르고, 사용자마다 피드 1장(limit 500, 호출 1)만 읽는다.
결과: 간격 분포, 같은 평균의 무작위(지수분포) 대비, 버스트 계수 B=(σ-μ)/(σ+μ) (0이면 무작위, 1에 가까울수록 몰림).
자격 증명 값은 출력하지 않는다. 사용자 아이디는 저장하지 않는다.
"""
import json, math, statistics, sys, time, urllib.request, urllib.parse
from datetime import datetime
from pathlib import Path

env = dict(l.split("=", 1) for l in (Path(__file__).resolve().parent.parent / ".env").read_text().splitlines()
           if "=" in l and not l.lstrip().startswith("#"))
H = {"x-client-id": env["SOLVEDAC_CLIENT_ID"].strip(), "x-client-secret": env["SOLVEDAC_CLIENT_SECRET"].strip(),
     "accept": "application/json", "user-agent": "boj-bot-research/0.1"}

def get(path, params):
    req = urllib.request.Request("https://solved.ac" + path + "?" + urllib.parse.urlencode(params), headers=H)
    with urllib.request.urlopen(req, timeout=15) as r:
        return json.loads(r.read()), r.headers.get("x-ratelimit-remaining")

page = int(sys.argv[1]) if len(sys.argv) > 1 else 200
users = int(sys.argv[2]) if len(sys.argv) > 2 else 20
rank, rem = get("/api/v4/rankings/users", {"page": page, "sort": "rating"})
items = rank.get("items", [])
print(f"랭킹 {page}페이지: {len(items)}명 (pageSize={rank.get('pageSize')}), 남은 한도 {rem}")
gaps = []
per_user = []
for u in items[:users]:
    handle = u.get("handle")
    feed, rem = get(f"/api/v4/users/{handle}/activity/feed", {"limit": 500})
    ts = sorted(datetime.fromisoformat(e["occurredAt"].replace("Z", "+00:00")).timestamp()
                for e in feed["events"] if e["type"] == "solved")
    g = [b - a for a, b in zip(ts, ts[1:]) if b - a >= 0]
    if len(g) >= 10:
        gaps += g
        per_user.append(g)
    time.sleep(0.6)
print(f"사용자 {len(per_user)}명(풀이 11개 이상), 간격 {len(gaps)}개, 남은 한도 {rem}")
mu, sd = statistics.mean(gaps), statistics.pstdev(gaps)
B = (sd - mu) / (sd + mu)
def frac(th): return sum(1 for x in gaps if x <= th) / len(gaps)
def expfrac(th): return 1 - math.exp(-th / mu)
print(f"평균 간격 {mu/3600:.1f}시간, 표준편차 {sd/3600:.1f}시간, 중간값 {statistics.median(gaps)/60:.1f}분")
print(f"버스트 계수 B = {B:.2f} (0 무작위, 1 몰림)")
print("간격 이하 비율       실제     같은 평균의 무작위")
for label, th in [("1분", 60), ("5분", 300), ("10분", 600), ("30분", 1800), ("1시간", 3600), ("6시간", 21600), ("1일", 86400)]:
    print(f"  {label:6} {frac(th)*100:8.1f}% {expfrac(th)*100:12.1f}%")
Bs = sorted((statistics.pstdev(g) - statistics.mean(g)) / (statistics.pstdev(g) + statistics.mean(g)) for g in per_user)
print(f"사용자별 B: 최소 {Bs[0]:.2f}, 중간 {statistics.median(Bs):.2f}, 최대 {Bs[-1]:.2f}")
# 조건부: 방금 푼 뒤 30분 안에 또 풀 확률 vs 아무 시점
