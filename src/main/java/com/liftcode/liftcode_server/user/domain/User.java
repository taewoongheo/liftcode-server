package com.liftcode.liftcode_server.user.domain;

import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.ColumnDefault;

import java.util.UUID;

@Entity
@Table(name = "users")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class User extends VersionedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String name;

    /** The last of the user's change log entries whose values were cleared, or 0 when none was. */
    @ColumnDefault("0")
    @Column(nullable = false)
    private long prunedSequence;

    public User(@NonNull String name) {
        this.name = name;
    }
}
