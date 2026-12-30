import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Only Windows' installed Chinese recognizer. No image files, cloud fallback or logging of text. */
final class LocalExerciseOcr {
    private LocalExerciseOcr() {}

    static byte[] resize(byte[] input, int factor) throws IOException {
        var image = ImageIO.read(new ByteArrayInputStream(input));
        if (image == null || factor < 1 || factor > 3) throw new IOException();
        int width = image.getWidth() * factor, height = image.getHeight() * factor;
        if (width > 3200 || height > 2800) throw new IOException();
        var resized = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = resized.createGraphics();
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.drawImage(image, 0, 0, width, height, null);
        } finally { g.dispose(); }
        var output = new ByteArrayOutputStream();
        ImageIO.write(resized, "png", output);
        return output.toByteArray();
    }

    static List<String> recognize(List<byte[]> images) throws Exception {
        if (images.isEmpty() || images.size() > 6) throw new IllegalArgumentException();
        var shell = Path.of(System.getenv("SystemRoot"),"System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        var helper = Path.of("tools/p0/mooc/Read-ExerciseImage.ps1").toAbsolutePath();
        var process = new ProcessBuilder(shell.toString(), "-NoProfile", "-NoLogo", "-NonInteractive",
                "-File", helper.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        var work = new FutureTask<List<String>>(() -> {
            var recognized = new ArrayList<String>();
            try (var in = process.inputReader(StandardCharsets.US_ASCII); var out = process.getOutputStream()) {
                for (byte[] image : images) {
                    if (image.length > 3_600_000) throw new IOException();
                    byte[] encoded = Base64.getEncoder().encode(image);
                    out.write(encoded);
                    Arrays.fill(encoded, (byte) 0);
                    out.write('\n');
                    out.flush();
                    String response = in.readLine();
                    if (response == null || response.length() > 100000) throw new IOException();
                    recognized.add(new String(Base64.getDecoder().decode(response), StandardCharsets.UTF_8));
                }
            }
            return List.copyOf(recognized);
        });
        try {
            Thread.ofVirtual().start(work);
            var result = work.get(60, TimeUnit.SECONDS);
            if (!process.waitFor(3, TimeUnit.SECONDS) || process.exitValue() != 0) throw new IOException();
            return result;
        } finally {
            work.cancel(true);
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) throw new IllegalArgumentException();
        ImageIO.setUseCache(false);
        var image = new BufferedImage(560,90,BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0,0,560,90);
        g.setColor(Color.BLACK);
        g.setFont(new Font("Microsoft YaHei", Font.PLAIN, 32));
        g.drawString("小车运动时间 56 秒",16,55);
        g.dispose();
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image,"png",bytes);
        var texts = recognize(List.of(bytes.toByteArray(), resize(bytes.toByteArray(),2)));
        if (texts.size() != 2 || texts.stream().anyMatch(t -> !t.replaceAll("\\s","").contains("56"))) {
            throw new AssertionError("OCR failed");
        }
        System.out.println("OCR_OK images=2");
    }
}
