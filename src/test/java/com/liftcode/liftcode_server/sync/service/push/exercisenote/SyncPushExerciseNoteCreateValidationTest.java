package com.liftcode.liftcode_server.sync.service.push.exercisenote;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.domain.ExerciseNote;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.EXERCISE_NOTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("운동 노트 생성 push 입력 검증")
class SyncPushExerciseNoteCreateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("다른 사용자의 ID 로 노트를 만들면 요청을 거부한다")
    void rejectIdOfAnotherUser() {
        User user = newUser();
        UUID noteId = ExerciseNote.syncId(newUser().getId(), "plank");

        assertThatThrownBy(() -> push(user, exerciseNoteCreate(noteId, "plank", "Brace the core")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource ID is not the one derived");

        assertThat(exerciseNoteRepository.findById(noteId)).isEmpty();
    }

    @Test
    @DisplayName("카탈로그에 없는 운동의 노트를 만들면 요청을 거부한다")
    void rejectExerciseNotInCatalog() {
        User user = newUser();
        UUID noteId = ExerciseNote.syncId(user.getId(), "not_an_exercise");

        assertThatThrownBy(() -> push(user, exerciseNoteCreate(noteId, "not_an_exercise", "Brace the core")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Exercise not in the catalog");
    }

    @Test
    @DisplayName("비운 노트를 빈 문자열로 보내면 요청을 거부한다")
    void rejectBlankNote() {
        User user = newUser();
        UUID noteId = ExerciseNote.syncId(user.getId(), "plank");

        assertThatThrownBy(() -> push(user, exerciseNoteCreate(noteId, "plank", "  ")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Field 'note'");
    }

    @Test
    @DisplayName("노트가 500 자를 넘으면 요청을 거부한다")
    void rejectLongNote() {
        User user = newUser();
        UUID noteId = ExerciseNote.syncId(user.getId(), "plank");

        assertThatThrownBy(() -> push(user, exerciseNoteCreate(noteId, "plank", "a".repeat(501))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Field 'note'");
    }

    @Test
    @DisplayName("노트는 지울 수 없어 DELETE 를 거부한다")
    void rejectDelete() {
        User user = newUser();
        UUID noteId = givenExerciseNote(user, "plank", "Brace the core");

        assertThatThrownBy(() -> push(user, new PushChange(EXERCISE_NOTE, noteId, DELETE, 0, null)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unsupported change");

        assertThat(findExerciseNote(noteId).getNote()).isEqualTo("Brace the core");
    }
}
