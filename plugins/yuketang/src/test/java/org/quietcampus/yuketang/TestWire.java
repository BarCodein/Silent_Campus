package org.quietcampus.yuketang;

import com.google.gson.Gson;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class TestWire {
    static final Gson GSON = new Gson();
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static final Instant NOW = Instant.parse("2026-12-30T08:00:00Z");

    private TestWire() {
    }

    static Clock fixedClock() {
        return Clock.fixed(NOW, ZONE);
    }

    static SourceBinding binding(String deployment, String account, String classId) {
        return binding(deployment, account, classId, classId);
    }

    static SourceBinding binding(String deployment, String account, String classId, String scopeAlias) {
        return new SourceBinding(new SourceKey(YuketangPlugin.ID, account, scopeAlias),
                deployment, account, classId);
    }

    static YuketangPlugin plugin(YuketangTransport transport, SourceBinding... bindings) {
        return new YuketangPlugin(transport, List.of(bindings), fixedClock(), ZONE);
    }

    static String json(Object value) {
        return GSON.toJson(value);
    }

    static Map<String, Object> historyFields(SourceBinding binding, String lessonId, String recordId,
                                             long revision, String title, String body, String progress) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("deployment", binding.deployment());
        fields.put("account", binding.account());
        fields.put("classId", binding.classId());
        fields.put("lessonId", lessonId);
        fields.put("recordId", recordId);
        fields.put("revision", revision);
        fields.put("title", title);
        fields.put("body", body);
        fields.put("progress", progress);
        fields.put("dueAt", null);
        return fields;
    }

    static String historyRecord(SourceBinding binding, String lessonId, String recordId,
                                long revision, String title, String body, String progress) {
        return json(historyFields(binding, lessonId, recordId, revision, title, body, progress));
    }

    static String discoveryJson(List<Map<String, Object>> lessons) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("lessons", lessons);
        return json(root);
    }

    static Map<String, Object> discoveryFields(SourceBinding binding, String lessonId, String status,
                                               long ordinal, long revision, String title) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("deployment", binding.deployment());
        fields.put("account", binding.account());
        fields.put("classId", binding.classId());
        fields.put("lessonId", lessonId);
        fields.put("status", status);
        fields.put("ordinal", ordinal);
        fields.put("revision", revision);
        fields.put("title", title);
        return fields;
    }

    static Map<String, Object> bindingFields(SourceBinding binding) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("deployment", binding.deployment());
        fields.put("account", binding.account());
        fields.put("classId", binding.classId());
        return fields;
    }

    static String emptyDiscovery() {
        return discoveryJson(List.of());
    }

    static String catalogJson(SourceBinding binding, boolean unpublished, List<Map<String, Object>> quizzes) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("unpublished", unpublished);
        root.put("binding", bindingFields(binding));
        root.put("quizzes", quizzes);
        return json(root);
    }

    static String emptyQuizCatalog(SourceBinding binding) {
        return catalogJson(binding, false, List.of());
    }

    static Map<String, Object> quizFields(String quizId, String lessonId, long revision, String title,
                                          String reviewState, String previewBatchId) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("quizId", quizId);
        fields.put("lessonId", lessonId);
        fields.put("revision", revision);
        fields.put("kind", "INDEPENDENT_QUIZ");
        fields.put("title", title);
        fields.put("progress", "OPEN");
        fields.put("reviewState", reviewState);
        fields.put("answered", false);
        fields.put("selectSubmits", false);
        fields.put("missingImages", false);
        fields.put("previewBatchId", previewBatchId);
        fields.put("dueAt", null);
        return fields;
    }

    static Map<String, Object> eventFields(String frameId, SourceBinding binding, String lessonId,
                                           long lessonOrdinal, long sequence, String kind) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("frameId", frameId);
        fields.put("deployment", binding.deployment());
        fields.put("account", binding.account());
        fields.put("classId", binding.classId());
        fields.put("lessonId", lessonId);
        fields.put("lessonOrdinal", lessonOrdinal);
        fields.put("sequence", sequence);
        fields.put("kind", kind);
        return fields;
    }

    static Map<String, Object> choiceFields(String choiceId, String text) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("choiceId", choiceId);
        fields.put("text", text);
        return fields;
    }

    static Map<String, Object> questionFields(String questionId, String kind, String prompt, String pageId,
                                              List<Map<String, Object>> choices) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("questionId", questionId);
        fields.put("kind", kind);
        fields.put("prompt", prompt);
        fields.put("pageId", pageId);
        fields.put("choices", choices);
        fields.put("imageRequired", false);
        fields.put("imageComplete", true);
        return fields;
    }

    static Map<String, Object> frameFields(String frameId, int pageIndex, String pageId,
                                           List<Map<String, Object>> questions) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("frameId", frameId);
        fields.put("pageIndex", pageIndex);
        fields.put("pageId", pageId);
        fields.put("questions", questions);
        return fields;
    }

    static Map<String, Object> previewMetadataFields(SourceBinding binding, String lessonId, String quizId,
                                                     String previewId, long revision, int pageCount) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("deployment", binding.deployment());
        fields.put("account", binding.account());
        fields.put("classId", binding.classId());
        fields.put("lessonId", lessonId);
        fields.put("quizId", quizId);
        fields.put("previewId", previewId);
        fields.put("revision", revision);
        fields.put("reviewState", "ENDED_READONLY");
        fields.put("answered", false);
        fields.put("selectSubmits", false);
        fields.put("missingImages", false);
        fields.put("pageCount", pageCount);
        return fields;
    }

    static final class FakeTransport implements YuketangTransport {
        @FunctionalInterface
        interface HistoryHandler {
            HistoryPage handle(HistoryRequest request) throws InputFailure, InterruptedException;
        }

        @FunctionalInterface
        interface DiscoveryHandler {
            String handle(DiscoveryRequest request) throws InputFailure, InterruptedException;
        }

        @FunctionalInterface
        interface CatalogHandler {
            String handle(QuizCatalogRequest request) throws InputFailure, InterruptedException;
        }

        @FunctionalInterface
        interface PreviewHandler {
            QuizPreviewPage handle(QuizPreviewRequest request) throws InputFailure, InterruptedException;
        }

        HistoryHandler history = request -> new HistoryPage(List.of(), Optional.empty(), false, true, false);
        DiscoveryHandler discovery = request -> TestWire.emptyDiscovery();
        CatalogHandler catalog = request -> TestWire.emptyQuizCatalog(request.binding());
        PreviewHandler preview = request -> {
            throw new AssertionError("Unexpected preview request");
        };

        int historyCalls;
        int discoveryCalls;
        int catalogCalls;
        int previewCalls;
        int closeCalls;
        final List<HistoryRequest> historyRequests = new ArrayList<>();
        final List<DiscoveryRequest> discoveryRequests = new ArrayList<>();
        final List<QuizCatalogRequest> catalogRequests = new ArrayList<>();
        final List<QuizPreviewRequest> previewRequests = new ArrayList<>();

        @Override
        public HistoryPage fetchHistory(HistoryRequest request) throws InputFailure, InterruptedException {
            historyCalls++;
            historyRequests.add(request);
            return history.handle(request);
        }

        @Override
        public String fetchDiscovery(DiscoveryRequest request) throws InputFailure, InterruptedException {
            discoveryCalls++;
            discoveryRequests.add(request);
            return discovery.handle(request);
        }

        @Override
        public String fetchQuizCatalog(QuizCatalogRequest request) throws InputFailure, InterruptedException {
            catalogCalls++;
            catalogRequests.add(request);
            return catalog.handle(request);
        }

        @Override
        public QuizPreviewPage fetchQuizPreview(QuizPreviewRequest request)
                throws InputFailure, InterruptedException {
            previewCalls++;
            previewRequests.add(request);
            return preview.handle(request);
        }

        @Override
        public void close() {
            closeCalls++;
        }
    }
}
