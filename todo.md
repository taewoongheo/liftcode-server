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

지금 클라이언트(`../LiftCode/src/domains/program/schedule/restart-program.ts`)는 재시작을 `program_run` CREATE, 이전 run 의 `endedAt` UPDATE, `program_state` UPDATE 세 변경으로 보낸다. 서버에는 `program_runs` 가 없고 `programs.progress_started_at` 하나로 표현한다. 활성 프로그램 지정은 PROGRAM_SELECTION 으로 보낸다(7번).

### 7. 선택된 프로그램을 지울 때 선택을 비운다

- [x] 선택을 `users` 에서 `program_selections` 와 `gym_selections` 로 옮기고 PROGRAM_SELECTION, GYM_SELECTION 으로 동기화했다(`docs/sync-push-selection.md`). 선택된 프로그램이나 헬스장을 지우면 `ON DELETE SET NULL` 이 선택을 비운다.

선택 행을 함께 지우지 않고 비우는 이유는, 선택이 다른 프로그램으로 옮겨 갈 수 있기 때문이다. 행을 지우면 오프라인에서 다른 프로그램을 고른 기기의 UPDATE 가 없는 행을 가리켜 계속 400 을 받는다. 선택의 버전은 오르지 않는다. 다른 기기도 프로그램의 DELETE 를 받으면 자기 선택을 비우므로 어긋나지 않는다.

### 8. 삭제된 ID 로 다시 CREATE 하면 어떻게 할지 정한다

- [ ] 거부할지(400 또는 CONFLICT), 지금처럼 다시 만들지 정한다.

삭제는 툼스톤을 남기지 않아 행이 사라지므로, 같은 ID 로 CREATE 가 오면 새 프로그램으로 반영된다. change log 에는 이미 더 높은 버전의 DELETE 가 있는데 다시 만든 프로그램은 버전 0 에서 시작해 버전이 거꾸로 간다. 클라이언트는 무작위 UUID 를 쓰므로 클라이언트 버그일 때만 생긴다. 막으려면 "이 ID 가 삭제된 적 있는가"를 change log 에서 찾아야 하는데, 변경 목록이 JSON 컬럼이라 인덱스로 찾기 어렵고 change log 를 지운 뒤에는 기록도 남지 않는다 (`docs/sync-push-program-workout-create.html`).

### 9. change log 를 정리할 기준을 정한다

- [x] change log 를 지울 때 어떤 항목까지 지울지, 뒤처진 기기를 어떻게 처리할지 정한다.

pull 이 30일 지난 항목의 값을 비운다. 항목 자체는 push 재시도를 알아보는 기록이라 남긴다. 기기마다 받은 지점은 따지지 않고, 어디까지 비웠는지를 `users.pruned_sequence` 에 기록한다. 커서가 그보다 앞인 기기는 400 으로 거부해 첫 동기화를 다시 하게 한다(`docs/sync-change-log-retention.md`).

- [ ] (앱, 서버 출시 전에) 커서가 거부되면 첫 동기화 전에 밀린 변경을 먼저 push 한다. 지금은 보내지 못한 변경을 버린다.

### 10. 삭제의 적용 순서를 정한다

- [x] 한 operation 에서 부모 DELETE 가 먼저 지운 자식의 변경은 건너뛴다. 순서를 change kind 별로 나누면 초기화 뒤 같은 키로 다시 만드는 operation(DELETE 뒤 CREATE)이 unique 에 걸려서, 순서는 그대로 두었다.

`SyncService` 는 `SyncResourceType` 선언 순서대로, 부모를 자식보다 먼저 적용한다. 프로그램 아이템은 DB 가 프로그램과 함께 지우므로(`ON DELETE CASCADE`) 프로그램 삭제는 FK 에 걸리지 않는다. 다만 한 operation 에 PROGRAM DELETE 와 그 프로그램의 PROGRAM_ITEM DELETE 가 함께 오면, 프로그램을 먼저 지운 뒤 아이템을 지우다 `DataIntegrityViolationException` 으로 500 이 난다. 워크아웃도 프로그램이나 아이템과 함께 지워지므로 PROGRAM DELETE 나 PROGRAM_ITEM DELETE 가 WORKOUT DELETE 와 함께 와도 같다. 지금 클라이언트는 프로그램을 지울 때 WORKOUT DELETE 를 함께 보내지만, 부모 DELETE 만 보내기로 했다(`SCHEMA_CHANGES.md`). 이 조합은 이제 건너뛴다. `findConflicts` 가 apply 전에 자식이 있음을 확인했으므로, apply 할 때 없으면 같은 operation 의 부모 DELETE 가 지운 것이다. CREATE 는 apply 전에 부모가 있었는지(`StoredParents`)로 처음부터 없던 부모(400)와 구분한다. 선택한 헬스장과 프로그램은 `USER` 가 아니라 별도 자원으로 만들어서 이 순서를 그대로 따른다(7번).

### 11. sortKey 가 겹친 push 를 어떻게 풀지 정한다

- [x] 실제로 겹침이 생기면, 400 대신 다른 처리가 필요한지 정한다.

다른 기기가 먼저 쓴 sortKey 와 겹치면 그 키를 가진 자원에 CONFLICT 로 응답하고, 그 operation 은 아무것도 적용하지 않는다. 클라이언트는 pull 해서 합칠 때 키를 새로 만들어야 한다(`SCHEMA_CHANGES.md` 의 "Conflicts"). 한 operation 안에서 스스로 겹치면 여전히 400 이다.

### 12. 워크아웃을 동기화한다

- [x] WORKOUT_SET 을 자원으로 만든다. WORKOUT 의 생성, 이름 수정, 삭제(`docs/sync-push-workout-create.md`, `sync-push-workout-update.md`, `sync-push-workout-delete.md`), WORKOUT_EXERCISE 의 생성, 수정, 삭제(`docs/sync-push-workout-exercise-create.md`, `-update.md`, `-delete.md`), WORKOUT_SET 의 생성, 수정, 삭제(`docs/sync-push-workout-set-create.md`, `-update.md`, `-delete.md`)를 만들었다.
- [ ] 서버의 운동 카탈로그(`src/main/resources/exercise-catalog.json`)를 앱 카탈로그에서 만드는 도구를 둔다. 지금은 앱의 `exerciseDefinitions` 와 `getExerciseTrackingType` 으로 한 번 뽑아 넣었다. 앱에 운동을 추가하면 서버를 먼저 배포해야 한다.

FK 를 `workouts.program_item_id`(unique, not null)로 옮겼다. 아이템이 워크아웃을 모르므로 PROGRAM_ITEM 에는 `workoutId` 가 없고, 휴식일은 워크아웃 행이 없는 아이템이다. 프로그램을 지우면 아이템, 워크아웃, 운동, 세트가 DB cascade 로 함께 지워진다. 워크아웃은 적용할 때 자기 아이템을 확인하므로, `SyncResourceType` 에서 `WORKOUT`, `WORKOUT_EXERCISE`, `WORKOUT_SET` 을 `PROGRAM_ITEM` 뒤로 옮겼다. 단일 워크아웃은 아직 다루지 않는다. 허용할 때 `program_item_id` 의 not null 을 풀거나 단일 워크아웃을 감싸는 프로그램을 둔다.

### 13. 헬스장을 동기화한다

- [x] GYM 과 GYM_EQUIPMENT_WEIGHT_SETTING 을 따로 자원으로 만들었다(`docs/sync-push-gym.md`, `docs/sync-push-gym-equipment-weight-setting.md`). 모든 자원이 무작위 ID 를 쓰고, 키가 겹치면 CONFLICT 로 응답한다. 운동 노트도 이 방식으로 바꿨다.
- [ ] 서버의 장비 카탈로그(`src/main/resources/equipment-catalog.json`)도 12 의 도구로 앱 카탈로그에서 만든다. 지금은 앱의 `equipment-catalog.ts` 에서 한 번 뽑아 넣었다.
- [x] 기본 헬스장을 GYM_SELECTION 으로 동기화한다. 선택된 헬스장을 지우면 DB 가 선택을 비운다(7 과 같은 방식).
- [x] 워밍업을 동기화할 때 사용자 기본값의 ID 를 정한다. 기본값도 무작위 ID 를 쓰고, 사용자당 하나는 충돌 검사와 DB unique 로 지킨다(15). `id = user_id` 에 초기화를 삭제로 하면 지우고 다시 만든 기본값이 같은 ID 를 버전 0 으로 다시 써서, 오래된 변경이 버전 검사를 통과한다.

### 14. 운동 기록을 동기화한다

- [x] WORKOUT_LOG 를 운동과 세트를 담은 자원 하나로 만들었다(`docs/sync-push-workout-log.md`). 생성만 받고, 버전은 늘 0 이다. 사용자를 지우면 기록이 함께 지워진다.
- [x] 휴식일 완료를 REST_LOG 로 동기화했다(`docs/sync-push-rest-log.md`). 완료 시각과 프로그램 정보만 받고, 시작 시각은 없다.
- [ ] 클라이언트가 휴식일 완료를 PROGRAM_RUN 의 `restCompletions` 대신 REST_LOG 생성으로 보내게 한다.

### 15. 워밍업, 신체, 목표, 설정을 동기화한다

- [x] WARMUP_SCHEME, WARMUP_DEFAULT_SCHEME, USER_BODY_PROFILE, BODY_MEASUREMENT, MEASUREMENT_SETTING, WORKOUT_SETTING, STATISTICS_SETTING, REST_TIMER_CATEGORY_OVERRIDE, REST_TIMER_EXERCISE_OVERRIDE 의 생성, 수정, 삭제를 만들었다(`docs/sync-push-warmup-scheme.md`, `sync-push-body.md`, `sync-push-goal.md`, `sync-push-settings.md`).

결정적 ID 를 모두 없앴다. 사용자당 하나인 행(신체 프로필, 측정·운동·통계 설정)도 `user_id` 를 PK 로 쓰지 않고 무작위 ID 와 unique `user_id` 를 쓴다. "한 행만"은 `UniqueKeyConflicts` 로 생성할 때 검사해서, 늦게 올린 기기가 CONFLICT 를 받는다. 워밍업 기본값은 처음에 `warmup_schemes` 에 `exercise_key` null 로 함께 두었지만, null 끼리는 unique 가 막지 못해 클라이언트처럼 `warmup_default_schemes`(unique `user_id`)로 떼고 `WARMUP_DEFAULT_SCHEME` 으로 동기화한다. 이제 "한 행만"은 모두 DB unique 도 함께 지킨다.

### 16. 운영 서버

- [ ] 백업을 서버 밖에도 둔다. 지금은 서버 디스크에 7일치만 있어서, 서버를 지우거나 디스크를 잃으면 백업도 함께 잃는다.
- [ ] 디스크 사용량이 일정 비율을 넘으면 폰으로 알림을 받는다. 디스크가 가득 차면 PostgreSQL이 쓰기를 멈춰 모든 사용자의 동기화가 실패한다.
- [ ] 사용자 한 명이 쌓을 수 있는 총량에 한도를 둔다. 지금은 처리율 제한(1분 30번)과 요청 크기 제한(push 10MB, 운동 기록 하나 600세트)뿐이라, 악의적인 사용자 한 명이 몇 시간 안에 디스크를 채울 수 있다. `docs/rate-limit.md` 참고.
- [ ] Docker 컨테이너 로그가 쌓이지 않게 회전시키는지 확인한다. 기본 설정(json-file)은 로그를 지우지 않아서 몇 달에 걸쳐 디스크를 채울 수 있다.
