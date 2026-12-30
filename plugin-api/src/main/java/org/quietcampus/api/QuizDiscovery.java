package org.quietcampus.api;

import org.quietcampus.domain.RawItem;

import java.util.Objects;
import java.util.Optional;

/**
 * Optional companion to passive reading. Look up a previously observed preview for
 * one selected, committed item. Never open an attempt or join a class to find an ID.
 * Empty means there is no safe preview. A failed lookup must throw InputFailure.
 */
public interface QuizDiscovery extends QuizInput {
    Optional<Target> locate(RawItem selected) throws InputFailure, InterruptedException;

    /**
     * Use after the host has checked source consent, plugin lifecycle and the current
     * committed item. The provider must also verify its own account and course binding.
     * The subsequent read still goes through the normal quiz reader.
     */
    static Optional<Target> checked(QuizDiscovery provider, RawItem selected)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(provider);
        Objects.requireNonNull(selected);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (!selected.key().source().pluginId().equals(provider.id())
                || provider.apiMajor() != API_MAJOR
                || (selected.kind() != RawItem.Kind.QUIZ && selected.kind() != RawItem.Kind.ASSIGNMENT)) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        Optional<Target> result;
        try {
            result = provider.locate(selected);
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (result == null || result.filter(target -> !target.item().equals(selected.key())
                || target.revision() != selected.revision()).isPresent()) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        return result;
    }
}
