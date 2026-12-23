"""README 그래프(SVG)를 만든다. 숫자는 docs/records/README.md의 측정값만 쓴다. 의존성 없음.
사용: python3 -I scripts/readme_charts.py  ->  docs/images/*.svg
"""
from pathlib import Path
from xml.sax.saxutils import escape

OUT = Path(__file__).resolve().parent.parent / "docs" / "images"
FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI','Apple SD Gothic Neo','Noto Sans KR',sans-serif"
GRAY, RED, GREEN, INK, MUTED = "#d0d7de", "#cf222e", "#1a7f37", "#1f2328", "#656d76"


def text(x, y, s, size=13, fill=INK, anchor="start", weight="normal"):
    return (f'<text x="{x}" y="{y}" font-size="{size}" fill="{fill}" text-anchor="{anchor}" '
            f'font-weight="{weight}" font-family="{FONT}">{escape(s)}</text>')


def svg(w, h, body):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">'
            f'<rect width="{w}" height="{h}" fill="#ffffff"/>' + "".join(body) + "</svg>\n")


def before_after(rows, title):
    """rows: (라벨, 전, 후, 단위). 막대는 줄마다 '전'을 100%로 둔다."""
    label_w, bar_w, row_h, top = 300, 380, 46, 52
    w, h = label_w + bar_w + 150, top + row_h * len(rows) + 30
    b = [text(20, 30, title, 16, weight="bold"),
         f'<rect x="{label_w}" y="38" width="10" height="10" fill="{GRAY}"/>', text(label_w + 16, 47, "고치기 전", 12, MUTED),
         f'<rect x="{label_w + 90}" y="38" width="10" height="10" fill="{GREEN}"/>', text(label_w + 106, 47, "고친 뒤", 12, MUTED)]
    for i, (label, before, after, unit) in enumerate(rows):
        y = top + i * row_h + 10
        b.append(text(20, y + 17, label, 13))
        b.append(f'<rect x="{label_w}" y="{y}" width="{bar_w}" height="11" rx="2" fill="{GRAY}"/>')
        aw = max(2, round(bar_w * after / before)) if before else 2
        b.append(f'<rect x="{label_w}" y="{y + 14}" width="{aw}" height="11" rx="2" fill="{GREEN}"/>')
        b.append(text(label_w + bar_w + 10, y + 10, f"{before:g}{unit}", 12, MUTED))
        b.append(text(label_w + bar_w + 10, y + 25, f"{after:g}{unit}", 13, GREEN, weight="bold"))
    return svg(w, h, b)


def bars(rows, title, unit, limit=None, limit_label=None):
    """rows: (라벨, 값, 강조). 가로 막대. limit이 있으면 세로 점선."""
    label_w, bar_w, row_h, top = 260, 420, 34, 50
    m = max(v for _, v, _ in rows)
    w, h = label_w + bar_w + 90, top + row_h * len(rows) + 20
    b = [text(20, 30, title, 16, weight="bold")]
    if limit:  # 막대와 숫자 뒤에 깔리게 먼저 그린다
        x = label_w + round(bar_w * limit / m)
        b.append(f'<line x1="{x}" y1="{top - 6}" x2="{x}" y2="{h - 14}" stroke="{RED}" stroke-dasharray="4 3"/>')
        b.append(text(x + 4, top - 10, limit_label, 11, RED))
    for i, (label, v, hi) in enumerate(rows):
        y = top + i * row_h
        b.append(text(20, y + 15, label, 13))
        b.append(f'<rect x="{label_w}" y="{y + 3}" width="{max(2, round(bar_w * v / m))}" height="16" rx="2" '
                 f'fill="{GREEN if hi else GRAY}"/>')
        vx = label_w + round(bar_w * v / m) + 8
        b.append(f'<rect x="{vx - 3}" y="{y + 2}" width="{len(f"{v:g}{unit}") * 8 + 6}" height="18" fill="#ffffff"/>')
        b.append(text(vx, y + 16, f"{v:g}{unit}", 12, GREEN if hi else MUTED,
                      weight="bold" if hi else "normal"))
    return svg(w, h, b)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "results.svg").write_text(before_after([
        ("서버 크래시: 알림 유실 (300건)", 67, 0, ""),
        ("서버 크래시: 알림 중복 (300건)", 30, 0, ""),
        ("비순차 이벤트 번호: 유실 (200건)", 195, 0, ""),
        ("장애 뒤 밀린 풀이 1000개: 유실", 950, 0, ""),
        ("알림 지연 p99 (멤버 500명, 시뮬)", 274.1, 39.5, "초"),
        ("토큰 갱신 경쟁: 토큰 재사용", 7, 0, ""),
        ("kill -9 20번: 알림 중복", 20, 0, ""),
    ], "실험으로 줄인 숫자"))
    (OUT / "latency.svg").write_text(bars([
        ("고정 60초 + 앱 공유 한도", 274.1, False),
        ("사용자 토큰, 고정 40초", 39.6, False),
        ("사용자 토큰 + 시간 지역성", 39.5, True),
        ("사용자 토큰, 고정 10초", 9.9, False),
    ], "알림 지연 p99 · 멤버 500명 · 7일 시뮬레이션", "초", 60, "SLO 60초"))
    (OUT / "calls.svg").write_text(bars([
        ("사용자 토큰, 고정 10초", 360, False),
        ("사용자 토큰 + 시간 지역성", 96, True),
    ], "호출 수 · 멤버 1명 · 1시간", "회"))
    (OUT / "kill9.svg").write_text(bars([
        ("확인 없이 다시 보냄", 18, False),
        ("보내기 전 슬랙 확인 (지금)", 0, True),
    ], "kill -9 20번 · 알림 중복 (GitHub Actions)", "건"))
    print("ok", sorted(p.name for p in OUT.glob("*.svg")))


if __name__ == "__main__":
    main()
