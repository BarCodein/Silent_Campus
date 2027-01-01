package org.quietcampus.app;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.desktop.StudyAssistant.Failure;
import org.quietcampus.desktop.StudyAssistant.Reason;
import org.quietcampus.mooc.MoocReview.Part;
import org.quietcampus.mooc.MoocReview.Question;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ReviewVisionTest {
    @TempDir Path temp;
    private static final String ANSWERS = """
            {"Q10":"D","Q1":"A","Q2":"B","Q3":"C","Q4":"A","Q5":"A",
             "Q6":"A","Q7":"A","Q8":"A","Q9":"A"}
            """;

    private static Part text(String t) { return new Part(t, new byte[0]); }

    static List<Question> sample() throws Exception {
        var data = new ByteArrayOutputStream();
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB);
        var random = new Random(17);
        for (int y = 0; y < 128; y++)
            for (int x = 0; x < 128; x++) image.setRGB(x, y, random.nextInt());
        ImageIO.write(image, "png", data);
        var picture = new Part("", data.toByteArray());
        var questions = new ArrayList<Question>();
        for (int i = 0; i < 10; i++) {
            var prompt = i == 0 ? List.of(text("前"), picture, text("后")) : List.of(text("合成题" + i));
            questions.add(new Question(i, prompt, List.of(List.of(text("甲")), List.of(i == 0 ? picture : text("乙")),
                    List.of(text("丙")), List.of(text("丁")))));
        }
        return questions;
    }

    @Test void keepsImagesInlineAndMapsAnswersByOriginalIndex() throws Exception {
        Files.writeString(temp.resolve("reviews-v1.json"),
                "{\"version\":1,\"count\":0,\"microYuan\":0,\"uncertain\":0}");
        var sent = new AtomicInteger();
        var client = new DeepSeekStudy(temp, (path, bytes) -> {
            assertTrue(bytes.length > 32768);
            var payload = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            var blocks = payload.getAsJsonArray("messages").get(1).getAsJsonObject().getAsJsonArray("content");
            assertTrue(blocks.get(0).getAsJsonObject().get("text").getAsString().endsWith("前"));
            for (int i : List.of(1, 5)) assertTrue(blocks.get(i).getAsJsonObject()
                    .getAsJsonObject("image_url").get("url").getAsString().startsWith("data:image/png;base64,"));
            assertEquals("后", blocks.get(2).getAsJsonObject().get("text").getAsString());
            assertTrue(blocks.get(4).getAsJsonObject().get("text").getAsString().contains("选项 B"));
            return () -> {
                sent.incrementAndGet();
                return StudyModelSamples.envelope(ANSWERS).getBytes(StandardCharsets.UTF_8);
            };
        });
        var request = client.review(sample());
        assertEquals(0, sent.get());
        var answers = request.run().draft();
        assertEquals("A", answers.get(0));
        assertEquals("D", answers.get(9));
        assertEquals(Reason.REUSED, assertThrows(Failure.class, request::run).reason());
        assertEquals(1, sent.get());
    }

    @Test void liveQuizUsesOneHighReasoningRequestWithoutHistoricalInstruction() throws Exception {
        Files.writeString(temp.resolve("reviews-v1.json"),
                "{\"version\":1,\"count\":0,\"microYuan\":0,\"uncertain\":0}");
        var client = new DeepSeekStudy(temp, (path, bytes) -> {
            String text = new String(bytes, StandardCharsets.UTF_8);
            var payload = JsonParser.parseString(text).getAsJsonObject();
            assertEquals("enabled", payload.getAsJsonObject("thinking").get("type").getAsString());
            assertEquals("high", payload.get("reasoning_effort").getAsString());
            assertFalse(text.contains("历史单选"));
            assertFalse(text.contains("合成题"));
            var blocks = payload.getAsJsonArray("messages").get(1).getAsJsonObject().getAsJsonArray("content");
            assertEquals(10, blocks.size());
            for (var block : blocks) {
                var content = block.getAsJsonObject();
                assertEquals("image_url", content.get("type").getAsString());
                assertFalse(content.has("text"));
                var image = content.getAsJsonObject("image_url");
                assertEquals("high", image.get("detail").getAsString());
                assertTrue(image.get("url").getAsString().startsWith("data:image/png;base64,"));
            }
            return () -> StudyModelSamples.envelope(ANSWERS).getBytes(StandardCharsets.UTF_8);
        });
        var questions = sample();
        var shots = java.util.Collections.nCopies(10, questions.getFirst().prompt().get(1));
        assertEquals(Reason.INCOMPLETE, assertThrows(Failure.class,
                () -> client.graded(questions, shots.subList(0, 9))).reason());
        var call = client.graded(questions, shots);
        assertEquals(10, call.run().draft().size());
        assertEquals(Reason.REUSED, assertThrows(Failure.class, call::run).reason());
    }

    @Test void mixedPaperUsesOnlyOrderedImagesAndChecksEachChoiceSetBeforeFilling() throws Exception {
        Files.writeString(temp.resolve("reviews-v1.json"),
                "{\"version\":1,\"count\":0,\"microYuan\":0,\"uncertain\":0}");
        var choices = List.of(List.of(text("甲")), List.of(text("乙")), List.of(text("丙")),
                List.of(text("丁")), List.of(text("戊")));
        var prompt = List.of(text("合成题"));
        var questions = List.of(new Question(0, prompt, choices.subList(0, 3)),
                new Question(1, prompt, choices.subList(0, 4), Kind.MULTIPLE),
                new Question(2, prompt, choices));
        var shots = java.util.Collections.nCopies(3, sample().getFirst().prompt().get(1));
        var response = """
                {"Q2":"CA","Q3":"E","Q1":"B"}
                """;
        var client = new DeepSeekStudy(temp, (path, bytes) -> {
            var json = new String(bytes, StandardCharsets.UTF_8);
            assertFalse(json.contains("合成题"));
            assertTrue(json.contains("Q3") && !json.contains("Q10"));
            var payload = JsonParser.parseString(json).getAsJsonObject();
            assertEquals("high", payload.get("reasoning_effort").getAsString());
            var blocks = payload.getAsJsonArray("messages").get(1).getAsJsonObject().getAsJsonArray("content");
            assertEquals(3, blocks.size());
            blocks.forEach(block -> assertEquals("image_url", block.getAsJsonObject().get("type").getAsString()));
            return () -> StudyModelSamples.envelope(response).getBytes(StandardCharsets.UTF_8);
        });
        var draft = client.graded(questions, shots).run().draft();
        assertEquals(List.of(Set.of(1), Set.of(0, 2), Set.of(4)), LiveMoocExercise.selections(draft));
        var fields = questions.stream().map(q -> new ReviewVision.Field(q.kind(), q.choices().size())).toList();
        var eleven = java.util.Collections.nCopies(11, new ReviewVision.Field(Kind.SINGLE, 4));
        assertEquals("D", ReviewVision.decode(ANSWERS.replace("}", ",\"Q11\":\"D\"}"), eleven).get(10));
        var invalid = new AtomicInteger();
        assertThrows(IllegalArgumentException.class, () -> ReviewVision.decode(ANSWERS, eleven, invalid::set));
        assertEquals(11, invalid.get());
        assertThrows(IllegalArgumentException.class, () -> ReviewVision.decode(response.replace("CA", "AE"),
                fields, invalid::set));
        assertEquals(2, invalid.get());
        for (String bad : List.of(response.replace("CA", "AA"), response.replace("CA", "AE"),
                response.replace("Q1", "Q2"), response.replace("B", "AB"), response.replace("B", "D"),
                response.replace("\"Q2\":\"CA\",", "")))
            assertThrows(IllegalArgumentException.class, () -> ReviewVision.decode(bad, fields));
    }

    @Test void rejectsMissingDuplicateOrSensitiveContent() throws Exception {
        for (var bad : List.of("{}", ANSWERS.replace("Q10", "Q1"), ANSWERS.replace("\"D\"", "\"\""),
                ANSWERS.replace("\"C\"", "\"AC\"")))
            assertThrows(IllegalArgumentException.class, () -> ReviewVision.decode(bad));
        var client = new DeepSeekStudy(temp, (path, bytes) -> fail("Unexpected request"));
        var list = sample();
        var shots = java.util.Collections.nCopies(10, list.getFirst().prompt().get(1));
        list.set(0, new Question(0, List.of(text("https"), text("://example.org")), list.getFirst().choices()));
        assertEquals(Reason.SENSITIVE, assertThrows(Failure.class, () -> client.review(list)).reason());
        assertEquals(Reason.SENSITIVE, assertThrows(Failure.class, () -> client.graded(list, shots)).reason());
        list.removeLast();
        assertEquals(Reason.INCOMPLETE, assertThrows(Failure.class, () -> client.review(list)).reason());
    }
}
