# TODO

## PR #5

### 1. 반영한 리뷰 스레드를 resolve 한다

- [ ] 동시 재시도(사용자별 락), 지원하지 않는 변경 거부, 검증 실패 400, `/join` 의 null 이름 400 스레드를 resolve 한다.
- [ ] `User.setDefaultGym` 스레드는 메서드를 지웠다고 답하고 resolve 한다. 기본 헬스장 설정은 나중에 구현한다.

## 이후

### 2. 한 operation 에서 같은 리소스를 두 번 바꾸면 400 으로 거부한다

- [ ] DB 를 조회하기 전에 `(resourceType, resourceId)` 중복을 검사해 `InvalidRequestException` 을 던진다.

현재 같은 `resourceId` 로 CREATE 가 두 번 오면 DB 에 행이 없으므로 `findConflicts` 를 통과한다. `apply` 의 두 번째 `save` 에서 같은 ID 의 엔티티가 이미 영속성 컨텍스트에 있어 예외가 나고, 공통 handler 가 500 으로 응답한다.

- 거부하는 이유: 뒤의 변경이 같은 operation 안에서 앞의 변경이 만든 버전을 `baseVersion` 으로 가리키게 되어 충돌 검사가 복잡해진다. 결과 `resources` 에 같은 리소스가 두 번 담기는 문제도 있다. 클라이언트가 한 리소스의 변경을 하나로 합쳐 보내야 한다.
- 범위: CREATE 끼리만이 아니라 UPDATE, DELETE 가 추가된 뒤에도 같은 리소스가 두 번 나오면 거부한다.
- UPDATE 의 현재 동작: 같은 Program 의 UPDATE 두 개가 모두 `baseVersion` 0 으로 오면, 충돌 검사 시점에는 둘 다 현재 버전과 같아 통과하고 둘 다 반영되어 버전이 2 가 된다.
- 선례: Supabase 구현은 `resourceType:resourceId` 쌍의 중복을 세어 `Push operation contains a duplicate resource` 로 거부했다 (`../LiftCode/supabase/migrations/20260929000200_create_sync_api.sql` 938-943행).

### 3. pull 을 구현할 때 락을 정한다

- [ ] pull 도 사용자 단위 락을 잡을지 정한다.

push 는 사용자 행을 잠가 같은 사용자의 push 를 직렬화한다. `sequence` 는 IDENTITY 라 발급 순서와 커밋 순서가 다를 수 있는데, 같은 사용자의 push 가 직렬화되므로 그 사용자의 sequence 는 커밋 순서대로 보인다. Supabase 는 pull 에서도 같은 락을 공유 모드로 잡았다 (같은 파일 1092행). pull 을 구현할 때 그 이유를 확인한다.

### 4. `ErrorCode` 를 세분화한다

- [ ] 예외 처리를 공부한 뒤(`study/05-spring-exception-handling.md`), 클라이언트가 다르게 행동해야 하는 상황마다 코드를 나눈다.

지금은 4xx 가 모두 `INVALID_REQUEST`, 5xx 가 모두 `INTERNAL_ERROR` 라서 `code` 가 상태 코드 이상의 정보를 주지 못한다. 예를 들어 지원하지 않는 변경은 서버가 업데이트되면 성공할 수 있어 클라이언트가 operation 을 보관해야 하고, 값이 잘못된 요청은 다시 보내도 실패하므로 클라이언트 버그로 보고해야 한다. 지금은 둘 다 400 과 `INVALID_REQUEST` 다. `ProblemDetail` 로 바꿀지도 이때 정한다.

### 5. 사용자 없음의 상태 코드를 정한다

- [ ] 인증을 붙일 때 사용자가 없으면 401 과 404 중 무엇으로 응답할지 정한다.

지금은 `SyncService.push` 가 `IllegalStateException` 을 던져 500 이 된다.

### 6. 오래된 HTML 명세를 고친다

- [ ] `docs/sync-push-program-workout-create.html` 을 지금 규칙에 맞춘다.

생성 요청의 `baseVersion` 을 0 으로, 첫 버전을 1 로 설명한다. 지금은 생성 요청의 `baseVersion` 이 null 이고 첫 버전은 0 이다.

### 7. Program 이름의 길이와 공백을 검사한다

- [ ] CREATE 와 UPDATE 에서 이름이 공백뿐이거나 50자를 넘으면 400 으로 거부한다.

DB 에는 `programs_name_check` (`length(trim(name))` 이 1 이상 50 이하) 제약이 있지만 서버에는 같은 검사가 없다. 그래서 `""` 나 51자 이름은 Jackson 과 생성자를 통과해 DB 에서 거부되고, 공통 handler 가 500 으로 응답할 것으로 본다 (실행해 확인하지는 않았다).

### 8. 현재 값과 같은 값으로 UPDATE 하면 어떻게 할지 정한다

- [ ] 거부할지, 버전을 강제로 올릴지, 지금처럼 둘지 정한다.

`{"name": "Original"}` 처럼 현재 값과 같은 값을 보내면 Hibernate 가 변경을 감지하지 못해 버전이 오르지 않는다. 그런데 change log 에는 같은 버전의 UPDATE 가 남는다.

### 9. 없는 Program 을 UPDATE 할 때의 응답을 정한다

- [ ] 지금처럼 400 으로 둘지, `CONFLICT` 로 바꿀지 정한다.

Supabase 구현은 "서버에 없음" 을 버전 0 으로 표현했지만, 지금은 0 이 첫 실제 버전이다. `docs/sync-push-program-update.md` 의 Undecided 에도 있다.

### 10. DELETE 를 구현할 때 `parseChanges` 의 `default` 를 바꾼다

- [ ] `SyncService.parseChanges` 의 switch 에서 지원하지 않는 변경을 거부하는 `default` 를 DELETE 분기로 바꾼다.

`default` 는 DELETE 가 조용히 APPLIED 되지 않도록 막아 둔 것이다. 이때 switch 를 값을 돌려주는 switch 식으로 바꾸면, 변경 종류가 늘어날 때 컴파일러가 처리하지 않은 종류를 알려준다.

### 11. 클라이언트가 재시작을 Program UPDATE 로 보내게 한다

- [ ] 재시작할 때 `progressStartedAt` 만 담은 PROGRAM UPDATE 를 보내도록 클라이언트를 바꾼다.

지금 클라이언트(`../LiftCode/src/domains/program/schedule/restart-program.ts`)는 재시작을 `program_run` CREATE, 이전 run 의 `endedAt` UPDATE, `program_state` UPDATE 세 변경으로 보낸다. 서버에는 `program_runs` 가 없고 `programs.progress_started_at` 하나로 표현한다. 활성 프로그램 지정(`users.program_id`)의 동기화 방식도 따로 정해야 한다.
