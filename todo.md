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

### 7. 클라이언트가 재시작을 Program UPDATE 로 보내게 한다

- [ ] 재시작할 때 `progressStartedAt` 만 담은 PROGRAM UPDATE 를 보내도록 클라이언트를 바꾼다.

지금 클라이언트(`../LiftCode/src/domains/program/schedule/restart-program.ts`)는 재시작을 `program_run` CREATE, 이전 run 의 `endedAt` UPDATE, `program_state` UPDATE 세 변경으로 보낸다. 서버에는 `program_runs` 가 없고 `programs.progress_started_at` 하나로 표현한다. 활성 프로그램 지정(`users.program_id`)의 동기화 방식도 따로 정해야 한다(9번).

### 8. pull 이 DELETE 항목을 돌려주게 한다

- [ ] pull 을 구현할 때 change log 의 DELETE 항목을 다른 변경과 함께 돌려준다.

삭제는 툼스톤 없이 change log 에만 남긴다(`docs/sync-push-program-delete.html`). 다른 기기는 pull 로 DELETE 를 받아 프로그램을 지우고, 보내지 않은 자기 변경을 버린다. 삭제된 프로그램에 대한 push 는 400 이 되고, 다음 sync 의 pull 이 DELETE 를 전달해야 회복된다. 나중에 change log 를 지울 때는 활성 기기가 모두 받은 항목만 지우고, 그보다 뒤처진 기기는 initial sync 로 스냅샷을 다시 받게 한다. Supabase 는 최근 90일 안에 활동한 기기만 기준으로 삼았다.

### 9. 선택된 프로그램을 지울 때 선택을 비운다

- [ ] 프로그램 선택을 동기화할 때, 선택된 프로그램을 지우면 `users.program_id` 를 어떻게 비울지 정한다.

`users.program_id` 는 `ON DELETE` 동작이 없는 FK 라서 선택된 프로그램을 지우면 FK 위반으로 500 이 난다. 지금은 선택을 설정하는 코드가 없어 생기지 않는다. 서비스에서 비우는 방법과 `ON DELETE SET NULL` 이 있다. `ON DELETE SET NULL` 은 DB 가 행을 바꾸므로 User 의 버전이 오르지 않는다. `User.defaultGym` 의 TODO 가 서비스에서 비우기로 한 것도 같은 이유다.
