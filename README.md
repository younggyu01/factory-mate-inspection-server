# factory-mate-inspection-server

[![test](https://github.com/younggyu01/factory-mate-inspection-server/actions/workflows/test.yml/badge.svg)](https://github.com/younggyu01/factory-mate-inspection-server/actions/workflows/test.yml)

스마트글래스를 쓰는 작업자가 설비 점검 요청을 보내면, 이를 받아 MariaDB에 저장하는 Spring Boot API 서버입니다.
같은 요청이 네트워크 재시도 등으로 여러 번 도착해도 점검 건이 한 번만 생성되도록 `Idempotency-Key` 헤더로 중복을 막습니다.

- 개발 기간: 2026.04 ~ 2026.10
- 배경: 한이음 드림업 팀 프로젝트(5명)에서 제가 담당한 서버 부분만 분리해 2026-12에 공개했습니다.

## 담당 범위

이 저장소의 `backend-v2`는 제가 맡은 서버입니다.

- 점검 요청 API(`/api/v1/inspection-cases`)와 MariaDB 저장 계층(Flyway 마이그레이션, `JdbcClient` 기반 저장소)
- 멱등성 키 처리, 요청 검증, 오류 응답(`ProblemDetail`) 설계
- Spring Security 설정(HTTP Basic, CSRF, 세션)
- LSTM 분석 서버, 시뮬레이션 서버와 통신하는 HTTP 클라이언트와 응답 검증

LSTM 모델과 그 서빙 서버는 다른 팀원이 담당했습니다.
웹 화면, 시뮬레이션 어댑터와 워커, 스마트글래스(RV101)용 Android 앱은 이 저장소에 포함하지 않았습니다.

## 폴더 구성

```
.
├── backend-v2/               Spring Boot 서버 (Java 21, Gradle Wrapper 포함)
└── contracts/placement-v2/   배치 상태 검증 응답의 계약 테스트 픽스처 (합성 데이터)
```

`contracts/placement-v2`는 서버가 실행 중에 읽는 파일이 아닙니다. 테스트 전용 픽스처입니다.
`expected.json`은 각 케이스가 수락(ACCEPT)될지 거부(REJECT)될지를 정의하고, `cases/*.json`은 시뮬레이션 서버 응답 예시를 정상 케이스와 경계값·형식 오류 케이스로 나누어 담고 있습니다.
`backend-v2`의 테스트는 이 파일들을 상대경로 `../contracts/placement-v2`로 읽기 때문에, 두 폴더는 지금 위치 관계를 유지해야 합니다.
`cases/` 안에는 잘못된 UTF-8이나 CRLF처럼 의도적으로 깨뜨린 바이트가 있어서, `.gitattributes`로 줄바꿈 변환을 막아 두었습니다.

## 멱등성 키 처리 흐름

`POST /api/v1/inspection-cases`는 `Idempotency-Key` 헤더가 정확히 하나 있어야 받습니다. 키는 16~128자, `[A-Za-z0-9._:-]`만 허용합니다.
키는 인증된 사용자(owner)별로 구분합니다. 다른 사용자가 같은 키를 써도 서로 영향을 주지 않습니다.

1. **조회**: `(owner, Idempotency-Key)`로 기존 점검 건을 찾습니다.
   이미 있으면 새로 만들지 않고 4번으로 갑니다.
2. **저장**: 없으면 서버가 `caseId`(UUID)를 발급해 `INSERT`합니다.
   성공하면 `201 Created`와 `Location` 헤더를 돌려줍니다.
3. **유니크 제약**: 같은 키로 요청이 동시에 들어오면, 1번 조회는 둘 다 통과할 수 있습니다.
   이때 DB의 `UNIQUE (owner_principal, idempotency_key)` 제약 때문에 한쪽만 저장되고, 다른 쪽은 `DuplicateKeyException`이 납니다.
   진 쪽은 예외를 실패로 처리하지 않고, 이긴 요청이 저장한 행을 다시 조회해 4번으로 갑니다.
4. **재전송 응답**: 기존 건의 `equipmentId`가 이번 요청과 같으면, 저장된 건을 그대로 `200 OK`와 `Idempotent-Replayed: true` 헤더로 돌려줍니다.
   다르면 같은 키를 다른 요청에 재사용한 것으로 보고 `409 Conflict`(`IDEMPOTENCY_KEY_CONFLICT`)를 돌려줍니다.

키와 owner 비교가 대소문자나 끝 공백 때문에 어긋나지 않도록, 테이블은 바이너리 NO PAD collation을 씁니다(`V1__create_inspection_case.sql`).
시각은 `DATETIME(6)`에 맞춰 마이크로초 단위로 자르기 때문에, 처음 응답과 재전송 응답의 값이 같습니다.

## 주요 API

인증은 HTTP Basic입니다. `POST` 요청에는 CSRF 토큰이 필요합니다.
API 클라이언트는 `GET /api/v1/security/csrf`로 받은 `headerName`과 `token`을 같은 세션(쿠키)에서 헤더로 보내면 됩니다.

| 메서드와 경로 | 설명 |
|---|---|
| `POST /api/v1/inspection-cases` | 점검 요청을 생성합니다. 본문은 `{"equipmentId": "...", "correlationId": "..."}`(`correlationId`는 선택)이고 4096바이트 이하여야 합니다. 응답은 `201`(생성), `200` + `Idempotent-Replayed: true`(재전송), `400`(형식 오류), `409`(키 충돌), `415`(Content-Type 오류), `503`(저장소 비활성), `500`(저장 실패) 중 하나입니다. |
| `GET /api/v1/inspection-cases/{caseId}` | 점검 건을 조회합니다. 본인이 만든 건만 볼 수 있고, 다른 사용자의 건은 없는 건과 똑같이 `404`로 응답합니다. |
| `GET /api/v1/security/csrf` | CSRF 토큰을 발급합니다. |
| `POST`, `GET`, `DELETE /api/v1/integration/session` | 브라우저용 세션 로그인, 조회, 로그아웃입니다. |
| `POST /api/v1/demo/experiments/analyze` | 업로드한 CSV를 LSTM 분석 서버로 보내고 결과를 돌려줍니다(multipart). |
| `POST /api/v1/smart-glass/spindle-inspection-simulations` | 시뮬레이션 서버에 스핀들 점검 시뮬레이션을 요청합니다. 기본값은 꺼짐(`SIMULATION_ENABLED=false`)입니다. |
| `POST /api/v1/integration/placement-validations` | 시뮬레이션 서버에 배치 상태 검증을 요청합니다. 기본값은 꺼짐(`INTEGRATION_PLACEMENT_ENABLED=false`)입니다. |
| `GET /actuator/health` | 헬스 체크입니다. 인증 없이 호출할 수 있습니다. |

오류 응답은 `application/problem+json` 형식이고 `errorCode`가 들어 있습니다. DB 접속 정보나 예외 메시지는 응답에 넣지 않습니다.

## 실행 방법

요구 사항은 JDK 21과 MariaDB(테스트에서는 10.11 이미지를 사용)입니다.

점검 요청 저장 기능은 `persistence` 프로파일에서만 켜집니다.
프로파일 없이 실행하면 DataSource와 Flyway가 동작하지 않고, `/api/v1/inspection-cases`는 `503`으로 응답합니다.
DB 접속 정보는 설정 파일에 기본값을 두지 않았고, 환경변수로만 받습니다.

| 환경변수 | 용도 |
|---|---|
| `SPRING_PROFILES_ACTIVE=persistence` | 저장 기능 활성화. 시작할 때 Flyway가 `V1` 마이그레이션을 적용합니다. |
| `SPRING_DATASOURCE_URL` | 예: `jdbc:mariadb://127.0.0.1:3306/<db>` |
| `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | DB 계정 |
| `SPRING_SECURITY_USER_NAME`, `SPRING_SECURITY_USER_PASSWORD` | HTTP Basic 계정 |
| `SERVER_PORT`, `SERVER_ADDRESS` | 기본값 `8081`, `127.0.0.1` |
| `LSTM_BASE_URL` | LSTM 분석 서버 주소. 기본값 `http://127.0.0.1:8899` |
| `SIMULATION_ENABLED`, `SIMULATION_BASE_URL`, `SIMULATION_SERVICE_TOKEN` | 시뮬레이션 서버 연동 (선택) |
| `INTEGRATION_PLACEMENT_ENABLED`, `INTEGRATION_PLACEMENT_BASE_URL`, `INTEGRATION_PLACEMENT_SERVICE_TOKEN` | 배치 상태 검증 연동 (선택) |

```powershell
cd backend-v2
$env:SPRING_PROFILES_ACTIVE = "persistence"
$env:SPRING_DATASOURCE_URL = "jdbc:mariadb://127.0.0.1:3306/<db>"
$env:SPRING_DATASOURCE_USERNAME = "<user>"
$env:SPRING_DATASOURCE_PASSWORD = "<password>"
$env:SPRING_SECURITY_USER_NAME = "<user>"
$env:SPRING_SECURITY_USER_PASSWORD = "<password>"
.\gradlew.bat bootRun
```

DB나 마이그레이션에 문제가 있으면 서버는 시작 단계에서 바로 실패합니다.

## 테스트

```powershell
cd backend-v2
.\gradlew.bat test      # macOS/Linux: ./gradlew test
```

- **Docker 필요**: MariaDB 저장소 테스트와 재시작 테스트가 Testcontainers로 MariaDB 컨테이너를 띄웁니다. Docker가 실행 중이어야 합니다.
- **픽스처 위치**: `contracts/placement-v2`가 `backend-v2`와 같은 상위 폴더에 있어야 합니다.

**실제 실행 결과 (2026-12-18, Windows 11 + Docker Desktop)**

| 전체 | 통과 | 실패 | 건너뜀 |
|---|---|---|---|
| 620 | 611 | 0 | 9 |

건너뛴 9개는 실제 외부 서버가 떠 있어야 하는 Live 테스트입니다. 환경변수를 켰을 때만 실행됩니다.

- `LstmRestClientLiveTest` 2개: `LSTM_LIVE_TEST=true`
- `SimulationRestClientLiveTest` 5개: `RUN_SIMULATION_ADAPTER_LIVE_TESTS=true`
- `PlacementValidationRestClientLiveTest` 2개: `RUN_PLACEMENT_V2_ADAPTER_LIVE_TESTS=true`

멱등성 흐름은 다음 테스트로 확인합니다.

- `InspectionCaseServiceTest`: 메모리 저장소로 조회, 저장, 경합, 충돌 분기를 확인합니다.
- `InspectionCaseMariaDbTest`: 실제 MariaDB에서 유니크 제약과 동시 요청을 확인합니다.
- `InspectionCaseRestartTest`: 서버를 재시작한 뒤에도 같은 키로 보낸 요청이 재전송 응답을 받는지 확인합니다.

## 포함하지 않은 것과 확인하지 않은 범위

- **포함하지 않은 것**: 웹 화면(정적 UI), LSTM 분석 서버, 시뮬레이션 어댑터와 워커, 스마트글래스용 Android 앱.
  코드에는 `/ui` 경로 처리(`UiEntryController`, 보안 설정의 `/ui/**` 허용)가 남아 있지만, 화면 파일이 없어서 이 저장소만으로는 `404`가 납니다.
- **LSTM·시뮬레이션 연동**: 프로젝트 기간에는 LSTM 분석 서버, 시뮬레이션 어댑터와 실제로 연결해 확인했습니다. 이번에 공개하면서 다시 실행하지는 않았습니다. 위 Live 테스트 9개는 건너뛴 상태이고, 이번에 확인한 것은 Mock 서버와 로컬 HTTP 서버를 쓴 테스트까지입니다.
- **`bootRun` 수동 실행**: 실제 MariaDB에 붙여 `bootRun`으로 띄워 보는 것은 이번에 하지 않았습니다.
  `persistence` 프로파일 기동, Flyway 적용, 재시작 후 조회는 Testcontainers 기반 테스트로만 확인했습니다.
- **확인하지 않은 환경**: 운영 배포, HTTPS, 성능·부하, 여러 서버 인스턴스.
- **패키지명**: 팀 프로젝트 당시의 `com.hanium.smartglass`를 그대로 두었습니다.
