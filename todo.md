# TODO

## PR #5

### 1. 반영한 리뷰 스레드를 resolve 한다

- [ ] 동시 재시도(사용자별 락), 지원하지 않는 변경 거부, 검증 실패 400, `/join` 의 null 이름 400 스레드를 resolve 한다.
- [ ] `User.setDefaultGym` 스레드는 메서드를 지웠다고 답하고 resolve 한다. 기본 헬스장 설정은 나중에 구현한다.

## 이후

### 2. `ErrorCode` 를 세분화한다

- [ ] 예외 처리를 공부한 뒤(`study/05-spring-exception-handling.md`), 클라이언트가 다르게 행동해야 하는 상황마다 코드를 나눈다.

지금은 4xx 가 모두 `INVALID_REQUEST`, 5xx 가 모두 `INTERNAL_ERROR` 라서 `code` 가 상태 코드 이상의 정보를 주지 못한다. 예를 들어 지원하지 않는 변경은 서버가 업데이트되면 성공할 수 있어 클라이언트가 operation 을 보관해야 하고, 값이 잘못된 요청은 다시 보내도 실패하므로 클라이언트 버그로 보고해야 한다. 지금은 둘 다 400 과 `INVALID_REQUEST` 다. `ProblemDetail` 로 바꿀지도 이때 정한다.

### 3. 사용자 없음의 상태 코드를 정한다

- [ ] 인증을 붙일 때 사용자가 없으면 401 과 404 중 무엇으로 응답할지 정한다.

지금은 `SyncService.push` 가 `IllegalStateException` 을 던져 500 이 된다.

### 4. 오래된 HTML 명세를 고친다

- [ ] `docs/sync-push-program-workout-create.html` 을 지금 규칙에 맞춘다.

생성 요청의 `baseVersion` 을 0 으로, 첫 버전을 1 로 설명한다. 지금은 생성 요청의 `baseVersion` 이 null 이고 첫 버전은 0 이다.

### 5. 현재 값과 같은 값으로 UPDATE 하면 어떻게 할지 정한다

- [ ] 거부할지, 버전을 강제로 올릴지, 지금처럼 둘지 정한다.

`{"name": "Original"}` 처럼 현재 값과 같은 값을 보내면 Hibernate 가 변경을 감지하지 못해 버전이 오르지 않는다. 그런데 change log 에는 같은 버전의 UPDATE 가 남는다.

### 6. 클라이언트가 재시작을 Program UPDATE 로 보내게 한다

- [ ] 재시작할 때 `progressStartedAt` 만 담은 PROGRAM UPDATE 를 보내도록 클라이언트를 바꾼다.

지금 클라이언트(`../LiftCode/src/domains/program/schedule/restart-program.ts`)는 재시작을 `program_run` CREATE, 이전 run 의 `endedAt` UPDATE, `program_state` UPDATE 세 변경으로 보낸다. 서버에는 `program_runs` 가 없고 `programs.progress_started_at` 하나로 표현한다. 활성 프로그램 지정(`users.program_id`)의 동기화 방식도 따로 정해야 한다(7번).

### 7. 선택된 프로그램을 지울 때 선택을 비운다

- [ ] 프로그램 선택을 동기화할 때, 선택된 프로그램을 지우면 `users.program_id` 를 어떻게 비울지 정한다.

`users.program_id` 는 `ON DELETE` 동작이 없는 FK 라서 선택된 프로그램을 지우면 FK 위반으로 500 이 난다. 지금은 선택을 설정하는 코드가 없어 생기지 않는다. 서비스에서 비우는 방법과 `ON DELETE SET NULL` 이 있다. `ON DELETE SET NULL` 은 DB 가 행을 바꾸므로 User 의 버전이 오르지 않는다. `User.defaultGym` 의 TODO 가 서비스에서 비우기로 한 것도 같은 이유다.

### 8. 삭제된 ID 로 다시 CREATE 하면 어떻게 할지 정한다

- [ ] 거부할지(400 또는 CONFLICT), 지금처럼 다시 만들지 정한다.

삭제는 툼스톤을 남기지 않아 행이 사라지므로, 같은 ID 로 CREATE 가 오면 새 프로그램으로 반영된다. change log 에는 이미 더 높은 버전의 DELETE 가 있는데 다시 만든 프로그램은 버전 0 에서 시작해 버전이 거꾸로 간다. 클라이언트는 무작위 UUID 를 쓰므로 클라이언트 버그일 때만 생긴다. 막으려면 "이 ID 가 삭제된 적 있는가"를 change log 에서 찾아야 하는데, 변경 목록이 JSON 컬럼이라 인덱스로 찾기 어렵고 change log 를 지운 뒤에는 기록도 남지 않는다 (`docs/sync-push-program-workout-create.html`).

### 9. change log 를 정리할 기준을 정한다

- [ ] change log 를 지울 때 어떤 항목까지 지울지, 뒤처진 기기를 어떻게 처리할지 정한다.

활성 기기가 모두 받은 항목만 지우고, 그보다 뒤처진 기기는 initial sync 로 스냅샷을 다시 받게 한다. 기기마다 받은 지점은 pull 이 `sync_device_states.last_pulled_sequence` 에 기록하고, `last_seen_at` 으로 오래 쓰지 않은 기기를 기준에서 뺀다. Supabase 는 최근 90일 안에 활동한 기기만 기준으로 삼았다. 정리하면 pull 의 "커서가 마지막 sequence 보다 앞선다" 검사가 틀려진다. 지금은 남은 로그의 `max(sequence)` 와 비교하므로, 로그를 모두 지운 사용자는 0 이 되어 정상 커서를 거부한다. 정리할 때 사용자의 마지막 sequence 를 따로 기록해야 한다.

### 10. 아이템이 있는 프로그램의 삭제를 정한다

- [ ] 아이템 삭제를 구현할 때, 프로그램을 지우면 아이템을 어떻게 지울지 정한다.

`program_items.program_id` 는 `ON DELETE` 동작이 없는 FK 라서, 아이템이 하나라도 있는 프로그램을 PROGRAM DELETE 로 지우면 FK 위반으로 500 이 난다. 클라이언트가 아이템마다 PROGRAM_ITEM DELETE 를 보내는 방법과 서버가 아이템을 지우며 DELETE 를 기록하는 방법이 있다. 서버가 기록 없이 지우면, 그 아이템의 CREATE 가 들어 있는 구간을 pull 할 때 `SyncService.readResources` 가 행도 DELETE 도 찾지 못해 500 이 난다.

### 11. 삭제의 적용 순서를 정한다

- [ ] 한 operation 의 변경을 적용하는 순서를 change kind 별로 나눈다.

`SyncService` 는 `SyncResourceType` 선언 순서대로, 부모를 자식보다 먼저 적용한다. 생성과 수정에는 맞지만 삭제는 자식을 먼저 지워야 FK 에 걸리지 않는다. `USER` 도 선언은 맨 앞이지만 선택한 헬스장, 프로그램, 워크아웃을 참조하므로, USER 동기화를 붙일 때 순서를 다시 본다.

### 12. sortKey 가 겹친 push 를 어떻게 풀지 정한다

- [ ] 실제로 겹침이 생기면, 400 대신 다른 처리가 필요한지 정한다.

같은 프로그램에 이미 있는 sortKey 로 아이템을 만들면 400 으로 push 전체를 거부한다. 클라이언트는 같은 operation 을 계속 다시 보내므로 큐가 거기서 멈춘다. 클라이언트가 이웃 키 사이의 무작위 지점으로 키를 만들면(`SCHEMA_CHANGES.md`) 거의 생기지 않는다.

### 13. 아이템에 워크아웃을 연결한다

- [ ] 워크아웃 동기화를 만들 때 PROGRAM_ITEM 에 `workoutId` 를 추가한다.

휴식일 아이템은 워크아웃이 없다. `SyncValuesReader.readAll` 은 null 값을 거부하므로 휴식일을 어떻게 보낼지 함께 정한다. 워크아웃 참조는 프로그램 참조처럼 적용할 때 확인한다. `WORKOUT` 은 이미 `PROGRAM_ITEM` 보다 앞에 선언돼 있다.
