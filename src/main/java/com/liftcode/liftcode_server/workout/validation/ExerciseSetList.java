package com.liftcode.liftcode_server.workout.validation;

import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import jakarta.annotation.Nullable;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The sets of one workout exercise in sort order, and the rules they keep together.
 * <p>
 * A drop set or a myo set is a group. Its first set has no parent and is a {@code DROP} or {@code MYO} set. The
 * sets after it point to it as their parent, have its set type, and come right after it, before any set outside
 * the group. These rules span several sets, so no set can check them on its own. A list can hold the sets as they
 * are stored or as a change would leave them, so a rule can be checked before the change is made.
 */
public final class ExerciseSetList {

    /** One set in the list. */
    public record Row(UUID setId, @Nullable UUID parentSetId, String sortKey, SetType setType) {

        public static Row of(WorkoutSet set) {
            WorkoutSet parent = set.getParentWorkoutSet();
            return new Row(set.getId(), parent != null ? parent.getId() : null, set.getSortKey(), set.getSetType());
        }
    }

    private static final Set<SetType> GROUP_SET_TYPES = Set.of(SetType.DROP, SetType.MYO);

    private final List<Row> rows;

    /** Sorts the rows by {@code sortKey}, the order the exercise shows its sets in. */
    public ExerciseSetList(Collection<Row> rows) {
        // The database orders sort keys byte by byte (collation "C"). Canonical keys are ASCII, so String order
        // is the same.
        this.rows = rows.stream()
                .sorted(Comparator.comparing(Row::sortKey))
                .toList();
    }

    public List<UUID> setIds() {
        return rows.stream().map(Row::setId).toList();
    }

    /**
     * Returns the sets of each broken group: a set whose parent is not the first set of the group it is in, or whose
     * parent is not a {@code DROP} or {@code MYO} set without a parent, or whose set type is not its parent's. A
     * returned set is the one that breaks the rule, its parent, and the set it follows.
     */
    public List<UUID> brokenSetGroups() {
        Map<UUID, Row> byId = rows.stream().collect(Collectors.toMap(Row::setId, Function.identity()));
        Set<UUID> broken = new LinkedHashSet<>();
        Row groupStart = null;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.parentSetId() == null) {
                groupStart = row;
                continue;
            }
            Row parent = byId.get(row.parentSetId());
            boolean keepsGroup = parent != null
                    && parent == groupStart
                    && GROUP_SET_TYPES.contains(parent.setType())
                    && row.setType() == parent.setType();
            if (!keepsGroup) {
                broken.add(row.setId());
                if (parent != null) {
                    broken.add(parent.setId());
                }
                if (i > 0) {
                    broken.add(rows.get(i - 1).setId());
                }
            }
        }
        return List.copyOf(broken);
    }
}
