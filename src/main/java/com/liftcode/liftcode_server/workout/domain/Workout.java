package com.liftcode.liftcode_server.workout.domain;

import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static jakarta.persistence.CascadeType.ALL;
import static jakarta.persistence.FetchType.LAZY;

@Entity
@Table(name = "workouts", indexes = @Index(name = "workouts_user_id_idx", columnList = "user_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Workout extends VersionedEntity {

    /** The longest name allowed, counted in characters after removing surrounding spaces. */
    public static final int MAX_NAME_LENGTH = 40;
    /** The exercises a workout has at most, as the app's editor allows. */
    public static final int MAX_EXERCISES = 20;

    @Id
    private UUID id;

    public Workout(@NonNull UUID id, @NonNull User user, @NonNull ProgramItem programItem, @NonNull String name) {
        this.id = id;
        this.user = user;
        this.programItem = programItem;
        this.name = name;
    }

    public void changeName(@NonNull String name) {
        this.name = name;
    }

    @ManyToOne(fetch = LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** The day this workout fills. A standalone workout is the only item of its own program. */
    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "program_item_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProgramItem programItem;

    @OneToMany(mappedBy = "workout", cascade = ALL)
    @OrderBy("sortKey ASC")
    private List<WorkoutExercise> workoutExercises = new ArrayList<>();

    @Column(nullable = false, check = @CheckConstraint(constraint = "length(trim(name)) between 1 and " + MAX_NAME_LENGTH))
    private String name;
}
