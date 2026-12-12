package com.liftcode.liftcode_server.sync.service.push.exercisenote;

import com.liftcode.liftcode_server.exercise.domain.ExerciseNote;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.EXERCISE_NOTE;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("운동 노트 생성 push")
class SyncPushExerciseNoteCreateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("노트를 만들면 버전 0 으로 저장하고 모든 값을 기록한다")
    void createNote() {
        User user = newUser();
        UUID noteId = UUID.randomUUID();

        PushResponse response = push(user, exerciseNoteCreate(noteId, "barbell_bench_press", "Keep elbows tucked"));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        ExerciseNote note = findExerciseNote(noteId);
        assertThat(note.getExerciseKey()).isEqualTo("barbell_bench_press");
        assertThat(note.getNote()).isEqualTo("Keep elbows tucked");
        assertThat(note.getVersion()).isEqualTo(0);
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(EXERCISE_NOTE, noteId, CREATE, 0,
                Map.of("exerciseKey", "barbell_bench_press", "note", "Keep elbows tucked")));
    }

    @Test
    @DisplayName("서버에 닿기 전에 비운 노트는 null 로 만들 수 있다")
    void createClearedNote() {
        User user = newUser();
        UUID noteId = UUID.randomUUID();

        PushResponse response = push(user, exerciseNoteCreate(noteId, "plank", null));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findExerciseNote(noteId).getNote()).isNull();
        assertThat(loggedChanges(response).get(0).values()).containsEntry("note", null);
    }

    @Test
    @DisplayName("노트 길이는 UTF-16 단위가 아니라 문자 수로 센다")
    void countNoteLengthInCharacters() {
        User user = newUser();
        UUID noteId = UUID.randomUUID();
        String note = "\uD83D\uDCAA".repeat(ExerciseNote.MAX_NOTE_LENGTH);

        PushResponse response = push(user, exerciseNoteCreate(noteId, "plank", note));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findExerciseNote(noteId).getNote()).isEqualTo(note);
    }

    @Test
    @DisplayName("같은 ID 의 노트가 이미 있으면 CONFLICT 로 응답하고 그 노트를 담는다")
    void conflictWhenNoteIdExists() {
        User user = newUser();
        UUID noteId = givenExerciseNote(user, "plank", "Brace the core");

        PushResult result = push(user, exerciseNoteCreate(noteId, "plank", "Squeeze glutes")).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(EXERCISE_NOTE, noteId, 0));
        assertThat(findExerciseNote(noteId).getNote()).isEqualTo("Brace the core");
    }

    @Test
    @DisplayName("다른 기기가 같은 운동의 노트를 다른 ID 로 먼저 만들었으면 CONFLICT 로 응답하고 그 노트를 담는다")
    void conflictWhenAnotherDeviceCreatedNoteForExercise() {
        User user = newUser();
        UUID storedId = givenExerciseNote(user, "plank", "Brace the core");
        UUID noteId = UUID.randomUUID();

        PushResult result = push(user, exerciseNoteCreate(noteId, "plank", "Squeeze glutes")).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(EXERCISE_NOTE, storedId, 0));
        assertThat(exerciseNoteRepository.findById(noteId)).isEmpty();
        assertThat(findExerciseNote(storedId).getNote()).isEqualTo("Brace the core");
    }

    @Test
    @DisplayName("다른 사용자에게 같은 운동의 노트가 있어도 노트를 만든다")
    void createNoteWhenAnotherUserHasNoteForExercise() {
        givenExerciseNote(newUser(), "plank", "Brace the core");
        User user = newUser();
        UUID noteId = UUID.randomUUID();

        PushResult result = push(user, exerciseNoteCreate(noteId, "plank", "Squeeze glutes")).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(findExerciseNote(noteId).getNote()).isEqualTo("Squeeze glutes");
    }
}
