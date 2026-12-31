package org.quietcampus.app;

import java.io.IOException;
import java.util.Objects;

/**
 * One-shot adapter from an injected model transport to the existing preparation boundary.
 *
 * <p>The provider envelope is validated by {@link DeepSeekReply}. A complete reply is returned
 * verbatim as the model's JSON body; business formats, request bindings and review decisions
 * remain with the existing decoders. Neither credentials nor retries belong here.</p>
 */
final class BackgroundSolver implements SubmissionPreparation.Solver {
    @FunctionalInterface
    interface Transport {
        byte[] complete(String model, String instruction, String markdown) throws InterruptedException;
    }

    private static final String MODEL = "deepseek-flash";

    private final Transport transport;

    BackgroundSolver(Transport transport) {
        this.transport = Objects.requireNonNull(transport, "transport");
    }

    @Override public String answer(String instruction, String markdown) throws InterruptedException {
        if (instruction == null || markdown == null) {
            throw new IllegalArgumentException("Instruction and markdown are required");
        }
        if (Thread.interrupted()) throw new InterruptedException();
        byte[] bytes;
        try {
            bytes = transport.complete(MODEL, instruction, markdown);
        } catch (RuntimeException failure) {
            if (Thread.interrupted()) throw new InterruptedException();
            throw invalidReply();
        }
        if (Thread.interrupted()) throw new InterruptedException();

        DeepSeekReply reply;
        try {
            reply = DeepSeekReply.read(bytes);
        } catch (IOException invalid) {
            throw invalidReply();
        }
        String content = reply.content();
        if (!reply.complete() || content == null || content.isBlank()) throw invalidReply();
        return content;
    }

    private static IllegalArgumentException invalidReply() {
        // Never attach the provider payload, model output or parser diagnostics.
        return new IllegalArgumentException("Invalid model reply");
    }
}
