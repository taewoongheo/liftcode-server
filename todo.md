# TODO

## PR #5

### 1. PR 본문과 리뷰 스레드를 정리한다

- [ ] 커밋을 push 하고 PR 본문을 고친다. Notes 의 "Validation errors return 500" 은 이제 틀리다. 검증 실패는 400 이다.
- [ ] 반영한 리뷰 스레드 세 개를 resolve 한다. 동시 재시도(사용자별 락), 지원하지 않는 변경 거부, 검증 실패 400 이다.

### 2. `/join` 에 `name` 이 null 이면 400 으로 응답한다 (리뷰)

- [ ] `name` 을 검사해 `InvalidRequestException` 을 던진다.

현재 `User(@NonNull String name)` 의 Lombok 검사가 `NullPointerException` 을 던지고, 공통 handler 가 이를 500 으로 응답한다. 클라이언트 입력 오류이므로 400 이어야 한다.

### 3. 저장 전 사용자의 기본 헬스장 설정에서 NPE 를 막는다 (리뷰)

- [ ] `User.setDefaultGym` 이 id 가 null 인 사용자에서도 동작하게 한다.

저장 전 사용자는 id 가 null 이라 `getId().equals(...)` 에서 NPE 가 난다. 지금은 이 메서드를 호출하는 곳이 없다. 리뷰는 같은 인스턴스면 허용하고, 그 밖에는 두 id 가 모두 null 이 아니고 같을 때만 허용하라고 제안했다. null 로 해제하는 것은 계속 허용한다.

## 이후

### 4. 한 operation 에서 같은 리소스를 두 번 바꾸면 400 으로 거부한다

- [ ] DB 를 조회하기 전에 `(resourceType, resourceId)` 중복을 검사해 `InvalidRequestException` 을 던진다.

현재 같은 `resourceId` 로 CREATE 가 두 번 오면 DB 에 행이 없으므로 `findConflicts` 를 통과한다. `apply` 의 두 번째 `save` 에서 같은 ID 의 엔티티가 이미 영속성 컨텍스트에 있어 예외가 나고, 공통 handler 가 500 으로 응답한다.

- 거부하는 이유: 뒤의 변경이 같은 operation 안에서 앞의 변경이 만든 버전을 `baseVersion` 으로 가리키게 되어 충돌 검사가 복잡해진다. 결과 `resources` 에 같은 리소스가 두 번 담기는 문제도 있다. 클라이언트가 한 리소스의 변경을 하나로 합쳐 보내야 한다.
- 범위: CREATE 끼리만이 아니라 UPDATE, DELETE 가 추가된 뒤에도 같은 리소스가 두 번 나오면 거부한다.
- 선례: Supabase 구현은 `resourceType:resourceId` 쌍의 중복을 세어 `Push operation contains a duplicate resource` 로 거부했다 (`../LiftCode/supabase/migrations/20260929000200_create_sync_api.sql` 938-943행).

### 5. pull 을 구현할 때 락을 정한다

- [ ] pull 도 사용자 단위 락을 잡을지 정한다.

push 는 사용자 행을 잠가 같은 사용자의 push 를 직렬화한다. `sequence` 는 IDENTITY 라 발급 순서와 커밋 순서가 다를 수 있는데, 같은 사용자의 push 가 직렬화되므로 그 사용자의 sequence 는 커밋 순서대로 보인다. Supabase 는 pull 에서도 같은 락을 공유 모드로 잡았다 (같은 파일 1092행). pull 을 구현할 때 그 이유를 확인한다.

### 6. `ErrorCode` 를 세분화한다

- [ ] 예외 처리를 공부한 뒤(`study/05-spring-exception-handling.md`), 클라이언트가 다르게 행동해야 하는 상황마다 코드를 나눈다.

지금은 4xx 가 모두 `INVALID_REQUEST`, 5xx 가 모두 `INTERNAL_ERROR` 라서 `code` 가 상태 코드 이상의 정보를 주지 못한다. 예를 들어 지원하지 않는 변경은 서버가 업데이트되면 성공할 수 있어 클라이언트가 operation 을 보관해야 하고, 값이 잘못된 요청은 다시 보내도 실패하므로 클라이언트 버그로 보고해야 한다. 지금은 둘 다 400 과 `INVALID_REQUEST` 다. `ProblemDetail` 로 바꿀지도 이때 정한다.

### 7. 사용자 없음의 상태 코드를 정한다

- [ ] 인증을 붙일 때 사용자가 없으면 401 과 404 중 무엇으로 응답할지 정한다.

지금은 `SyncService.push` 가 `IllegalStateException` 을 던져 500 이 된다.

### 8. 오래된 HTML 명세를 고친다

- [ ] `docs/sync-push-program-workout-create.html` 을 지금 규칙에 맞춘다.

생성 요청의 `baseVersion` 을 0 으로, 첫 버전을 1 로 설명한다. 지금은 생성 요청의 `baseVersion` 이 null 이고 첫 버전은 0 이다.
