package com.liftcode.liftcode_server.exercise.repository;

import com.liftcode.liftcode_server.exercise.domain.ExerciseNote;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ExerciseNoteRepository extends JpaRepository<ExerciseNote, UUID> {

    List<ExerciseNote> findAllByUserAndExerciseKeyIn(User user, Collection<String> exerciseKeys);
}
