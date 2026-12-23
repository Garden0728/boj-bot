"""블로그 글마다 맨 위에 '한눈에 보기' 표(막대 포함)를 넣는다. 숫자는 docs/records/README.md의 측정값만 쓴다.
다시 돌려도 같은 결과가 나오게, 이미 있는 '한눈에 보기' 블록은 지우고 새로 넣는다.
사용: python3 -I scripts/blog_summary.py
"""
import re
from pathlib import Path

BLOG = Path(__file__).resolve().parent.parent / "docs" / "blog"
START, END = "<!-- summary:start -->", "<!-- summary:end -->"
WIDTH = 20


def bar(value, max_value):
    if max_value <= 0 or value <= 0:
        return "·"
    n = max(1, round(value / max_value * WIDTH))
    return "█" * n


def table(title, unit, rows, note=None):
    """rows: (항목, 전, 후). 막대는 표 안 최대값 기준."""
    m = max(max(b, a) for _, b, a in rows)
    lines = [f"**{title}** ({unit})", "", "| 항목 | 고치기 전 | 고친 뒤 |", "|---|---|---|"]
    for name, before, after in rows:
        lines.append(f"| {name} | `{bar(before, m)}` {fmt(before)} | `{bar(after, m)}` {fmt(after)} |")
    if note:
        lines += ["", note]
    return "\n".join(lines)


def fmt(v):
    return f"{v:g}"


SUMMARIES = {
    "00-why-this-project.md": "\n\n".join([
        "이 시리즈에서 실제로 잰 숫자만 모았어요. 막대가 짧을수록 좋아요.",
        "| 편 | 문제 | 고치기 전 | 고친 뒤 |\n|---|---|---|---|\n"
        "| #2 | 서버가 죽을 때 알림 유실 (300건 중) | `████████████████████` 67 | `·` 0 |\n"
        "| #2.5 | 서버가 죽을 때 알림 중복 (300건 중) | `████████████████████` 30 | `·` 0 |\n"
        "| #3 | 장애 뒤 밀린 풀이 1000개 중 유실 | `████████████████████` 950 | `·` 0 |\n"
        "| #4 | 알림 지연 p99, 멤버 500명 (시뮬레이션) | `████████████████████` 274.1초 | `███` 39.5초 |\n"
        "| #4 | 토큰 갱신 경쟁, 같은 토큰 재사용 | `████████████████████` 7 | `·` 0 |\n"
        "| #5 | 진짜 kill -9 20번, 알림 중복 | `████████████████████` 20 | `·` 0 |",
        "숫자가 나온 실험은 전부 테스트 코드로 남아 있어서 같은 seed로 다시 돌리면 같은 값이 나와요.",
    ]),
    "02-outbox.md": "\n".join([
        "**서버가 죽을 때 (풀이 300개, 30% 확률로 죽음)** (건)",
        "",
        "| 방식 | 유실 | 중복 |",
        "|---|---|---|",
        f"| A. 트랜잭션 안에서 바로 전송 | `{bar(0, 67)}` 0 | `{bar(67, 67)}` 67 |",
        f"| B. 커밋 뒤에 바로 전송 | `{bar(67, 67)}` 67 | `{bar(0, 67)}` 0 |",
        f"| C. 아웃박스 | `{bar(0, 67)}` 0 | `{bar(30, 67)}` 30 |",
        "",
        "A는 두 번 가고, B는 사라져요. 아웃박스(C)로 유실은 0이 됐고 중복은 30이 남았어요. 남은 30은 다음 글에서 없애요.",
    ]),
    "02b-reconcile.md": table("서버가 죽을 때 (풀이 300개, 30% 확률로 죽음)", "건", [
        ("중복", 30, 0),
        ("유실", 0, 0),
    ], "대가는 슬랙 기록 조회 59번이에요. 죽었다 살아난 알림만 물어봐요."),
    "03-feed-backlog.md": table("장애 뒤 밀린 풀이 중 유실", "건", [
        ("밀린 풀이 50", 0, 0),
        ("밀린 풀이 100", 50, 0),
        ("밀린 풀이 300", 250, 0),
        ("밀린 풀이 1000", 950, 0),
        ("밀린 풀이 3000", 2950, 0),
    ], "고친 뒤 호출 수는 1000개일 때 5번, 3000개일 때 13번이에요."),
    "04-user-token.md": "\n\n".join([
        table("알림 지연 p99, 멤버 500명 (7일 시뮬레이션)", "초", [
            ("고정 60초 + 앱 공유 한도 → 사용자 토큰 + 시간 지역성", 274.1, 39.5),
        ]),
        table("호출 수, 멤버 1명 1시간", "번", [
            ("사용자 토큰 고정 10초 → 시간 지역성 10초/40초", 360, 96),
        ], "시간 지역성은 p99가 아니라 호출 수를 줄였어요(73%)."),
        table("토큰 갱신 경쟁 (스레드 8개 동시)", "번", [
            ("같은 refresh token 재사용", 7, 0),
            ("갱신 호출", 8, 1),
        ]),
    ]),
    "05-process-kill.md": table("서버 jar를 kill -9로 20번 죽였을 때", "건", [
        ("중복 (확인 없이 다시 보냄 → 보내기 전 슬랙 확인)", 20, 0),
        ("유실", 0, 0),
    ], "20번 중 19번은 슬랙으로 보내는 도중에 죽였어요."),
}


def main():
    for name, body in SUMMARIES.items():
        path = BLOG / name
        text = path.read_text()
        text = re.sub(re.escape(START) + r".*?" + re.escape(END) + r"\n\n", "", text, flags=re.S)
        first, rest = text.split("\n", 1)
        block = f"{START}\n## 한눈에 보기\n\n{body}\n{END}\n\n"
        path.write_text(first + "\n\n" + block + rest.lstrip("\n"))
        print("ok", name)


if __name__ == "__main__":
    main()
