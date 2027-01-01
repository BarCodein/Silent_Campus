package org.quietcampus.app;

import org.quietcampus.desktop.StudyAssistant;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Only the user's own approved endpoint. No redirects, cookie store, tools or external input URL. */
final class DeepSeekTransport {
    private static final URI ENDPOINT = URI.create("https://api.deepseek.com/chat/completions");

    private DeepSeekTransport() { }

    static DeepSeekStudy.Call prepare(Path directory, byte[] body) throws IOException, InterruptedException {
        return prepare(directory, body, false);
    }

    static DeepSeekStudy.Call prepare(Path directory, byte[] body, boolean reasoning)
            throws IOException, InterruptedException {
        Path file = directory.resolve("deepseek.dpapi");
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw unavailable();
        byte[] sealed;
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            sealed = stream.readNBytes(65537);
        }
        if (sealed.length > 65536) throw unavailable();
        byte[] key = new WindowsProtection().unprotect(sealed);
        try {
            if (key.length < 16 || key.length > 512) throw unavailable();
            for (byte b : key) if (b < 33 || b > 126) throw unavailable();
            var request = HttpRequest.newBuilder(ENDPOINT)
                    .timeout(Duration.ofSeconds(reasoning ? 210 : 65))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + new String(key, StandardCharsets.US_ASCII))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            return () -> post(request, reasoning ? 210 : 45);
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(sealed, (byte) 0);
        }
    }

    private static byte[] post(HttpRequest request, int readSeconds) throws IOException, InterruptedException, StudyAssistant.Failure {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var input = response.body()) {
                int status = response.statusCode();
                if (status != 200) {
                    throw new StudyAssistant.Failure(status >= 400 && status < 500
                            ? StudyAssistant.Reason.REJECTED : StudyAssistant.Reason.CONNECTION);
                }
                // ofInputStream completes on headers. Bound both the remaining wait and bytes read.
                var read = new FutureTask<>(() -> input.readNBytes(DeepSeekReply.MAX_BYTES + 1));
                Thread.ofVirtual().name("study-model-response").start(read);
                try {
                    return read.get(readSeconds, TimeUnit.SECONDS);
                } catch (ExecutionException | TimeoutException failed) {
                    throw new IOException("Incomplete model response");
                } finally {
                    read.cancel(true);
                }
            }
        }
    }

    private static IOException unavailable() { return new IOException("Study model unavailable"); }
}
