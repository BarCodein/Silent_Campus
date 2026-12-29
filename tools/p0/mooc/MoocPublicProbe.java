import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Pattern;

/** Anonymous P0 smoke test. No redirect, cookie jar, script execution or response logging. */
public class MoocPublicProbe {
    private static final URI COURSE = URI.create("https://www.icourse163.org/course/ZJU-93001");
    private static final int LIMIT = 2 * 1024 * 1024;

    public static void main(String[] args) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(COURSE)
                .timeout(Duration.ofSeconds(18))
                .header("Accept", "text/html")
                .GET().build();
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            System.out.printf("status=%d%n", response.statusCode());
            try (var body = response.body()) {
                if (response.statusCode() != 200 ||
                        !response.headers().firstValue("content-type").orElse("").startsWith("text/html")) {
                    throw new IOException("Expected a direct public HTML response");
                }
                byte[] bytes = body.readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) throw new IOException("Response exceeds test size limit");
                // Keyword smoke test on static markup only. Does not infer an enrolment or deadline.
                String text = new String(bytes, StandardCharsets.UTF_8)
                        .replaceAll("(?is)<!--.*?-->|<(script|style|template)\\b[^>]*>.*?</\\1\\s*>", " ")
                        .replaceAll("(?s)<[^>]+>", " ").replaceAll("\\s+", " ");
                boolean course = text.contains("数据结构") && text.contains("浙江大学");
                System.out.printf("courseAndSchool=%b outline=%b deadlineLabel=%b submissionStateLabel=%b%n",
                        course, text.contains("课程大纲"),
                        Pattern.compile("截止提交时间|作业截止时间|测验截止时间").matcher(text).find(),
                        Pattern.compile("已提交|未提交|待互评").matcher(text).find());
                if (!course) throw new IOException("Public course markers not found");
            }
        }
    }
}
