package org.quietcampus.app;

import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.desktop.StudyAssistant;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Only accepts the built-in exercise. Never reads a browser, command line input or the clipboard. */
public final class FixedAssignmentTrial {
    private FixedAssignmentTrial() {}

    public static byte[] run() throws Exception {
        var original = new AtomicReference<String>();
        var directory = Path.of(System.getenv("LOCALAPPDATA"), "QuietCampus", "Development");
        var study = new DeepSeekStudy(directory, (dir, payload) -> {
            var authorized = DeepSeekTransport.prepare(dir, payload);
            return () -> {
                var response = authorized.send();
                var reply = DeepSeekReply.read(response);
                if (reply.complete()) original.set(reply.content());
                return response;
            };
        });
        var request = study.assignment(AssignmentExchange.sample());
        String markdown = request.preview().markdown();
        UUID id = UUID.fromString(markdown.lines().findFirst().orElseThrow().substring("requestId: ".length()));
        if (!markdown.equals(new AssignmentExchange(AssignmentExchange.sample(), id).markdown())
                || request.preview().maximumMicroYuan() > 50_000) throw new IllegalStateException();
        try {
            var result = request.run();
            System.out.printf("ASSIGNMENT_USAGE microYuan=%d cumulative=%d%n",
                    result.chargedMicroYuan(), result.usedMicroYuan());
            String content = original.getAndSet(null);
            if (result.draft().needsReview() || content == null) throw new IllegalStateException();
            return Base64.getEncoder().encode((id + "\n" + content).getBytes(StandardCharsets.UTF_8));
        } catch (StudyAssistant.Failure failure) {
            System.err.println("ASSIGNMENT_TRIAL_" + failure.reason());
            throw failure;
        }
    }
}
