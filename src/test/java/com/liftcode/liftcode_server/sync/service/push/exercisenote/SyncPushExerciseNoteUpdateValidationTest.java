package com.liftcode.liftcode_server.sync.service.push.exercisenote;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.EXERCISE_NOTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("운동 노트 수정 push 입력 검증")
class SyncPushExerciseNoteUpdateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("exerciseKey 는 노트 ID 에 묶여 있어 보내면 요청을 거부한다")
    void rejectExerciseKey() {
        User user = newUser();
        UUID noteId = givenExerciseNote(user, "plank", "Brace the core");

        assertThatThrownBy(() -> push(user, new PushChange(EXERCISE_NOTE, noteId, UPDATE, 0,
                Map.of("exerciseKey", "barbell_bench_press", "note", "Brace the core"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unknown field 'exerciseKey'");
    }

    @Test
    @DisplayName("note 를 빠뜨리면 요청을 거부한다")
    void rejectMissingNote() {
        User user = newUser();
        UUID noteId = givenExerciseNote(user, "plank", "Brace the core");

        assertThatThrownBy(() -> push(user, new PushChange(EXERCISE_NOTE, noteId, UPDATE, 0, Map.of())))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("note");

        assertThat(findExerciseNote(noteId).getNote()).isEqualTo("Brace the core");
    }

    @Test
    @DisplayName("없는 노트를 고치면 요청을 거부한다")
    void rejectMissingResource() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, exerciseNoteUpdate(UUID.randomUUID(), 0, "Brace the core")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Exercise note not found");
    }

    @Test
    @DisplayName("다른 사용자의 노트를 고치면 요청을 거부하고 노트는 그대로다")
    void rejectNoteOfAnotherUser() {
        User owner = newUser();
        UUID noteId = givenExerciseNote(owner, "plank", "Brace the core");

        assertThatThrownBy(() -> push(newUser(), exerciseNoteUpdate(noteId, 0, "Squeeze glutes")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(findExerciseNote(noteId).getNote()).isEqualTo("Brace the core");
    }
}
