package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;

class MoocQuestionFragmentsTest {
    private static final SourceKey SOURCE = new SourceKey("mooc", "demo", "sample13");
    private static final ItemKey QUIZ = new ItemKey(SOURCE, "quiz-13");
    private static final ItemKey WORK = new ItemKey(SOURCE, "work-13");
    private static final QuizInput.Target QUIZ_TARGET = new QuizInput.Target(QUIZ, 3, "copy-13");
    private static final QuizInput.Target WORK_TARGET = new QuizInput.Target(WORK, 3, "text-13");
    private static final String COMMON_QUIZ = """
            <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="quiz-13" data-revision="3" data-attempt="copy-13">
              <section data-q="q7" data-kind="SINGLE"><p data-prompt>二加三等于多少？</p><span data-choice="v8">四</span><span data-choice="v1">五</span></section>
              <section data-q="q2" data-kind="MULTIPLE"><p data-prompt>选出偶数。</p><span data-choice="c6">二</span><span data-choice="c4">三</span><span data-choice="c1">四</span></section>
              <section data-q="q9" data-kind="FILL"><p data-prompt>一分钟有多少秒？</p></section>
              <section data-q="q1" data-kind="OPEN"><p data-prompt>写出路程关系。</p></section>
            </main>
            """;
    private static final String COMMON_WORK = """
            <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13">
              <div data-requirements>用一句话写出匀速直线运动的路程关系。</div>
            </main>
            """;

    private static Playwright driver;
    private static Browser browser;

    @BeforeAll static void open() {
        driver = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = driver.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync",
                        "--disable-extensions")));
    }

    @AfterAll static void close() {
        if (browser != null) browser.close();
        if (driver != null) driver.close();
    }

    @Test void gradedPaperIgnoresOwnerDeclarationButStillRequiresStart() throws Exception {
        try (var offline = new OfflinePage("<h1>第六周单元测试</h1><p>计入成绩</p>", true)) {
            var page = offline.page;
            assertEquals(MoocExercise.EntryStop.GRADE, MoocExercisePaper.entryStop(page));
            assertEquals(MoocExercise.EntryStop.NONE, MoocExercisePaper.entryStop(page, true));
            var paper = new MoocExercisePaper(page, QUIZ_TARGET, "第六周单元测试", (k,v) -> {}, true);
            paper.verifyDocument();
            page.evaluate("document.body.insertAdjacentHTML('beforeend','<p>学术诚信，我承诺独立完成</p><button>开始测验</button>')");
            assertEquals(MoocExercise.EntryStop.START_PAGE, MoocExercisePaper.entryStop(page, true));
            assertThrows(InputFailure.class, paper::verifyDocument);
            page.evaluate("document.querySelector('button').remove()");
            paper.verifyDocument();
        }
    }

    @Test void recoveryPaperAllowsExistingAnswersOnlyForExplicitRecovery() throws Exception {
        try (var offline = new OfflinePage(
                "<h1>第六周单元测试</h1><p>已作答9</p><input type=radio checked>", true)) {
            var strict = new MoocExercisePaper(offline.page, QUIZ_TARGET, "第六周单元测试", (k,v) -> {}, true);
            assertThrows(InputFailure.class, strict::verifyDocument);
            var recovery = new MoocExercisePaper(
                    offline.page, QUIZ_TARGET, "第六周单元测试", (k,v) -> {}, true, true);
            recovery.verifyDocument();
            offline.page.locator("p").evaluate("e => e.remove()");
            assertThrows(InputFailure.class, strict::verifyDocument);
            recovery.verifyDocument();
            offline.page.locator("input").evaluate("e => e.checked = false");
            strict.verifyDocument();
        }
    }

    @Test void onlyOwnerEntryCountsAndInstructionsStayReadOnly() {
        try (var offline = new OfflinePage("""
                <button id=other>查看</button><button id=enter>前往作答</button>
                <div>取最高得分作为最终成绩</div><label><input type=checkbox checked>我承诺独立完成</label>
                <textarea placeholder="反馈"></textarea><a>开始测验</a>
                """, true)) {
            var page = offline.page;
            var watched = MoocExercise.watchEntry(page.locator("#enter"));
            try {
                page.click("#other");
                page.locator("#enter").evaluate("e=>e.click()");
                assertEquals(0, watched.evaluate("s=>s.clicks"));
                page.click("#enter");
                assertEquals(1, watched.evaluate("s=>s.clicks"));
                assertEquals(MoocExercise.Arrival.INTRO, MoocExercise.arrival(page));
                assertEquals(MoocExercise.EntryStop.PLEDGE_AND_GRADE, MoocExercisePaper.entryStop(page));
                assertTrue(page.locator("input").isChecked());
                page.setContent("<label><input type=checkbox>依照学术诚信条款</label>");
                assertEquals(MoocExercise.EntryStop.PLEDGE, MoocExercisePaper.entryStop(page));
                assertFalse(page.locator("input").isChecked());
                page.setContent("<p>取最高分作为最终成绩</p>");
                assertEquals(MoocExercise.EntryStop.GRADE, MoocExercisePaper.entryStop(page));
                page.setContent("<p>不计入成绩</p><button>开始测验</button>");
                assertEquals(MoocExercise.EntryStop.START_PAGE, MoocExercisePaper.entryStop(page));
                page.setContent("<button hidden>开始测验</button><p>不计入成绩</p>");
                assertEquals(MoocExercise.EntryStop.NONE, MoocExercisePaper.entryStop(page));
                assertEquals(0, offline.requests.get());
            } finally {
                watched.dispose();
            }
        }
    }

    @Test void illustratedHistoryKeepsPositionsAndOnlyComparesExplicitKeys() throws Exception {
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            html.append("<section><div class='j-title j-richTxt'><div class=f-richEditorText>合成问题").append(i);
            if (i == 0) html.append("<img>后缀x<sup>2</sup>");
            if (i == 1) html.append("<svg width=25 height=20><rect width=20 height=20 /></svg>");
            html.append("</div></div><ul>");
            for (int j = 0; j < 4; j++) {
                html.append("<li><input type=radio checked disabled><span class=f-richEditorText>");
                if (i == 2 && j == 1) html.append("<canvas width=30 height=20></canvas>");
                else html.append("选项").append(j);
                html.append("</span></li>");
            }
            html.append("</ul><aside>我的答案：C</aside><div class=analysis><span>正确答案：A</span></div>");
            if (i == 0) html.append("<p>标准答案：B</p>");
            if (i == 1) html.append("<div>正确答案：D</div><div>标准答案：C</div>");
            if (i == 2) html.append("<label>正确答案：</label><b>C</b>");
            html.append("</section>");
        }
        try (var offline = new OfflinePage(html.toString(), true)) {
            var page = offline.page;
            page.evaluate("""
                    async () => {
                        document.querySelectorAll('input').forEach(r =>
                            Object.defineProperty(r,'checked',{get(){throw Error('prior choice accessed')}}));
                        const canvas = document.querySelector('canvas');
                        canvas.getContext('2d').fillRect(2,2,15,15);
                        const image = document.querySelector('img');
                        canvas.width = 31;
                        canvas.getContext('2d').fillRect(2,2,15,15);
                        image.src = window.testImage = canvas.toDataURL();
                        canvas.width = 30;
                        canvas.getContext('2d').fillRect(2,2,15,15);
                        await image.decode();
                    }
                    """);
            var counts = new java.util.HashMap<String,Integer>();
            var document = page.evaluateHandle("document");
            MoocReview.Batch batch;
            try {
                // Forty disabled radios can precede the final title and its decoded image.
                page.evaluate("""
                        () => {
                            document.querySelector('.j-title').classList.remove('j-richTxt');
                            document.querySelector('img').removeAttribute('src');
                            document.body.insertAdjacentHTML('beforeend',
                                '<div class=pagination hidden></div><div aria-busy=true>加载中</div>');
                        }
                        """);
                invalid(() -> MoocReviewDocument.read(document, counts::put));
                assertEquals(1, counts.get("REVIEW_BLOCKER"));
                assertEquals(1, counts.get("REVIEW_READ_DOC"));
                assertEquals(40, counts.get("REVIEW_READ_DISABLED"));
                assertEquals(9, counts.get("REVIEW_READ_TITLES"));
                assertEquals(1, counts.get("REVIEW_READ_PAGER"));
                assertEquals(0, counts.get("REVIEW_READ_PAGER_VISIBLE"));
                assertEquals(1, counts.get("REVIEW_READ_BUSY_VISIBLE"));
                MoocReviewDocument.awaitStable(page, document, (key, n) -> {
                    counts.put(key, n);
                    if (key.equals("REVIEW_PRE_DOC")) page.evaluate("""
                            async () => {
                                document.querySelector('.j-title').classList.add('j-richTxt');
                                document.querySelector('[aria-busy]').hidden = true;
                                const img = document.querySelector('img');
                                img.src = window.testImage;
                                await img.decode();
                            }
                            """);
                });
                assertEquals(1, counts.get("REVIEW_READY_PAGER"));
                assertEquals(0, counts.get("REVIEW_READY_PAGER_VISIBLE"));
                assertEquals(10, counts.get("REVIEW_READY_TITLES"));
                assertEquals(40, counts.get("REVIEW_READY_RADIOS"));
                assertEquals(3, counts.get("REVIEW_READY_MEDIA"));
                assertEquals(0, counts.get("REVIEW_READY_BROKEN"));
                assertEquals(1, counts.get("REVIEW_READY_BUSY"));
                assertEquals(0, counts.get("REVIEW_READY_BUSY_VISIBLE"));
                assertEquals(0, counts.get("REVIEW_READY_BUSY_RELEVANT"));
                page.evaluate("document.querySelector('section').append(document.querySelector('[aria-busy]'))");
                invalid(() -> MoocReviewDocument.read(document, counts::put));
                assertEquals(1, counts.get("REVIEW_READ_BUSY_RELEVANT"));
                page.evaluate("document.body.append(document.querySelector('[aria-busy]'))");
                page.evaluate("document.querySelector('[aria-busy]').hidden = false");
                invalid(() -> MoocReviewDocument.read(document, counts::put));
                assertEquals(1, counts.get("REVIEW_READ_BUSY_VISIBLE"));
                page.evaluate("document.querySelector('[aria-busy]').hidden = true");
                // Simulate a decoded cross-origin image with other page pixels covering it.
                page.evaluate("""
                        () => {
                            const img = document.querySelector('img');
                            img.style.cssText = 'position:relative;z-index:0';
                            const mask = document.createElement('i');
                            const b = img.getBoundingClientRect();
                            mask.style.cssText = 'position:absolute;top:'+b.top+'px;left:'+b.left+'px;width:15px;height:16px;background:red;z-index:2';
                            document.body.append(mask);
                            window.originalEncode = HTMLCanvasElement.prototype.toDataURL;
                            HTMLCanvasElement.prototype.toDataURL = function(...args) {
                                if (this.width === img.naturalWidth) throw new DOMException('', 'SecurityError');
                                return originalEncode.apply(this,args);
                            };
                        }
                        """);
                batch = MoocReviewDocument.read(document, counts::put);
                assertEquals(1, counts.get("REVIEW_IMAGE_CANVAS"));
                assertTrue((Boolean) page.evaluate("document.documentElement.lastElementChild===document.body"));
                page.evaluate("() => { document.querySelector('i').remove(); HTMLCanvasElement.prototype.toDataURL=originalEncode; }");
            } finally {
                document.dispose();
            }
            try (batch) {
                var questions = batch.questions();
                assertEquals(10, questions.size());
                assertEquals(3, counts.get("REVIEW_ILLUSTRATED"));
                assertEquals(3, counts.get("REVIEW_PNG"));
                assertEquals(40, counts.get("REVIEW_CHOICES"));
                var prompt = questions.getFirst().prompt();
                assertEquals(3, prompt.size());
                assertEquals("合成问题0", prompt.getFirst().text());
                assertEquals("后缀x^{2}", prompt.getLast().text());
                byte[] copy = prompt.get(1).png();
                copy[0] = 0;
                assertEquals((byte) 137, prompt.get(1).png()[0]);
                var png = new javax.imageio.stream.MemoryCacheImageInputStream(
                        new java.io.ByteArrayInputStream(prompt.get(1).png()));
                var bitmap = javax.imageio.ImageIO.read(png);
                assertEquals(0xffffffff, bitmap.getRGB(0,0));
                assertEquals(0xff000000, bitmap.getRGB(5,5));
                assertTrue(questions.get(2).choices().get(1).getFirst().png().length > 0);
                assertEquals("选项2", questions.get(2).choices().get(2).getFirst().text());
                assertFalse(questions.toString().contains("合成"));
                assertThrows(UnsupportedOperationException.class, () -> questions.getFirst().choices().getFirst().clear());
                var guesses = new java.util.HashMap<Integer,String>();
                for (int i = 0; i < 10; i++) guesses.put(i, "B");
                assertEquals(new MoocReview.Score(2, 1), batch.compare(guesses));
            }
            assertThrows(IllegalStateException.class, batch::questions);
            invalid(() -> MoocReviewDocument.read(page, (key, n) -> {
                counts.put(key, n);
                if (key.equals("REVIEW_PNG")) {
                    page.locator("canvas").evaluate("""
                            e => {
                                const item = e.closest('li');
                                item.parentElement.append(item);
                            }
                            """);
                }
            }));
            assertEquals(2, counts.get("REVIEW_CHANGED_ROW"));
            assertEquals(4, counts.get("REVIEW_CHANGED_FIELD"));
            assertEquals(0, offline.requests.get());
            page.locator("img").evaluate("e => e.removeAttribute('src')");
            invalid(() -> MoocReviewDocument.read(page, counts::put));
            assertEquals(1, counts.get("REVIEW_MISSING_MEDIA"));
            assertEquals(0, counts.get("REVIEW_FAILED_FIELD"));
            page.locator("img").evaluate("e => e.replaceWith('我的答案：A')");
            invalid(() -> MoocReviewDocument.read(page, counts::put));
            assertEquals(3, counts.get("REVIEW_BLOCKER"));
        }
    }

    @Test void historySkipsPicturesAndNeverReadsExistingAnswers() throws Exception {
        var source = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            source.append("<section><div class='j-title j-richTxt'>合成问题").append(i);
            if (i == 1) source.append("<svg></svg>");
            source.append("</div><ul>");
            for (String option : List.of("甲", "乙", "丙", "丁"))
                source.append("<li><input type=radio disabled checked><span class=f-richEditorText>")
                        .append(option).append("</span></li>");
            source.append("</ul><aside>答案解析：不可提取</aside></section>");
        }
        List<MoocExercise.ReviewQuestion> plain;
        try (var offline = new OfflinePage(source.toString())) {
            var page = offline.page;
            page.evaluate("""
                    () => document.querySelectorAll('input').forEach(r =>
                        Object.defineProperty(r,'checked',{get(){throw Error('prior choice accessed')}}))
                    """);
            plain = MoocExercisePaper.history(page, (key, count) -> {});
            assertEquals(9, plain.size());
            assertEquals(2, plain.get(1).index());
            assertEquals("合成问题2", plain.get(1).prompt());
            assertEquals(List.of("甲", "乙", "丙", "丁"), plain.get(1).choices());
            page.locator("input").first().evaluate("e => e.disabled=false");
            assertThrows(InputFailure.class, () -> MoocExercisePaper.history(page, (key, count) -> {}));
        }
        var copy = MoocHistoryRehearsal.replay(plain, List.of("C","A","B","D","","C","A","D","C"));
        assertEquals(new MoocHistoryRehearsal.Counts(8, 2, 0), copy);
    }

    @Test void attemptWaitSeparatesHiddenNativeInputsFromVisibleChoicesAndFrames() {
        try (var offline = new OfflinePage("""
                <div class="j-title j-richTxt">合成题干<svg></svg></div>
                <label><input type=radio hidden>甲</label><input type=radio hidden id=b><label for=b>乙</label>
                <input type=radio hidden><iframe srcdoc="<input type=radio>"></iframe>
                """)) {
            var page = offline.page;
            assertEquals(0, page.locator("input[type=radio]:visible").count());
            assertEquals(MoocExercise.Arrival.READY, MoocExercise.arrival(page));
            var counts = new java.util.HashMap<String, Integer>();
            MoocExercisePaper.describe(page, "", counts::put);
            assertEquals(3, counts.get("RADIOS"));
            assertEquals(0, counts.get("VISIBLE_RADIOS"));
            assertEquals(2, counts.get("HIDDEN_LABELED"));
            assertEquals(1, counts.get("FRAMES"));
            assertEquals(1, counts.get("MEDIA"));
            assertEquals(0, page.locator(":checked").count());
            page.setContent("<button>登录/注册</button>");
            assertEquals(MoocExercise.Arrival.LOGIN, MoocExercise.arrival(page));
            page.setContent("<dialog open>确认</dialog>");
            assertEquals(MoocExercise.Arrival.DIALOG, MoocExercise.arrival(page));
            page.setContent("<p>安全验证</p><input type=radio>");
            assertEquals(MoocExercise.Arrival.CHALLENGE, MoocExercise.arrival(page));
            page.setContent("<iframe></iframe>");
            assertEquals(MoocExercise.Arrival.WAIT, MoocExercise.arrival(page));
            for (String blocker : List.of("本次计分", "诚信承诺", "限时作答", "<iframe></iframe>")) {
                page.setContent("<h1>合成标题</h1>" + blocker);
                var paper = new MoocExercisePaper(page, QUIZ_TARGET, "合成标题", (k,v) -> fail());
                invalid(paper::verifyDocument);
            }
            page.setContent("<h1>合成标题</h1><textarea hidden></textarea>"
                    + "<div contenteditable=true hidden></div>");
            assertDoesNotThrow(() ->
                    new MoocExercisePaper(page, QUIZ_TARGET, "合成标题", (k, v) -> {}).verifyDocument());
            for (String control : List.of("<textarea></textarea>", "<div contenteditable=true></div>",
                    "<input type=checkbox>", "<div role=radio></div>")) {
                page.setContent("<h1>合成标题</h1>" + control);
                var paper = new MoocExercisePaper(page, QUIZ_TARGET, "合成标题", (k,v) -> fail());
                invalid(paper::verifyDocument);
            }
            assertEquals(0, offline.requests.get());
        }
    }

    @Test void commonFixturePreservesQuestionOrderStableIdsAndExactPlainText() throws Exception {
        try (var offline = new OfflinePage(COMMON_QUIZ)) {
            var sheet = MoocQuestionFragments.read(offline.page, QUIZ_TARGET);
            assertEquals(QUIZ_TARGET, sheet.target());
            assertEquals(List.of("q7", "q2", "q9", "q1"),
                    sheet.questions().stream().map(QuizInput.Question::id).toList());
            assertEquals(List.of(QuizInput.Kind.SINGLE, QuizInput.Kind.MULTIPLE,
                    QuizInput.Kind.FILL, QuizInput.Kind.OPEN),
                    sheet.questions().stream().map(QuizInput.Question::kind).toList());

            var q7 = sheet.questions().get(0);
            assertEquals("二加三等于多少？", q7.prompt());
            assertEquals(List.of("v8", "v1"), q7.choices().stream().map(QuizInput.Choice::id).toList());
            assertEquals(List.of("四", "五"), q7.choices().stream().map(QuizInput.Choice::text).toList());
            var q2 = sheet.questions().get(1);
            assertEquals("选出偶数。", q2.prompt());
            assertEquals(List.of("c6", "c4", "c1"), q2.choices().stream().map(QuizInput.Choice::id).toList());
            assertEquals(List.of("二", "三", "四"),
                    q2.choices().stream().map(QuizInput.Choice::text).toList());
            assertEquals("一分钟有多少秒？", sheet.questions().get(2).prompt());
            assertTrue(sheet.questions().get(2).choices().isEmpty());
            assertEquals("写出路程关系。", sheet.questions().get(3).prompt());
            assertTrue(sheet.questions().get(3).choices().isEmpty());

            var material = new StringBuilder();
            for (var question : sheet.questions()) {
                material.append(question.prompt());
                for (var choice : question.choices()) material.append(choice.text());
            }
            assertFalse(material.toString().contains("copy-13"));
            assertFalse(material.toString().contains("quiz-13"));
            assertFalse(material.toString().contains("sample13"));
            assertFalse(material.toString().contains("data-"));
            assertFalse(material.toString().contains("http"));
            assertEquals(0, offline.requests.get());
            assertEquals("about:blank", offline.page.url());
        }
    }

    @Test void livePaperAcceptsLabeledHiddenRadiosAndIgnoresHiddenBusyMarker() throws Exception {
        var html = new StringBuilder("<h1>合成标题</h1><div aria-busy=true hidden></div>");
        for (int i = 0; i < 10; i++) {
            html.append("<section><div class=\"j-title j-richTxt\">合成题目").append(i).append("</div><ul>");
            for (String option : List.of("甲", "乙", "丙", "丁"))
                html.append("<li><label><input type=radio name=q").append(i)
                        .append("><span class=f-richEditorText>").append(option).append("</span></label></li>");
            html.append("</ul></section>");
        }
        try (var offline = new OfflinePage(html.toString())) {
            var paper = new MoocExercisePaper(offline.page, QUIZ_TARGET, "合成标题", (k, v) -> {});
            assertDoesNotThrow(paper::verifyDocument);
            var sheet = assertDoesNotThrow(paper::snapshot);
            assertEquals(10, sheet.questions().size());
            assertEquals(40, sheet.questions().stream().mapToInt(q -> q.choices().size()).sum());
            offline.page.evaluate("document.querySelector('[aria-busy]').hidden=false");
            var busy = new MoocExercisePaper(offline.page, QUIZ_TARGET, "合成标题", (k, v) -> {});
            assertThrows(InputFailure.class, busy::snapshot);
            assertEquals(0, offline.requests.get());
        }
    }

    @Test void reflowKeepsInlineDiagramAndAllFourImageOnlyOptions() throws Exception {
        var parts = new java.util.ArrayList<MoocReview.Part>();
        var colors = List.of(0xff0000, 0x00ff00, 0x0000ff, 0xff00ff, 0x00ffff);
        for (int rgb : colors) {
            var image = new java.awt.image.BufferedImage(28, 24, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 24; y++)
                for (int x = 0; x < 28; x++) image.setRGB(x, y, rgb);
            var out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(image, "png", out);
            parts.add(new MoocReview.Part("", out.toByteArray()));
        }
        var choices = parts.subList(1, 5).stream().map(List::of).toList();
        var questions = java.util.stream.IntStream.range(0, 10).mapToObj(i -> new MoocReview.Question(i,
                List.of(new MoocReview.Part("示意图" + i, new byte[0]), parts.getFirst(),
                        new MoocReview.Part("若 x < y，选出对应图形", new byte[0])), choices)).toList();
        var shots = MoocQuestionLayout.render(driver, questions);
        var page = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(shots.getFirst().png()));
        var seen = new java.util.LinkedHashSet<Integer>();
        for (int y = 0; y < page.getHeight(); y += 3)
            for (int x = 0; x < page.getWidth(); x += 3) {
                int rgb = page.getRGB(x, y) & 0xffffff;
                if (colors.contains(rgb)) seen.add(rgb);
            }
        assertEquals(colors, List.copyOf(seen));
    }

    @Test void liveIllustratedReaderAndLabelClicksWorkOffline() throws Exception {
        var image = "<img width=3 height=3 src=\"data:image/gif;base64,"
                + "R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==\">";
        var html = new StringBuilder("<header><input type=text placeholder='搜索课程'></header><h1>合成标题</h1><aside><input type=text placeholder='课程笔记'></aside>");
        for (int i = 0; i < 10; i++) {
            html.append("<section><div class=\"j-title j-richTxt\">合成题目").append(i)
                    .append(i == 0 ? image : "").append("</div><ul>");
            for (String option : List.of("甲", "乙", "丙", "丁"))
                html.append("<li><label><input type=radio name=q").append(i)
                        .append("><span class=f-richEditorText>").append(option).append("</span></label></li>");
            html.append("</ul></section>");
        }
        try (var offline = new OfflinePage(html.toString())) {
            // The title's decoration is broken. The illustration inside the question is valid.
            offline.page.evaluate("""
                    () => {
                        const t = document.querySelector('.j-title');
                        t.innerHTML = '<img class="j-icon"><span class="f-richEditorText">' + t.innerHTML + '</span>';
                    }
                    """);
            var batch = MoocReviewDocument.readLiveStable(offline.page, (k, v) -> {});
            List<MoocReview.Question> questions;
            try (batch) {
                questions = batch.questions();
                assertEquals(10, questions.size());
                assertTrue(questions.getFirst().prompt().stream().anyMatch(p -> p.png().length > 0));
                assertEquals(40, questions.stream().mapToInt(q -> q.choices().size()).sum());
            }
            var picks = List.of(0, 1, 2, 3, 0, 1, 2, 3, 0, 1).stream().map(java.util.Set::of).toList();
            var paper = new MoocExercisePaper(offline.page, QUIZ_TARGET, "合成标题", (k, v) -> {}, true);
            paper.bind(questions);
            paper.select(0, picks.getFirst(), () -> {});
            offline.page.evaluate("document.body.insertAdjacentHTML('beforeend','<p>已作答1，草稿已自动保存</p>')");
            paper.verifyDocument();
            offline.page.locator("input[type=radio]").nth(4).check();
            assertThrows(InputFailure.class, paper::verifyDocument);
            offline.page.locator("input[type=radio]").nth(4).evaluate("r => r.checked=false");
            for (int i = 1; i < picks.size(); i++) paper.select(i, picks.get(i), () -> {});
            assertTrue(paper.sameSelections(picks));
            assertEquals(10, offline.page.locator("input[type=radio]:checked").count());
            offline.page.evaluate("document.querySelector('section').insertAdjacentHTML('beforeend','<input type=text>')");
            assertThrows(InputFailure.class, () -> MoocReviewDocument.readLiveStable(offline.page, (k, v) -> {}));
            assertEquals(0, offline.requests.get());
        }
    }

    @Test void liveStabilityAllowsImageByteChangesButStillRejectsTextChanges() throws Exception {
        var first = pixelPng(0xffffffff);
        var second = pixelPng(0xff000000);
        var image = "<img width=3 height=3 src=\"" + first + "\">";
        var html = new StringBuilder("<h1>合成标题</h1>");
        for (int i = 0; i < 10; i++) {
            html.append("<section><div class=\"j-title j-richTxt\">合成题目").append(i)
                    .append(i == 0 ? image : "").append("</div><ul>");
            for (String option : List.of("甲", "乙", "丙", "丁"))
                html.append("<li><label><input type=radio name=q").append(i)
                        .append("><span class=f-richEditorText>").append(option).append("</span></label></li>");
            html.append("</ul></section>");
        }
        var events = new ArrayList<String>();
        try (var offline = new OfflinePage(html.toString())) {
            var batch = MoocReviewDocument.readLiveStable(offline.page, (key, value) -> {
                events.add(key + "=" + value);
                if ("LIVE_PNG".equals(key)) {
                    offline.page.locator("img").evaluate("(e, src) => { e.src = src; }", second);
                    offline.page.waitForCondition(() -> Boolean.TRUE.equals(
                                    offline.page.locator("img").evaluate("e => e.complete && e.naturalWidth > 0")),
                            new Page.WaitForConditionOptions().setTimeout(3000));
                }
            });
            try (batch) {
                assertEquals(10, batch.questions().size());
            }
            assertTrue(events.contains("REVIEW_IMAGE_BYTES_CHANGED_ROWS=1"), events::toString);
            assertTrue(events.contains("LIVE_MATCHED=10"), events::toString);
            assertFalse(events.contains("REVIEW_CHANGED_ROW=0"), events::toString);
        }
        events.clear();
        try (var offline = new OfflinePage(html.toString())) {
            var stopped = assertThrows(InputFailure.class, () -> MoocReviewDocument.readLiveStable(
                    offline.page, (key, value) -> {
                        events.add(key + "=" + value);
                        if ("LIVE_PNG".equals(key))
                            offline.page.locator(".j-title.j-richTxt").first()
                                    .evaluate("e => e.textContent = '合成题目0改'");
                    }));
            assertEquals(INVALID_DATA, stopped.reason());
            assertTrue(events.contains("REVIEW_CHANGED_ROW=0"), events::toString);
            assertTrue(events.contains("REVIEW_CHANGED_FIELD=0"), events::toString);
            assertFalse(events.contains("LIVE_MATCHED=10"), events::toString);
        }
    }

    @Test void selectionDiagnosticsReportOnlyCountsAndQuestionIndex() throws Exception {
        var html = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            html.append("<section><div class=\"j-title j-richTxt\">合成题目").append(i).append("</div><ul>");
            for (String option : List.of("甲", "乙", "丙", "丁"))
                html.append("<li><label><input type=radio name=q").append(i)
                        .append("><span class=f-richEditorText>").append(option).append("</span></label></li>");
            html.append("</ul></section>");
        }
        var events = new ArrayList<String>();
        try (var offline = new OfflinePage(html.toString())) {
            var picks = List.of(0, 1, 2, 3, 0, 1, 2, 3, 0, 1).stream().map(java.util.Set::of).toList();
            var paper = new MoocExercisePaper(
                    offline.page, QUIZ_TARGET, "合成标题", (key, count) -> events.add(key + "=" + count));
            try (var batch = MoocReviewDocument.readLiveStable(offline.page, (key, count) -> {})) {
                paper.bind(batch.questions());
            }
            for (int i = 0; i < picks.size(); i++) paper.select(i, picks.get(i), () -> {});
            assertTrue(paper.sameSelections(picks));
            assertTrue(events.containsAll(List.of("SELECT_RADIOS=40", "SELECT_CHECKED=10",
                    "SELECT_EMPTY=0", "SELECT_MULTI=0", "SELECT_DIFF=0", "SELECT_MATCH=1")));
            events.clear();
            offline.page.locator("li input[type=radio]").nth(1).check();
            assertThrows(InputFailure.class, () -> paper.sameSelections(picks));
            assertTrue(events.containsAll(List.of("SELECT_CHECKED=10", "SELECT_DIFF=1",
                    "SELECT_FIRST_DIFF=1", "SELECT_MATCH=0")));
            assertFalse(events.contains("SELECT_SCAN_END=1"));
            assertTrue(events.stream().allMatch(event -> event.matches("[A-Z0-9_]+=\\d+")),
                    events::toString);
            assertTrue(events.stream().noneMatch(event -> event.matches(".*[甲乙丙丁].*")));
        }
    }

    @Test void requirementsUseInnerHtmlOnlyAndRejectMismatchedTarget() throws Exception {
        try (var offline = new OfflinePage(COMMON_WORK)) {
            assertEquals("用一句话写出匀速直线运动的路程关系。",
                    MoocQuestionFragments.requirements(offline.page, WORK_TARGET));
            invalid(() -> MoocQuestionFragments.requirements(offline.page, QUIZ_TARGET));
            assertEquals(0, offline.requests.get());
            assertEquals("about:blank", offline.page.url());
        }
    }

    @Test void rootIdentityRevisionAndAttemptAreCheckedExactly() throws Exception {
        try (var offline = new OfflinePage(COMMON_QUIZ)) {
            var wrongTargets = List.of(
                    new QuizInput.Target(new ItemKey(
                            new SourceKey("other", "demo", "sample13"), "quiz-13"), 3, "copy-13"),
                    new QuizInput.Target(new ItemKey(
                            new SourceKey("mooc", "other", "sample13"), "quiz-13"), 3, "copy-13"),
                    new QuizInput.Target(new ItemKey(
                            new SourceKey("mooc", "demo", "other"), "quiz-13"), 3, "copy-13"),
                    new QuizInput.Target(new ItemKey(SOURCE, "other-13"), 3, "copy-13"),
                    new QuizInput.Target(QUIZ, 4, "copy-13"),
                    new QuizInput.Target(QUIZ, 3, "copy-other"));
            for (var wrong : wrongTargets) {
                invalid(() -> MoocQuestionFragments.read(offline.page, wrong));
            }
            invalid(() -> MoocQuestionFragments.read(offline.page, null));
            invalid(() -> MoocQuestionFragments.read(null, QUIZ_TARGET));
            invalid(() -> MoocQuestionFragments.requirements(offline.page, null));
            invalid(() -> MoocQuestionFragments.requirements(null, QUIZ_TARGET));
        }
        try (var duplicateRoot = new OfflinePage(COMMON_QUIZ.replace("</main>", "</main><main></main>"))) {
            invalid(() -> MoocQuestionFragments.read(duplicateRoot.page, QUIZ_TARGET));
        }
        try (var noRoot = new OfflinePage("<body><p>合成题面</p></body>")) {
            invalid(() -> MoocQuestionFragments.read(noRoot.page, QUIZ_TARGET));
        }
    }

    @Test void hiddenAnswersControlsScriptsAndZeroWidthMarksDoNotEnterMaterial() throws Exception {
        String html = quizPage("quiz-13", "copy-13", """
                <section data-q="q7" data-kind="SINGLE"><p data-prompt>可见题干<span hidden>隐藏答案A</span><span style="display:none">隐藏答案B</span><span data-answer="v1">隐藏答案C</span><input type="hidden" value="v1"><script>隐藏答案D</script>。</p><span data-choice="v1">五</span><span data-choice="v8">四</span><input type="radio" name="answer" value="v1" checked></section>
                """.replace("\n", "")
                + "<section data-q=\"lines\" data-kind=\"FILL\"><p data-prompt>第一行\n第二行&#x200B;结束</p></section>");
        try (var offline = new OfflinePage(html)) {
            var sheet = MoocQuestionFragments.read(offline.page, QUIZ_TARGET);
            assertEquals(List.of("q7", "lines"),
                    sheet.questions().stream().map(QuizInput.Question::id).toList());
            assertEquals("可见题干。", sheet.questions().get(0).prompt());
            assertEquals(List.of("v1", "v8"), sheet.questions().get(0).choices().stream()
                    .map(QuizInput.Choice::id).toList());
            assertEquals(List.of("五", "四"), sheet.questions().get(0).choices().stream()
                    .map(QuizInput.Choice::text).toList());
            assertEquals("第一行 第二行结束", sheet.questions().get(1).prompt());
            assertFalse(sheet.questions().get(0).prompt().contains("答案"));
            assertFalse(sheet.questions().get(0).prompt().contains("v1"));
            assertFalse(sheet.questions().get(0).prompt().contains("hidden"));
            assertFalse(sheet.questions().get(0).prompt().contains("script"));
            assertFalse(sheet.questions().get(1).prompt().contains("\u200B"));
            assertFalse(sheet.questions().get(1).prompt().contains("\n"));
            assertEquals(0, offline.requests.get());
        }
    }

    @Test void externalTargetsAreDroppedAndExplicitLatexRemainsAuthoritative() throws Exception {
        String html = quizPage("quiz-13", "copy-13",
                "<section data-q=\"q7\" data-kind=\"SINGLE\"><div data-prompt>"
                + "<p>阅读 <a href=\"https://example.invalid/private?token=SECRET\">国际单位</a> 后回答。</p>"
                + "<span data-latex=\"\\frac{a}{b}\">a/b</span>"
                + "<img src=\"data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==\" "
                + "alt=\"一个圆形被两条直线分割\">"
                + "<img src=\"data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==\" "
                + "alt=\"https://example.invalid/private.png\"></div>"
                + "<span data-choice=\"v1\"><span data-latex=\"\\frac{a}{b}\">a/b</span></span>"
                + "<span data-choice=\"v8\">其他</span></section>");
        try (var offline = new OfflinePage(html)) {
            var sheet = MoocQuestionFragments.read(offline.page, QUIZ_TARGET);
            String prompt = sheet.questions().get(0).prompt();
            assertTrue(prompt.contains("<a>国际单位</a>"));
            assertTrue(prompt.contains("<span data-latex=\"\\frac{a}{b}\"></span>"));
            assertTrue(prompt.contains("<img alt=\"一个圆形被两条直线分割\">"));
            assertTrue(prompt.contains("<img alt=\"\">"));
            assertFalse(prompt.contains("https"));
            assertFalse(prompt.contains("SECRET"));
            assertFalse(prompt.contains("example.invalid"));
            assertFalse(prompt.contains("token"));
            assertFalse(prompt.contains("href"));
            assertFalse(prompt.contains("data:image"));
            assertTrue(prompt.indexOf('\n') < 0 && prompt.indexOf('\r') < 0 && prompt.indexOf('\t') < 0);
            assertEquals("<span data-latex=\"\\frac{a}{b}\"></span>",
                    sheet.questions().get(0).choices().get(0).text());
            assertEquals("其他", sheet.questions().get(0).choices().get(1).text());
            assertFalse(sheet.questions().get(0).choices().get(0).text().contains("a/b"));
        }
    }

    @Test void mixedStemFormulaImageAndTrueFalseFixturesKeepSingleLineFragments() throws Exception {
        String html = quizPage("quiz-extra", "copy-extra", """
                <section data-q="f1" data-kind="SINGLE"><div data-prompt><p>已知 <span data-latex="\\frac{1}{2}mv^2">二分之一 m v 平方</span> 与 <span data-latex="\\sqrt{a^2+b^2}">根号</span>。</p><p>H<sub>2</sub>O 与 x<sup>2</sup>，并观察图。</p><div data-latex="s = v_0 t + \\frac{1}{2} a t^2">位移公式</div><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==" alt="一个物体沿光滑斜面下滑的示意图"></div><span data-choice="f1a"><span data-latex="\\frac{1}{2}mv^2">二分之一</span></span><span data-choice="f1b">图像乙 <img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==" alt="一个开口向上的抛物线图像"> </span></section>
                <section data-q="tf1" data-kind="TRUE_FALSE"><p data-prompt>圆有四条边。</p><span data-choice="tf-t">正确</span><span data-choice="tf-f">错误</span></section>
                <section data-q="amb" data-kind="SINGLE"><p data-prompt>歧义公式 <span data-latex="\\href{javascript:alert(1)}{x}">x</span>。</p><span data-choice="amb-a">甲</span><span data-choice="amb-b">乙</span></section>
                <section data-q="missing" data-kind="FILL"><div data-prompt><p>第一段文字。</p><p>第二段文字。</p><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw=="></div></section>
                """);
        var target = new QuizInput.Target(new ItemKey(SOURCE, "quiz-extra"), 3, "copy-extra");
        try (var offline = new OfflinePage(html)) {
            var sheet = MoocQuestionFragments.read(offline.page, target);
            assertEquals(target, sheet.target());
            assertEquals(List.of("f1", "tf1", "amb", "missing"),
                    sheet.questions().stream().map(QuizInput.Question::id).toList());
            assertEquals(List.of(QuizInput.Kind.SINGLE, QuizInput.Kind.TRUE_FALSE,
                    QuizInput.Kind.SINGLE, QuizInput.Kind.FILL),
                    sheet.questions().stream().map(QuizInput.Question::kind).toList());

            var f1 = sheet.questions().get(0);
            assertEquals("<p>已知 <span data-latex=\"\\frac{1}{2}mv^2\"></span> 与 "
                    + "<span data-latex=\"\\sqrt{a^2+b^2}\"></span>。</p>"
                    + "<p>H<sub>2</sub>O 与 x<sup>2</sup>，并观察图。</p>"
                    + "<div data-latex=\"s = v_0 t + \\frac{1}{2} a t^2\"></div>"
                    + "<img alt=\"一个物体沿光滑斜面下滑的示意图\">", f1.prompt());
            assertFalse(f1.prompt().contains("二分之一 m v 平方"));
            assertFalse(f1.prompt().contains("位移公式"));
            assertEquals("<span data-latex=\"\\frac{1}{2}mv^2\"></span>", f1.choices().get(0).text());
            assertEquals("图像乙 <img alt=\"一个开口向上的抛物线图像\">",
                    f1.choices().get(1).text());

            var tf = sheet.questions().get(1);
            assertEquals(List.of("tf-t", "tf-f"), tf.choices().stream().map(QuizInput.Choice::id).toList());
            assertEquals(List.of("正确", "错误"), tf.choices().stream().map(QuizInput.Choice::text).toList());
            assertTrue(sheet.questions().get(2).prompt().contains(
                    "<span data-latex=\"\\href{javascript:alert(1)}{x}\"></span>"));
            assertEquals("<p>第一段文字。</p><p>第二段文字。</p><img alt=\"\">",
                    sheet.questions().get(3).prompt());
            assertFalse(sheet.questions().get(3).prompt().contains("data:image"));

            for (var question : sheet.questions()) {
                assertTrue(question.prompt().indexOf('\n') < 0);
                for (var choice : question.choices()) assertTrue(choice.text().indexOf('\n') < 0);
            }
        }
    }

    @Test void formulaBearingRequirementsUseTheSameFragmentRules() throws Exception {
        String html = """
                <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13"><div data-requirements><p>说明 <span data-latex="s=vt">s=vt</span> 的图像。</p><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==" alt="一辆小车做匀速直线运动的示意图"></div></main>
                """;
        try (var offline = new OfflinePage(html)) {
            assertEquals("<p>说明 <span data-latex=\"s=vt\"></span> 的图像。</p>"
                            + "<img alt=\"一辆小车做匀速直线运动的示意图\">",
                    MoocQuestionFragments.requirements(offline.page, WORK_TARGET));
        }
    }

    @Test void partialSheetCannotLoseAnUnlabelledOrNestedQuestion() throws Exception {
        for (String mutated : List.of(COMMON_QUIZ.replace("data-choice=\"c1\"", "data-choice=\"c1\" hidden"),
                COMMON_QUIZ.replace("data-q=\"q9\"", ""),
                COMMON_QUIZ.replace("data-q=\"q9\"", "data-q=\"q9\" hidden"),
                COMMON_QUIZ.replace("<section data-q=\"q9\"", "<div><section data-q=\"q9\"")
                        .replace("秒？</p></section>", "秒？</p></section></div>"))) {
            try (var offline = new OfflinePage(mutated)) {
                invalid(() -> MoocQuestionFragments.read(offline.page, QUIZ_TARGET));
            }
        }
    }

    @Test void malformedIdentityKindsIdsAndUnsupportedVisibleMarkupFailClosed() throws Exception {
        var badSections = List.of(
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>甲</p></section>"
                        + "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>乙</p></section>",
                "<section data-q=\"q\" data-kind=\"SINGLE\"><p data-prompt>题</p>"
                        + "<span data-choice=\"v1\">甲</span><span data-choice=\"v1\">乙</span></section>",
                "<section data-q=\"q\" data-kind=\"SINGLE\"><p data-prompt>题</p>"
                        + "<span data-choice=\"a\">同</span><span data-choice=\"b\">同</span></section>",
                "<section data-q=\"q\" data-kind=\"SINGLE\"><p data-prompt>题</p>"
                        + "<span data-choice=\"a\">甲</span></section>",
                "<section data-q=\"q\" data-kind=\"TRUE_FALSE\"><p data-prompt>题</p>"
                        + "<span data-choice=\"a\">是</span><span data-choice=\"b\">否</span></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>题</p>"
                        + "<span data-choice=\"a\">甲</span></section>",
                "<section data-q=\"q\" data-kind=\"ESSAY\"><p data-prompt>题</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>甲</p><p data-prompt>乙</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt hidden>甲</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>看<math><mi>x</mi></math>。</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>看<span class=\"katex\">x</span>。</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>看<span data-latex=\"\">x</span>。</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><div data-prompt><p data-latex=\"x\">x</p></div></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>看 x<sup><b>2</b></sup>。</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>题干&#x202E;内容</p></section>",
                "<section data-q=\" \" data-kind=\"FILL\"><p data-prompt>甲</p></section>",
                "<section data-q=\"q\"><p data-prompt>甲</p></section>");
        for (String sections : badSections) {
            try (var offline = new OfflinePage(quizPage("quiz-13", "copy-13", sections))) {
                invalid(() -> MoocQuestionFragments.read(offline.page, QUIZ_TARGET));
            }
        }
        try (var malformedRequirements = new OfflinePage("""
                <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13"><div data-requirements><script>答案</script></div></main>
                """)) {
            invalid(() -> MoocQuestionFragments.requirements(malformedRequirements.page, WORK_TARGET));
        }
        try (var multipleRequirements = new OfflinePage("""
                <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13"><div data-requirements>甲</div><div data-requirements>乙</div></main>
                """)) {
            invalid(() -> MoocQuestionFragments.requirements(multipleRequirements.page, WORK_TARGET));
        }
    }

    @Test void interruptionIsPropagatedAndClosedPageIsUnavailable() throws Exception {
        try (var offline = new OfflinePage(COMMON_QUIZ)) {
            Thread.currentThread().interrupt();
            try {
                assertThrows(InterruptedException.class,
                        () -> MoocQuestionFragments.read(offline.page, QUIZ_TARGET));
            } finally {
                Thread.interrupted();
            }
        }
        try (var offline = new OfflinePage(COMMON_QUIZ)) {
            offline.page.close();
            invalid(() -> MoocQuestionFragments.read(offline.page, QUIZ_TARGET));
        }
    }

    private static String quizPage(String item, String attempt, String sections) {
        return "<main data-plugin=\"mooc\" data-account=\"demo\" data-scope=\"sample13\" data-item=\""
                + item + "\" data-revision=\"3\" data-attempt=\"" + attempt + "\">" + sections + "</main>";
    }

    private static void invalid(Executable call) {
        var failure = assertThrows(InputFailure.class, call);
        assertEquals(INVALID_DATA, failure.reason());
        assertNull(failure.getCause());
        assertFalse(failure.getMessage().contains("demo"));
        assertFalse(failure.getMessage().contains("q7"));
    }

    @Test void submissionStopsBeforeClickIfTheCheckpointOrNextGuardFails() throws Exception {
        try (var input = new OfflinePage("<button onclick='window.clicked=true'>提交答案</button>", true)) {
            for (boolean cancelled : List.of(false, true)) {
                var submission = new MoocSubmission((key, count) -> {}, (sent, limit) -> {
                    if (!cancelled) throw new IllegalStateException();
                }, () -> true);
                var button = submission.button(input.page, true);
                assertThrows(IllegalStateException.class, () ->
                        submission.dispatch(java.time.Instant.EPOCH, 2, button, true,
                                () -> { throw new IllegalStateException(); }, () -> true));
                assertEquals(cancelled ? "GUARD" : "CHECKPOINT", submission.phase());
                assertNull(submission.submitted());
                assertNull(input.page.evaluate("window.clicked"));
            }
        }
    }

    @Test void nativeConfirmationCannotBeRearmedAfterAWarning() throws Exception {
        for (boolean warning : List.of(false, true)) {
            String first = warning ? "confirm('还有1题未答，确定提交？');" : "";
            try (var input = new OfflinePage("<button onclick=\"" + first
                    + "window.accepted=confirm('确定提交答案吗？');this.hidden=true\">提交答案</button>", true)) {
                var submission = new MoocSubmission((key, count) -> {}, (sent, limit) -> {}, () -> true);
                input.context.onDialog(submission::onDialog);
                submission.dispatch(java.time.Instant.EPOCH, 2, submission.button(input.page, true),
                        true, () -> {}, () -> true);
                assertEquals(warning, submission.blocked());
                assertEquals(!warning, input.page.evaluate("window.accepted"));
            }
        }
    }

    private static final class OfflinePage implements AutoCloseable {
        final BrowserContext context;
        final Page page;
        final AtomicInteger requests = new AtomicInteger();

        OfflinePage(String html) {
            this(html, false);
        }

        OfflinePage(String html, boolean events) {
            context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                    .setJavaScriptEnabled(events).setAcceptDownloads(false)
                    .setServiceWorkers(ServiceWorkerPolicy.BLOCK));
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            page = context.newPage();
            page.setDefaultTimeout(3000);
            page.setContent(html);
        }

        @Override public void close() {
            context.close();
        }
    }

    static String pixelPng(int rgb) throws Exception {
        var image = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, rgb);
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(out.toByteArray());
    }
}
