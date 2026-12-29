import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Fetch only the official public entry page. Never print HTML, redirects, cookies or headers. */
public class YuketangPublicProbe {
    public static void main(String[] args) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("https://www.yuketang.cn/web"))
                .timeout(Duration.ofSeconds(20)).header("Accept","text/html").GET().build();
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var result = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            System.out.println("HTTP=" + result.statusCode());
            try (var body = result.body()) {
                if (result.statusCode() != 200 ||
                        !result.headers().firstValue("Content-Type").orElse("").startsWith("text/html")) {
                    throw new IllegalStateException("No direct HTML response");
                }
                var bytes = body.readNBytes(1048577);
                if (bytes.length > 1048576) throw new IllegalStateException("Page exceeds 1 MiB");
                String text = new String(bytes, StandardCharsets.UTF_8)
                        .replaceAll("(?is)<!--.*?-->|<(script|style|template)\\b[^>]*>.*?</\\1\\s*>", " ")
                        .replaceAll("(?s)<[^>]+>", " ");
                System.out.printf("brand=%b login=%b deadline=%b submission=%b%n",
                        text.contains("雨课堂"), text.contains("登录"), text.contains("截止"),
                        text.contains("已提交") || text.contains("未提交") || text.contains("已交卷"));
            }
        }
    }
}
