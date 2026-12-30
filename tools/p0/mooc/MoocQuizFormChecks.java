import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import org.quietcampus.core.StudyQuiz;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

/** Pure JVM test doubles. No Playwright driver, browser instance, persisted profile or external data. */
final class MoocQuizFormChecks {
    private static int checks;
    private static final List<MoocFirstWeek.Item> ITEMS = List.of(0, 2, 3, 5, 7, 8, 9).stream()
            .map(index -> item(index, "合成题 " + index)).toList();
    private static final List<String> ANSWERS = List.of("B", "", "C", "A", "D", "", "D");
    private static final List<String> SKIP = Collections.nCopies(ITEMS.size(), "");
    private static final Set<Integer> EXPECTED = Set.of(1, 14, 20, 31, 39);

    private static MoocFirstWeek.Item item(int ordinal, String prompt) {
        return new MoocFirstWeek.Item(ordinal, new StudyQuiz.Question(
                StudyQuiz.Kind.SINGLE, prompt, List.of("甲", "乙", "丙", "丁")));
    }

    @FunctionalInterface
    private interface Call { Object invoke(String method, Object[] args); }

    private static <T> T stub(Class<T> type, Call call) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (self, method, args) -> call.invoke(method.getName(), args)));
    }

    private static final class Form {
        final ArrayList<MoocFirstWeek.Item> current = new ArrayList<>(ITEMS);
        final Set<Integer> selected = new TreeSet<>();
        final List<Integer> written = new ArrayList<>();
        int brokenControl = -1;
        int badHandle = -1;
        int reads;
        boolean silentlyDrop;
        boolean lostReceipt;
        boolean extraSelection;
        boolean editAfterFirst;
        boolean editBetweenReads;
        boolean reorderAfterFirst;
        boolean navigation;
        boolean shorter;

        final Page page = stub(Page.class, (method, args) -> switch (method) {
            case "url" -> navigation && !written.isEmpty() ? MoocSession.HOME + "#changed" : MoocSession.HOME;
            case "locator" -> {
                if (!args[0].equals("li input[type=radio]:visible")) throw new AssertionError("Unexpected selector");
                yield controls(-1);
            }
            case "waitForCondition" -> {
                if (!((BooleanSupplier) args[0]).getAsBoolean()) throw new AssertionError("Missing controls");
                yield null;
            }
            case "evaluate" -> {
                if (!args[1].equals(Map.of("one", false, "locked", false))) throw new AssertionError("Wrong mode");
                reads++;
                if (editBetweenReads && reads == 2) current.set(0, item(0, "被替换的题"));
                var questions = current.stream().map(row -> Map.of("ordinal", row.ordinal(),
                        "prompt", row.question().prompt(), "options", row.question().options())).toList();
                yield Map.of("stats", Map.of("groups", 10, "richPrompts", 10, "richOptions", 40, "labels", 40),
                        "questions", questions);
            }
            default -> throw new AssertionError("Unexpected page operation: " + method);
        });

        private Locator controls(int index) {
            return stub(Locator.class, (method, args) -> switch (method) {
                case "count" -> 40;
                case "nth" -> controls((int) args[0]);
                case "elementHandle" -> handle(index);
                case "evaluateAll" -> {
                    var values = new ArrayList<Boolean>();
                    for (int i = 0; i < (shorter ? 39 : 40); i++) {
                        values.add(i == brokenControl ? null : selected.contains(i));
                    }
                    yield values;
                }
                default -> throw new AssertionError("Unexpected locator operation: " + method);
            });
        }

        private ElementHandle handle(int index) {
            return stub(ElementHandle.class, (method, args) -> switch (method) {
                case "evaluate" -> {
                    var item = current.stream().filter(row -> row.ordinal() == index / 4).findFirst().orElseThrow();
                    yield index != badHandle && args[1].equals(List.of(index, item.question().prompt(),
                            item.question().options().get(index % 4)));
                }
                case "check" -> {
                    if (index < 0 || index >= 40 || selected.contains(index)) throw new AssertionError("Wrong control");
                    written.add(index);
                    if (!silentlyDrop) selected.add(index);
                    if (extraSelection) selected.add(4);
                    if (editAfterFirst) current.set(2, item(3, "题目变化"));
                    if (reorderAfterFirst) {
                        var old = current.get(2);
                        current.set(2, new MoocFirstWeek.Item(old.ordinal(), new StudyQuiz.Question(
                                StudyQuiz.Kind.SINGLE, old.question().prompt(), old.question().options().reversed())));
                    }
                    if (lostReceipt) throw new PlaywrightException("Synthetic failure after selecting");
                    yield null;
                }
                case "isChecked" -> selected.contains(index);
                case "dispose" -> null;
                default -> throw new AssertionError("Unexpected interaction: " + method);
            });
        }
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }

    private static void reject(Runnable operation) {
        try {
            operation.run();
            throw new AssertionError("Unexpected success at " + (checks + 1));
        } catch (ConcurrentModificationException | IllegalArgumentException | IllegalStateException expected) {
            checks++;
        }
    }

    private static void roundTrip() {
        var form = new Form();
        check(MoocQuizForm.fill(form.page, ITEMS, ANSWERS) == 5);
        check(form.selected.equals(EXPECTED));
        check(form.written.equals(List.of(1, 14, 20, 31, 39)));
        check(form.reads >= 2 * (form.written.size() * 2 + 2));
        check(MoocQuizForm.verify(form.page, ITEMS, ANSWERS) == 5);
        check(MoocQuizForm.verify(form.page, ITEMS, ANSWERS) == 5);
        reject(() -> MoocQuizForm.fill(form.page, ITEMS, ANSWERS));
        reject(() -> MoocQuizForm.verify(form.page, ITEMS, SKIP));
        check(form.written.size() == 5 && form.selected.equals(EXPECTED));
        form.selected.add(4);
        reject(() -> MoocQuizForm.verify(form.page, ITEMS, ANSWERS));
        form.selected.remove(4);
        form.selected.remove(39);
        reject(() -> MoocQuizForm.verify(form.page, ITEMS, ANSWERS));
        check(form.written.size() == 5);
        var blank = new Form();
        check(MoocQuizForm.fill(blank.page, ITEMS, SKIP) == 0);
        check(MoocQuizForm.verify(blank.page, ITEMS, SKIP) == 0);
        check(blank.written.isEmpty());
    }

    private static void invalidRequests() {
        var form = new Form();
        for (String bad : List.of("a", "AB", "A ", " D", "E", "0", "Ａ", "\n", "跳过")) {
            var answers = new ArrayList<>(ANSWERS);
            answers.set(answers.size() - 1, bad);
            reject(() -> MoocQuizForm.fill(form.page, ITEMS, answers));
        }
        var invalid = new ArrayList<>(ANSWERS);
        invalid.set(6, null);
        reject(() -> MoocQuizForm.fill(form.page, ITEMS, invalid));
        reject(() -> MoocQuizForm.fill(form.page, ITEMS, ANSWERS.subList(0, 6)));
        reject(() -> MoocQuizForm.fill(form.page, ITEMS.reversed(), ANSWERS));
        for (var item : List.of(item(-1, "无效"), item(10, "范围外"), item(8, "重复"),
                new MoocFirstWeek.Item(9, new StudyQuiz.Question(StudyQuiz.Kind.MULTIPLE, "多选", List.of("1","2","3","4"))),
                new MoocFirstWeek.Item(9, new StudyQuiz.Question(StudyQuiz.Kind.SINGLE, "缺选项", List.of("1","2","3"))))) {
            var list = new ArrayList<>(ITEMS);
            list.set(6, item);
            reject(() -> MoocQuizForm.fill(form.page, list, ANSWERS));
        }
        check(form.written.isEmpty() && form.reads == 0);
    }

    private static void beforeInteraction() {
        for (int i = 0; i < 40; i++) {
            var existing = new Form();
            existing.selected.add(i);
            reject(() -> MoocQuizForm.fill(existing.page, ITEMS, ANSWERS));
            check(existing.written.isEmpty() && existing.selected.equals(Set.of(i)));
        }
        for (int n = 0; n < 6; n++) {
            var form = new Form();
            switch (n) {
                case 0 -> form.badHandle = 1;
                case 1 -> form.current.set(0, item(0, "题干已改"));
                case 2 -> form.brokenControl = 39;
                case 3 -> form.shorter = true;
                case 4 -> form.editBetweenReads = true;
                case 5 -> form.current.removeLast();
            }
            reject(() -> MoocQuizForm.fill(form.page, ITEMS, ANSWERS));
            check(form.written.isEmpty());
        }
        var paused = new Form();
        Thread.currentThread().interrupt();
        try {
            reject(() -> MoocQuizForm.fill(paused.page, ITEMS, ANSWERS));
            check(paused.written.isEmpty() && Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    private static void afterFirstInteraction() {
        for (int n = 0; n < 7; n++) {
            var form = new Form();
            switch (n) {
                case 0 -> form.silentlyDrop = true;
                case 1 -> form.lostReceipt = true;
                case 2 -> form.extraSelection = true;
                case 3 -> form.editAfterFirst = true;
                case 4 -> form.reorderAfterFirst = true;
                case 5 -> form.navigation = true;
                case 6 -> form.badHandle = 14;
            }
            reject(() -> MoocQuizForm.fill(form.page, ITEMS, ANSWERS));
            check(form.written.equals(List.of(1)));
            if (!form.selected.isEmpty()) {
                reject(() -> MoocQuizForm.fill(form.page, ITEMS, ANSWERS));
                check(form.written.size() == 1);
            }
        }
    }

    public static void main(String[] args) {
        if (args.length != 0) throw new IllegalArgumentException("Fixtures only");
        roundTrip();
        invalidRequests();
        beforeInteraction();
        afterFirstInteraction();
        System.out.printf("MOOC_FORM_MEMORY_OK checks=%d controls=40%n", checks);
    }
}
