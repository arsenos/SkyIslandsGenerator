package com.skyislands.build;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Pull #44: whose turn it is at the island builder. A new island goes before every delete (a wide delete takes 5 minutes and more,
 * and its owner isn't waiting for anything), except when the delete was asked first and works right beside the new island: then its
 * old water would run into it, so the island waits. Among themselves both keep the order they were asked in.
 *
 * <p>A delete that is halfway simply stands still while an island is made, and goes on after it. Plain Java, tested in PaceTest.
 */
final class BuildOrder {

    private BuildOrder() {
    }

    /** The jobs in the order they get their turn. The first one runs. */
    @Nonnull
    static <J> List<J> of(@Nonnull Iterable<J> asked, @Nonnull Predicate<J> delete, @Nonnull BiPredicate<J, J> beside) {
        List<J> first = new ArrayList<>(), later = new ArrayList<>(), deletes = new ArrayList<>();
        for (J j : asked) {
            if (delete.test(j)) {
                deletes.add(j);
                later.add(j);
            } else if (deletes.stream().anyMatch(d -> beside.test(d, j))) {
                later.add(j);
            } else {
                first.add(j);
            }
        }
        first.addAll(later);
        return first;
    }

    /** True when two boxes {minX, minZ, maxX, maxZ} touch, or stand less than {@code gap} blocks apart. */
    static boolean near(@Nonnull int[] a, @Nonnull int[] b, int gap) {
        return a[0] - gap <= b[2] && b[0] - gap <= a[2] && a[1] - gap <= b[3] && b[1] - gap <= a[3];
    }
}
