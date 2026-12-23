# 백준 스터디 봇 기획 (boj-bot)

## 목표
- 실사용자 모으기는 안 함. 현업 개발자가 README를 보고 "운영을 아는 사람"이라고 느끼게 만드는 게 목표
- 작은 서비스 하나를 운영 수준으로 만들기. 유실, 중복, 장애 대응을 숫자와 자동 테스트로 증명
- 감점 요소 피하기: MSA, Kafka, k8s 같은 이유 없는 스택 쌓기, 근거 숫자 없는 "대용량" 주장

## 도메인
슬랙 백준 스터디 봇. 멤버가 문제를 풀면 채널에 자동으로 알리고, 마감 전에 독촉하고, 주간 결산(누가 몇 문제 풀었는지)을 올림.
진짜 외부 API 제약(호출 한도, 429, 외부 장애)이 있어서 지어낸 문제가 아니라는 점이 설득력이 됨.

## 기능 (최소)
- /연동: 슬랙 사용자에 solved.ac OAuth(PKCE)로 백준 아이디 연결. 남의 아이디 등록 방지, 사용자 토큰용 큰 버킷 확보
- /스터디: 규칙 설정 (주 N문제, 최소 티어, 마감 요일과 시간)
- /현황: 이번 주 멤버별 풀이 수
- /오늘의문제: 멤버 아무도 안 푼 문제를 티어와 태그 조건으로 추천
- 자동: 풀이 알림, 마감 전 미달자 멘션, 주간 결산(멤버별 풀이 수)

## solved.ac API (2026-12 확인)
- v4만 사용 가능 (v3는 403). 문서: https://backstage.solved.ac/developer/docs, 스펙: /api/v4/openapi
- 모든 요청에 x-client-id, x-client-secret 필요
- 사용 엔드포인트: GET /api/v4/users/{handle}/activity/feed (solved 이벤트, occurredAt, 난이도), /activity/days (스트릭), /users/{handle}, /search/random-problem
- 한도: 토큰 버킷. 사용자 토큰 없는 요청은 앱 전체가 버킷 하나(600, 초당 2 충전, 분당 약 120회)를 공유. 사용자 토큰 요청은 200배 버킷. 요청 1회당 1(문제 검색은 3). 넘으면 429 + Retry-After, 응답에 X-RateLimit-Remaining
- 약관: 비영리 사용, 크롤링 금지, 받은 데이터를 그대로 다시 제공 금지, solved.ac 이름과 로고를 봇 이름에 사용 금지, 과부하 금지 (부하 테스트는 가짜 서버로)

## SLO
- 풀이 알림의 99%가 풀이 후 60초 안에 도착
- 알림 유실 0건, 중복 0건
- 외부 API가 30분 멈췄다 돌아와도 밀린 풀이를 전부 따라잡음

## 핵심 설계
1. 유실, 중복 없는 알림: 아웃박스 테이블 + 이벤트 id 멱등 처리. 어느 시점에 죽어도 유실 0, 중복 0
2. 한도 안에서 버티는 수집기: Redis Sorted Set 우선순위 큐 (최근 푼 사람, 마감 가까운 사람 먼저, 조용한 사람은 가끔). X-RateLimit-Remaining으로 속도 조절, 429면 Retry-After만큼 대기. OAuth 연동 사용자는 큰 버킷으로 분리. 고정 주기 방식과 비교 측정
3. 장애 대응: Resilience4j 재시도, 백오프, 서킷 브레이커. Redis 장애 시 DB 기반 고정 주기로 강등
4. 무중단 배포: 수집기 두 대가 동시에 도는 순간을 리더 락으로 막음. 배포 중 유실, 중복 0
5. 관측: Prometheus + Grafana. 알림 지연 p99, 남은 한도, 서킷 상태, 아웃박스 적체. SLO 깨지면 슬랙 알람

## 킥 포인트
README 맨 위 GIF 하나: 정상 알림 → solved.ac 끊고 Redis 죽이기 → Grafana 지연 튐, 서킷 열림, 슬랙 SLO 알람 → 복구 후 밀린 알림이 순서대로 들어옴 → 테스트가 유실 0, 중복 0 출력.
한 줄: "외부 API가 30분 멈춰도, 배포 중에 서버가 죽어도 알림을 하나도 안 놓친다. PR마다 장애를 넣어서 증명한다."

## 슬랙 선택 이유
현업자가 매일 쓰는 도구, 장애 알람 그림이 회사 온콜과 같음, 공식 SDK(Bolt), Socket Mode로 공개 주소 불필요. chat.postMessage 채널당 초당 약 1개 제한 → 마감 직전 몰림 시나리오의 소재. 알림 전송은 Notifier 인터페이스로 분리해서 디스코드도 구현 하나로 추가 가능.

## 수집 지연 줄이기 방향 (2026-12-22 결정)
- 기본: 사용자 토큰(B). 멤버가 /연동으로 solved.ac OAuth(PKCE)를 하면 그 토큰으로 피드를 부른다. 문서상 사용자 토큰 요청은 앱 공유 버킷의 200배 버킷 + 사용자별 버킷(600, 초당 2)을 쓴다
  - 토큰 엔드포인트: POST /api/v4/oauth/token (authorization code, refresh token 교환, 응답에 expires_in, refresh_token), POST /api/v4/oauth/revoke
- 서브: 시간 지역성(A). 최근 30분 안에 푼 사람은 10초, 나머지 40초마다(collector.hot-interval, cold-interval, hot-window). 시뮬레이션 결과 p99는 못 줄이고 호출을 73% 줄임(docs/records 10번). 목적은 solved.ac 과부하 방지(약관)
- 하지 않음: 랭킹 API로 변화 감지(C). 원래 용도가 아닌 우회라 깨지기 쉬움
- 연동하지 않은 멤버는 지금처럼 앱 공유 버킷으로 확인

## 장애 테스트 환경
- 가짜 solved.ac: WireMock. 지연, 429, 5xx를 비율로 주입
- 네트워크 장애: Toxiproxy (solved.ac, Redis, MariaDB 앞)
- 자동 검증: Testcontainers로 시나리오마다 MariaDB, Redis 기동, 유실 0 / 중복 0 검사
- 부하: k6, 가짜 사용자 1만 명
- CI: GitHub Actions에서 PR마다 시나리오 실행

시나리오
1. solved.ac 지연, 429, 5xx → 백오프, 서킷, 복구 후 따라잡기
2. 슬랙 연결 끊김 → 아웃박스에 쌓았다가 재전송, 중복 없음
3. Redis 다운 → DB 기반 고정 주기로 강등
4. 봇 서버 재시작 → 마지막 확인 지점부터 재개, 놓친 풀이 0
5. 마감 직전 몰림 (일요일 23:50) → 우선순위로 SLO 유지

## 문서 (결과물의 핵심)
- README 맨 위: SLO 표, 전후 비교 그래프 2장, 장애 회고 링크
- ADR: 아웃박스 vs Kafka, Redis Sorted Set 선택 이유, 리더 락 방식
- 장애 회고 3편: 타임라인, 원인, 탐지 시간, 조치, 재발 방지
- 런북: 429 연속, 서킷 열림, 아웃박스 적체 시 할 일

## 스택
Java 21, Spring Boot 4 (spring-init 세팅), Slack Bolt for Java(Socket Mode), Slack Web API, MariaDB, Redis, Resilience4j, WireMock, Toxiproxy, Testcontainers, k6, Prometheus, Grafana, Docker Compose, GitHub Actions

## 일정 (혼자 6주)
- 1~2주: 봇 최소 기능(연동, 풀이 알림, 주간 현황), SLO 확정, 아웃박스
- 3주: 우선순위 수집기, 가짜 solved.ac, k6로 고정 주기와 비교
- 4주: Toxiproxy, Testcontainers 장애 시나리오, CI
- 5주: 무중단 배포와 리더 락, Grafana와 알람
- 6주: ADR, 장애 회고, README 정리

## 결정할 것
- 배포 서버 (기존 잡아따 서버와 같은 곳인지)
- solved.ac 개발자 콘솔에서 앱 등록 (본인 로그인 필요)
