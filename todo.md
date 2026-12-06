# TODO

## PR #5

### 1. 반영한 리뷰 스레드를 resolve 한다

- [ ] 동시 재시도(사용자별 락), 지원하지 않는 변경 거부, 검증 실패 400, `/join` 의 null 이름 400 스레드를 resolve 한다.
- [ ] `User.setDefaultGym` 스레드는 메서드를 지웠다고 답하고 resolve 한다. 기본 헬스장 설정은 나중에 구현한다.

## 이후

### 2. pull 을 구현할 때 락을 정한다

- [ ] pull 도 사용자 단위 락을 잡을지 정한다.

push 는 사용자 행을 잠가 같은 사용자의 push 를 직렬화한다. `sequence` 는 IDENTITY 라 발급 순서와 커밋 순서가 다를 수 있는데, 같은 사용자의 push 가 직렬화되므로 그 사용자의 sequence 는 커밋 순서대로 보인다. Supabase 는 pull 에서도 같은 락을 공유 모드로 잡았다 (같은 파일 1092행). pull 을 구현할 때 그 이유를 확인한다.

### 3. `ErrorCode` 를 세분화한다

- [ ] 예외 처리를 공부한 뒤(`study/05-spring-exception-handling.md`), 클라이언트가 다르게 행동해야 하는 상황마다 코드를 나눈다.

지금은 4xx 가 모두 `INVALID_REQUEST`, 5xx 가 모두 `INTERNAL_ERROR` 라서 `code` 가 상태 코드 이상의 정보를 주지 못한다. 예를 들어 지원하지 않는 변경은 서버가 업데이트되면 성공할 수 있어 클라이언트가 operation 을 보관해야 하고, 값이 잘못된 요청은 다시 보내도 실패하므로 클라이언트 버그로 보고해야 한다. 지금은 둘 다 400 과 `INVALID_REQUEST` 다. `ProblemDetail` 로 바꿀지도 이때 정한다.

### 4. 사용자 없음의 상태 코드를 정한다

- [ ] 인증을 붙일 때 사용자가 없으면 401 과 404 중 무엇으로 응답할지 정한다.

지금은 `SyncService.push` 가 `IllegalStateException` 을 던져 500 이 된다.

### 5. 오래된 HTML 명세를 고친다

- [ ] `docs/sync-push-program-workout-create.html` 을 지금 규칙에 맞춘다.

생성 요청의 `baseVersion` 을 0 으로, 첫 버전을 1 로 설명한다. 지금은 생성 요청의 `baseVersion` 이 null 이고 첫 버전은 0 이다.

### 6. 현재 값과 같은 값으로 UPDATE 하면 어떻게 할지 정한다

- [ ] 거부할지, 버전을 강제로 올릴지, 지금처럼 둘지 정한다.

`{"name": "Original"}` 처럼 현재 값과 같은 값을 보내면 Hibernate 가 변경을 감지하지 못해 버전이 오르지 않는다. 그런데 change log 에는 같은 버전의 UPDATE 가 남는다.

### 7. 없는 Program 을 UPDATE 할 때의 응답을 정한다

- [ ] 지금처럼 400 으로 둘지, `CONFLICT` 로 바꿀지 정한다.

Supabase 구현은 "서버에 없음" 을 버전 0 으로 표현했지만, 지금은 0 이 첫 실제 버전이다. `docs/sync-push-program-update.md` 의 Undecided 에도 있다.

### 8. DELETE 를 구현할 때 `parseChanges` 의 `case null, default` 를 바꾼다

- [ ] `SyncService.parseChanges` 의 switch 에서 지원하지 않는 변경을 거부하는 `case null, default` 앞에 DELETE 분기를 추가한다.

`default` 는 DELETE 가 조용히 APPLIED 되지 않도록 막아 둔 것이고, `case null` 은 변경 종류가 없는 요청을 400 으로 거부한다. switch 는 null 이 오면 `default` 로 가지 않고 NPE 를 던지기 때문이다. 이때 switch 를 값을 돌려주는 switch 식으로 바꾸면, 변경 종류가 늘어날 때 컴파일러가 처리하지 않은 종류를 알려준다.

### 9. 클라이언트가 재시작을 Program UPDATE 로 보내게 한다

- [ ] 재시작할 때 `progressStartedAt` 만 담은 PROGRAM UPDATE 를 보내도록 클라이언트를 바꾼다.

지금 클라이언트(`../LiftCode/src/domains/program/schedule/restart-program.ts`)는 재시작을 `program_run` CREATE, 이전 run 의 `endedAt` UPDATE, `program_state` UPDATE 세 변경으로 보낸다. 서버에는 `program_runs` 가 없고 `programs.progress_started_at` 하나로 표현한다. 활성 프로그램 지정(`users.program_id`)의 동기화 방식도 따로 정해야 한다.
