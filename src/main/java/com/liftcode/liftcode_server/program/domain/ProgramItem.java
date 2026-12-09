package com.liftcode.liftcode_server.program.domain;

import com.liftcode.liftcode_server.common.domain.OrderedItem;
import com.liftcode.liftcode_server.workout.domain.Workout;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.UUID;

import static jakarta.persistence.CascadeType.ALL;
import static jakarta.persistence.FetchType.LAZY;

@Entity
@Table(name = "program_items", uniqueConstraints = @UniqueConstraint(columnNames = {"program_id", "sort_key"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class ProgramItem extends OrderedItem {

    @Id
    private UUID id;

    public ProgramItem(@NonNull UUID id, @NonNull Program program, String sortKey, Workout workout) {
        super(sortKey);
        this.id = id;
        this.program = program;
        this.workout = workout;
    }

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "program_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Program program;

    @OneToOne(fetch = LAZY, cascade = ALL)
    @JoinColumn(name = "workout_id")
    private Workout workout;
}
