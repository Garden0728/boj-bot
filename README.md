# boj-bot

백준 문제를 풀면 슬랙에 알림을 보내는 봇.
**서버를 kill -9로 20번 죽여도 알림 유실 0, 중복 0.** CI가 커밋마다 확인해요.

[![ci](https://github.com/Garden0728/boj-bot/actions/workflows/ci.yml/badge.svg)](https://github.com/Garden0728/boj-bot/actions/workflows/ci.yml)

![실험으로 줄인 숫자](docs/images/results.svg)

<!-- GIF: 대시보드 장애 주입 → 회복 (추가 예정) -->

## 지연

![알림 지연 p99](docs/images/latency.svg)
![호출 수](docs/images/calls.svg)

- 사용자 토큰: 공유 한도를 피해서 p99 **274.1 → 39.5초**
- 시간 지역성: p99는 그대로, 호출은 **73% 감소**

## 장애 테스트

![kill -9](docs/images/kill9.svg)

서버 jar를 별도 프로세스로 띄우고 SIGKILL 20번. GitHub Actions에서 매번 돌아요.

## 구조

```
solved.ac ─▶ 수집기 ─▶ MariaDB (풀이 + 아웃박스, 한 트랜잭션) ─▶ 발송기 ─▶ Slack
                                                     SENDING이면 슬랙 기록 먼저 확인
```

| 결정 | 이유 |
|---|---|
| 아웃박스 | DB와 슬랙은 한 트랜잭션으로 못 묶음 |
| 보내기 전 슬랙 확인 | 슬랙엔 멱등 키가 없음 |
| 사용자 토큰 | 한도 우회 대신 제공자가 의도한 방법 |
| Kafka 안 씀 | 서버 한 대, 받는 곳 하나 |

## 실행

```bash
./gradlew test        # 테스트 + 실험 (Testcontainers)
./gradlew chaosTest   # kill -9 장애 테스트
./gradlew bootRun --args='--spring.profiles.active=local,demo'   # 데모 서버
cd web && npm install && npm run dev                              # 대시보드 :5173
```

Java 21 · Spring Boot 4.1 · MariaDB · Redis · Testcontainers · WireMock · GitHub Actions

## 더 보기

- 측정 기록: [docs/records](docs/records/README.md)
- 블로그: [0 왜](docs/blog/00-why-this-project.md) · [1 클라이언트](docs/blog/01-solvedac-client.md) · [2 아웃박스](docs/blog/02-outbox.md) · [2.5 중복](docs/blog/02b-reconcile.md) · [3 페이지](docs/blog/03-feed-backlog.md) · [4 토큰](docs/blog/04-user-token.md) · [5 kill -9](docs/blog/05-process-kill.md)
- 한계: 실사용자 없음 · kill -9는 가짜 슬랙 기준 · 지연 일부는 시뮬레이션
