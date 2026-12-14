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

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.EXERCISE_NOTE;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("운동 노트 수정 push")
class SyncPushExerciseNoteUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("노트를 고치면 버전을 올리고 note 를 기록한다")
    void updateNote() {
        User user = newUser();
        UUID noteId = givenExerciseNote(user, "plank", "Brace the core");

        PushResponse response = push(user, exerciseNoteUpdate(noteId, 0, "Squeeze glutes"));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        ExerciseNote note = findExerciseNote(noteId);
        assertThat(note.getNote()).isEqualTo("Squeeze glutes");
        assertThat(note.getVersion()).isEqualTo(1);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(EXERCISE_NOTE, noteId, UPDATE, 1, Map.of("note", "Squeeze glutes")));
    }

    @Test
    @DisplayName("노트를 비우면 행은 두고 null 로 저장한다")
    void clearNote() {
        User user = newUser();
        UUID noteId = givenExerciseNote(user, "plank", "Brace the core");

        PushResponse response = push(user, exerciseNoteUpdate(noteId, 0, null));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        ExerciseNote note = findExerciseNote(noteId);
        assertThat(note.getNote()).isNull();
        assertThat(note.getVersion()).isEqualTo(1);
        assertThat(loggedChanges(response).get(0).values()).containsEntry("note", null);
    }

    @Test
    @DisplayName("같은 노트로 고치면 버전을 두고 값 없이 기록한다")
    void updateToSameNote() {
        User user = newUser();
        UUID noteId = givenExerciseNote(user, "plank", "Brace the core");

        PushResponse response = push(user, exerciseNoteUpdate(noteId, 0, "Brace the core"));
        flushAndClear();

        assertThat(findExerciseNote(noteId).getVersion()).isEqualTo(0);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(EXERCISE_NOTE, noteId, UPDATE, 0, Map.of()));
    }

    @Test
    @DisplayName("다른 기기가 먼저 고친 노트를 옛 버전으로 고치면 CONFLICT 로 응답하고 노트는 그대로다")
    void conflictWhenStale() {
        User user = newUser();
        UUID noteId = givenExerciseNote(user, "plank", "Brace the core");
        push(user, exerciseNoteUpdate(noteId, 0, "Squeeze glutes"));
        flushAndClear();

        PushResult result = push(user, exerciseNoteUpdate(noteId, 0, null)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(EXERCISE_NOTE, noteId, 1));
        assertThat(findExerciseNote(noteId).getNote()).isEqualTo("Squeeze glutes");
    }
}
