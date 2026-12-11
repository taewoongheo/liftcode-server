package com.liftcode.liftcode_server.exercise.repository;

import com.liftcode.liftcode_server.exercise.domain.ExerciseNote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ExerciseNoteRepository extends JpaRepository<ExerciseNote, UUID> {
}
