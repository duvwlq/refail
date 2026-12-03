# Re:Fail 인증 수명주기와 보안 정책

## 1. 목적

Re:Fail은 짧은 수명의 JWT Access Token과 회전형 Refresh Token을 함께 사용한다. Access Token 탈취 영향을 줄이면서 사용자가 로그인 상태를 안전하게 이어가도록 하는 것이 목적이다.

## 2. 토큰 정책

| 구분 | 저장 위치 | 기본 유효시간 | 서버 저장 |
| --- | --- | ---: | --- |
| Access Token | 브라우저 `localStorage` | 15분 | 저장하지 않음 |
| Refresh Token | `HttpOnly` 쿠키 | 30일 | SHA-256 해시만 저장 |

- Access Token은 `Authorization: Bearer` 헤더에 사용한다.
- Refresh Token은 256비트 난수이며 JavaScript에서 읽을 수 없는 쿠키로 전달한다.
- 운영 환경에서는 Refresh 쿠키에 `Secure`를 적용한다.
- 쿠키는 `SameSite=Lax`, `Path=/api/v1/auth`로 제한한다.
- Refresh Token 원문, JWT, 비밀번호는 로그에 남기지 않는다.
- 운영 브라우저는 Caddy HTTPS 동일 출처의 `/api` 경로만 사용하므로 CORS와 쿠키 출처가 분리되지 않는다.

## 3. 발급과 회전 흐름

```mermaid
sequenceDiagram
    participant U as 사용자 브라우저
    participant A as 인증 API
    participant D as MySQL

    U->>A: 이메일·비밀번호 로그인
    A->>D: 사용자 상태 확인
    A->>D: Refresh Token 해시 저장
    A-->>U: Access Token + HttpOnly Refresh 쿠키
    U->>A: 만료된 Access Token으로 API 요청
    A-->>U: 401
    U->>A: POST /auth/refresh
    A->>D: 기존 토큰 행 비관적 잠금
    A->>D: 기존 토큰 폐기 + 새 토큰 해시 저장
    A-->>U: 새 Access Token + 회전된 Refresh 쿠키
    U->>A: 원래 API 요청 재시도
```

프론트엔드는 여러 요청이 동시에 `401`을 받아도 하나의 Refresh 요청만 보내는 single-flight 방식을 사용한다.

## 4. 재사용 탐지

- 정상 회전 직후 짧은 유예 구간에 같은 토큰이 다시 오면 중복 갱신으로 판단하고 `AUTH_005`를 반환한다.
- 유예 구간이 지난 폐기 토큰이 재사용되면 탈취 가능성으로 판단한다.
- 재사용이 탐지되면 같은 `familyId`의 활성 Refresh Token을 DB에서 폐기하고 `401/AUTH_007`을 반환한다. 다른 로그인에서 발급한 토큰 계열은 유지한다.
- 만료된 Refresh Token은 DB에 폐기를 기록한 뒤 `401/AUTH_006`을 반환한다.
- 사용자 제한 시 해당 사용자의 모든 활성 Refresh Token을 즉시 폐기한다.

유예 구간은 네트워크 중복 요청이 정상 세션까지 모두 폐기하는 것을 방지하기 위한 절충이다. 프론트엔드 single-flight와 서버의 비관적 잠금을 함께 사용해 유효한 토큰 흐름은 하나만 유지한다.

## 5. 로그아웃

`POST /api/v1/auth/logout`은 현재 Refresh Token을 폐기하고 브라우저 쿠키의 수명을 `0`으로 설정한다. Access Token은 서버에 저장하지 않으므로 남은 유효시간 동안 형식상 유효할 수 있지만, 보호 API의 현재 사용자 상태 검증과 15분의 짧은 만료시간으로 위험을 제한한다.

즉시 Access Token까지 폐기해야 하는 운영 요구가 생기면 토큰 버전 또는 짧은 TTL 차단 목록 도입을 검토한다.

## 6. 검증

- [AuthSessionIntegrationTest](src/test/java/com/fail/app/AuthSessionIntegrationTest.java)는 로그인, 해시 저장, 회전, 중복 갱신, 만료·로그아웃 이후 DB 폐기, 제한 사용자 정책을 검증한다.
- [MySqlCoreIntegrationTest](src/test/java/com/fail/app/MySqlCoreIntegrationTest.java)는 동시 갱신 후 활성 토큰이 1개인지, 유예 시간이 지난 토큰의 재사용을 HTTP 계층에서 거부한 뒤 해당 계열의 활성 토큰이 0개인지 검증한다.
- `JwtTokenProviderTest`: 서명과 issuer 검증
- `scripts/test-production-deployment.ps1`: 실제 HTTPS 프록시에서 Secure·HttpOnly·SameSite·Path, 회전과 로그아웃 폐기 검증

## 7. 환경 변수

| 변수 | 기본값 | 설명 |
| --- | --- | --- |
| `JWT_ACCESS_TOKEN_VALIDITY_SECONDS` | `900` | Access Token 유효시간 |
| `JWT_REFRESH_TOKEN_VALIDITY_SECONDS` | `2592000` | Refresh Token 유효시간 |
| `JWT_REFRESH_REUSE_GRACE_SECONDS` | `5` | 정상 중복 요청 유예시간 |
| `JWT_REFRESH_COOKIE_SECURE` | `true` | HTTPS 전용 쿠키 여부 |

로컬 HTTP 실행에서는 `JWT_REFRESH_COOKIE_SECURE=false`, 실제 HTTPS 운영 환경에서는 반드시 `true`를 사용한다.

운영 Compose는 Spring Boot 포트를 호스트에 공개하지 않고 Caddy만 접근하게 한다. 이 경계가 유지될 때만 전달 IP 헤더를 요청 제한에 사용한다.
