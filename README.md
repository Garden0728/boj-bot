# boj-bot

장애가 나도 알림을 놓치지 않는 백준 스터디 슬랙 봇.

멤버가 백준 문제를 풀면 슬랙에 알림이 가요. 기능은 이게 전부예요. 이 저장소에서 보여주고 싶은 건 기능이 아니라, **서버를 kill -9로 20번 죽여도 알림이 빠지지도 겹치지도 않는다는 걸 CI가 매번 증명한다**는 점이에요.

[![ci](https://github.com/Garden0728/boj-bot/actions/workflows/ci.yml/badge.svg)](https://github.com/Garden0728/boj-bot/actions/workflows/ci.yml)

<!-- GIF: 대시보드에서 장애 스위치를 켜고 끄며 지연이 튀었다가 회복하는 장면 (추가 예정) -->

## 실험으로 줄인 숫자

모든 숫자는 테스트 코드로 다시 낼 수 있어요(seed 고정). 측정 방법과 원본 출력은 [docs/records](docs/records/README.md)에 있어요.

| 문제 | 고치기 전 | 고친 뒤 | 방법 |
|---|---|---|---|
| 서버가 죽을 때 알림 유실 (풀이 300개, 30% 크래시) | 67 | **0** | [아웃박스](docs/blog/02-outbox.md) |
| 서버가 죽을 때 알림 중복 (같은 조건) | 30 | **0** | [보내기 전 슬랙에 확인](docs/blog/02b-reconcile.md) |
| 진짜 solved.ac의 비순차 이벤트 번호로 인한 유실 (200개 중) | 48~195 | **0** | 판단 기준을 번호에서 시각으로 |
| 장애 뒤 밀린 풀이 1000개 중 유실 | 950 | **0** | [피드 페이지 끝까지 넘기기](docs/blog/03-feed-backlog.md) |
| 알림 지연 p99, 멤버 500명 (7일 시뮬레이션) | 274.1초 | **39.5초** | [사용자 토큰 + 시간 지역성](docs/blog/04-user-token.md) |
| 토큰 갱신 경쟁, 같은 refresh token 재사용 (스레드 8개) | 7 | **0** | 행 잠금 + 다시 확인 |
| 진짜 kill -9 20번, 알림 중복 | 20 | **0** | [프로세스 종료 테스트](docs/blog/05-process-kill.md) |

진짜 연동으로 확인한 것
- 실제 백준 풀이 → 슬랙 알림 39.1초. 그중 우리 서버 처리는 0.9초, 나머지는 수집 차례 대기와 solved.ac 반영
- 진짜 슬랙에서 꼬리표(metadata) 확인 5/5 성공, 조회 259~270ms
- GitHub Actions에서 kill -9 테스트 통과 (확인 끔: 중복 18 / 지금: 유실 0, 중복 0)

## 구조

```
 solved.ac v4 ──(폴링, 앱 공유 한도 or 사용자 토큰)──▶ 수집기
                                                       │ 한 트랜잭션
                                                       ▼
                                      MariaDB: solve_record + outbox_message
                                                       │ 1초마다
                                                       ▼
                                   발송기 ── SENDING이 남았으면 슬랙 기록 먼저 확인 ──▶ Slack
```

- **수집기**: 사람마다 다음 확인 시각을 따로 둬요. 최근 30분 안에 푼 사람은 10초, 나머지는 40초마다
- **아웃박스**: 풀이 기록과 보낼 알림을 한 트랜잭션에 써요. 슬랙 전송은 트랜잭션 밖에서
- **발송기**: 보내기 전 SENDING으로 적고, 알림 번호를 슬랙 metadata에 붙여요. 다시 꺼낼 때 SENDING이면 채널 기록에서 그 번호를 먼저 찾아요

## 결정한 것과 이유

| 결정 | 이유 |
|---|---|
| Kafka, MSA, Kubernetes를 안 씀 | 서버 한 대, 받는 곳은 슬랙 하나. 테이블 하나와 1초 스케줄러면 충분해요 |
| "정확히 한 번" 대신 "최소 한 번 + 받는 쪽 확인" | 슬랙은 멱등 키가 없어요. 보낸 사실과 그 기록이 다른 시스템이라 보내는 쪽만으로는 중복을 못 막아요 |
| 한도 우회 대신 사용자 토큰 | 랭킹 API로 여러 명을 감지하는 방법도 있었지만 원래 용도가 아닌 우회예요. 문서상 사용자 토큰은 200배 버킷을 써요 |
| H2 대신 Testcontainers | 운영과 같은 MariaDB, Redis로 테스트해요 |
| 시간 지역성은 지연이 아니라 비용 최적화 | 시뮬레이션해 보니 p99는 못 줄이고(39.6 → 39.5초) 호출을 73% 줄였어요(360 → 96회/멤버/시간) |

## 실행

필요한 것: Java 21, Docker

```bash
# 테스트 + 실험 (Testcontainers로 MariaDB, Redis를 띄워요. 약 30초)
./gradlew test

# 진짜 프로세스 kill -9 장애 테스트 (약 7분, 죽이는 횟수: -Pchaos.kills=10)
./gradlew chaosTest

# 데모 서버: 가짜 solved.ac(토큰 버킷), 가짜 사용자 50명, 장애 스위치 포함
./gradlew bootRun --args='--spring.profiles.active=local,demo'

# 실시간 대시보드 (http://localhost:5173)
cd web && npm install && npm run dev
```

실험 결과 표는 `build/experiments/*.txt`에 생겨요. 진짜 슬랙, solved.ac에 붙이려면 `.env.example`을 `.env`로 복사해서 값을 채우면 돼요.

## 기술

Java 21, Spring Boot 4.1, JPA, MariaDB 11.4, Redis 7.4, Testcontainers, WireMock, GitHub Actions, React + Vite(대시보드)

## 개발 블로그

0. [왜 이걸 만드나](docs/blog/00-why-this-project.md)
1. [solved.ac 클라이언트와 실패를 나누는 법](docs/blog/01-solvedac-client.md)
2. [아웃박스로 유실 막기](docs/blog/02-outbox.md)
2.5. [남은 중복 30건 없애기](docs/blog/02b-reconcile.md)
3. [밀린 풀이를 한 장만 읽으면 생기는 일](docs/blog/03-feed-backlog.md)
4. [한도를 우회하지 않고 늘리기](docs/blog/04-user-token.md)
5. [진짜로 kill -9 해도 알림이 하나씩만 갈까](docs/blog/05-process-kill.md)

## 한계

- 실사용자는 아직 없어요
- kill -9 테스트는 가짜 슬랙 기준이에요. 진짜 슬랙의 꼬리표 확인은 따로 5번 확인했어요
- 지연 숫자 일부는 시뮬레이션이에요. 백준 → solved.ac 반영 지연은 아직 안 쟀어요
- 진짜 solved.ac OAuth 연동은 코드와 테스트까지만 했고, 실제 계정 연동은 아직이에요
