import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitForSelectorState;

import java.net.URI;
import java.nio.file.Files;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Explicit, dedicated-profile preflight. No credentials, response bodies or URLs are exported. */
final class MoocQuizMetadata {
    private static final Pattern COURSE = Pattern.compile("近代物理");
    private static final String HOST = "www.icourse163.org";
    private static String stage = "launch";
    private static void check(boolean ok) {
        if (!ok) throw new IllegalStateException("Unverified");
    }

    private static BrowserContext open(Playwright pw) {
        check(Files.isDirectory(MoocSession.PROFILE));
        var context = pw.chromium().launchPersistentContext(MoocSession.PROFILE,
                new BrowserType.LaunchPersistentContextOptions().setChannel("chrome")
                        .setHeadless(true).setAcceptDownloads(false).setLocale("zh-CN")
                        .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setTimezoneId("Asia/Shanghai")
                        .setViewportSize(1400, 900).setArgs(List.of("--disable-background-networking", "--disable-sync")));
        context.setDefaultTimeout(30_000);
        return context;
    }

    private static Page session(BrowserContext context) {
        stage = "home";
        var page = MoocSession.home(context);
        stage = "session";
        try {
            page.waitForCondition(() -> MoocSession.signedIn(page),
                    new Page.WaitForConditionOptions().setTimeout(50_000));
        } catch (TimeoutError ignored) {}
        boolean signed = MoocSession.signedIn(page);
        boolean login = MoocSession.loginVisible(page);
        System.out.printf("MOOC_SESSION signed=%b loginHint=%b navigation=%d%n", signed, login,
                MoocSession.courses(page).count());
        check(signed && !login);
        return page;
    }

    private static Page center(BrowserContext context, Page home) {
        stage = "center";
        var nav = MoocSession.courses(home);
        if (!nav.isVisible()) nav = MoocRead.role(home, AriaRole.LINK, "个人中心");
        check(nav.count() == 1 && nav.isVisible());
        nav.click();
        var title = Pattern.compile("MOOC课程");
        try {
            home.waitForCondition(() -> context.pages().stream().anyMatch(page -> page.url().startsWith(MoocSession.HOME)
                    && page.getByText(title).first().isVisible()), new Page.WaitForConditionOptions().setTimeout(35_000));
        } catch (TimeoutError timeout) {
            System.out.printf("MOOC_CENTER pages=%d official=%d courseHint=%d%n", context.pages().size(),
                    context.pages().stream().filter(p -> p.url().startsWith(MoocSession.HOME)).count(),
                    context.pages().stream().filter(p -> p.getByText(COURSE).count() > 0).count());
            throw timeout;
        }
        var centers = context.pages().stream().filter(page -> page.url().startsWith(MoocSession.HOME)
                && page.getByText(title).first().isVisible()).toList();
        check(centers.size() == 1);
        return centers.getFirst();
    }

    private static Page course(BrowserContext context, Page home) {
        var center = center(context, home);
        stage = "course";
        var hits = center.getByText(COURSE);
        hits.first().waitFor();
        var cards = hits.locator("xpath=ancestor-or-self::a[1]/../..");
        var active = cards.filter(new Locator.FilterOptions().setHasText("学期结束"))
                .filter(new Locator.FilterOptions().setHasNotText("已结束"));
        int matches = active.count();
        System.out.printf("MOOC_COURSE matches=%d active=%d%n", hits.count(), matches);
        check(matches == 1);
        var match = active.getByText(COURSE);
        check(match.count() == 1 && match.isVisible());
        var anchors = match.locator("xpath=ancestor-or-self::a[1]");
        check(anchors.count() == 1);
        String href = anchors.getAttribute("href");
        if (href != null && !href.isBlank()) {
            var link = URI.create(MoocSession.HOME).resolve(href);
            check(HOST.equals(link.getHost()) && "https".equals(link.getScheme())
                    && (link.getPath().startsWith("/learn/") || link.getPath().startsWith("/course/")));
        }
        stage = "tab";
        var tab = context.waitForPage(match::click);
        var nav = MoocRead.role(tab, AriaRole.LINK, "测验与作业");
        stage = "navigation";
        tab.setDefaultTimeout(40_000);
        nav.first().waitFor();
        check(nav.count() == 1 && tab.url().startsWith(MoocSession.HOME));
        nav.click();
        stage = "list";
        MoocRead.role(tab, AriaRole.HEADING, "测验与作业").waitFor();
        check(tab.url().startsWith(MoocSession.HOME) && !MoocSession.loginVisible(tab));
        return tab;
    }

    enum Target {
        QUIZ("第[一1]周单元(?:测试|测验)"), WORK("第[五5]周(?:单元)?作业");
        final Pattern title;
        Target(String name) { title = Pattern.compile(name); }
        boolean matches(String text) {
            String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC)
                    .replaceAll("[\\p{Z}\\s:·、._-]+", "");
            return title.matcher(normalized).matches();
        }
    }

    record Entry(Target target, Locator row, LocalDateTime deadline) {
        @Override public String toString() { return "Entry[" + target + "]"; }
    }

    static List<Entry> entries(Page tab) {
        var rows = tab.getByRole(AriaRole.ARTICLE);
        rows.first().waitFor();
        int quizzes = 0, work = 0, first = 0, fifth = 0, deadlines = 0;
        var titles = new HashSet<String>();
        var found = new java.util.EnumMap<Target,Entry>(Target.class);
        for (var row : rows.all()) {
            String block = row.innerText().strip();
            String title = block.lines().findFirst().orElse("").strip();
            check(titles.add(title));
            if (title.matches(".*(?:测验|测试).*")) quizzes++;
            else if (title.contains("作业")) work++;
            if (title.matches(".*第\\s*[一1]\\s*周.*")) first++;
            if (title.matches(".*第\\s*[五5]\\s*周.*")) fifth++;
            var dates = MoocRead.times(block);
            if (dates.size() == 1) deadlines++;
            for (var target : Target.values()) {
                if (target.matches(title) && dates.size() == 1) {
                    check(found.put(target, new Entry(target, row, dates.getFirst())) == null);
                }
            }
        }
        System.out.printf("MOOC_LIST total=%d quizzes=%d work=%d dates=%d firstWeek=%d fifthWeek=%d quizMatch=%b workMatch=%b%n",
                rows.count(), quizzes, work, deadlines, first, fifth, found.containsKey(Target.QUIZ), found.containsKey(Target.WORK));
        check(rows.count() == 12 && titles.size() == 12 && deadlines == 12 && quizzes == 6 && work == 6);
        return List.copyOf(found.values());
    }

    private static boolean matches(Entry entry) {
        String visible = entry.row().innerText().strip();
        var dates = MoocRead.times(visible);
        return entry.target().matches(visible.lines().findFirst().orElse(""))
                && !dates.isEmpty() && entry.deadline().equals(dates.getFirst());
    }

    private static final Pattern REVIEW = Pattern.compile(
            "^\\s*(?:查看答卷|查看解析|查看结果|查看测验结果|查看答题记录|查看提交记录|查看提交详情|查看已提交试卷|查看提交|测验回顾)\\s*$");
    private static final Pattern START = Pattern.compile("去作答|前往作答|开始(?:测试|测验|答题|考试)|继续(?:作答|答题)|立即作答|进入测验");
    private static final Pattern RETRY = Pattern.compile("重新(?:提交|答题|作答|上传)|再次(?:作答|提交)|修改作业|重做");
    private static final Pattern CLOSED = Pattern.compile("已结束|已截止|已关闭|已过期");
    private static final Pattern AUTO = Pattern.compile("自动(?:上传|保存|提交|交卷)|立即上传|实时保存|选择即");
    private static final Pattern TIMER = Pattern.compile("倒计时|开始计时|剩余时间|计时开始|限时完成");

    static Locator action(Locator row, Pattern label) {
        return row.locator("a:visible,button:visible,[role=button]:visible,[role=link]:visible")
                .filter(new Locator.FilterOptions().setHasText(label));
    }

    static boolean readOnlyReview(Entry entry, Clock clock) {
        if (entry.target() != Target.QUIZ || !entry.deadline().isBefore(LocalDateTime.now(clock)) || !matches(entry)) {
            return false;
        }
        var row = entry.row();
        var text = row.innerText();
        return CLOSED.matcher(text).find() && !AUTO.matcher(text).find() && !TIMER.matcher(text).find()
                && !text.contains("正在读取") && action(row, START).count() == 0
                && action(row, RETRY).count() == 0 && action(row, REVIEW).count() == 1
                && action(row, REVIEW).isEnabled()
                && row.locator("input:visible,textarea:visible,[contenteditable=true]:visible").count() == 0;
    }

    static void details(Page page, Entry entry, Clock clock) {
        stage = "detail-" + entry.target();
        var row = entry.row();
        check(matches(entry));
        var expand = row.getByRole(AriaRole.BUTTON,
                new Locator.GetByRoleOptions().setName("展开详情").setExact(true));
        int expander = expand.count();
        if (expander == 1) {
            var heading = row.getByRole(AriaRole.BUTTON).filter(new Locator.FilterOptions().setHasText("截止时间"));
            check(matches(entry) && expand.isVisible());
            if (heading.count() == 1 && entry.target().matches(heading.innerText().strip().lines().findFirst().orElse(""))
                    && !START.matcher(heading.innerText()).find()) {
                heading.click(new Locator.ClickOptions().setTimeout(5000));
            } else {
                expand.click(new Locator.ClickOptions().setTimeout(5000));
            }
            try {
                expand.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN).setTimeout(2500));
            } catch (TimeoutError stillCollapsed) {
                if (expand.count() == 1 && expand.isVisible() && matches(entry)
                        && row.innerText().lines().count() <= 2) {
                    // Only repeat the already-verified expansion, never an answer action.
                    expand.press("Enter");
                }
            }
            try {
                page.waitForCondition(() -> {
                    String text = row.innerText();
                    return !text.contains("正在读取") && (MoocRead.COUNT.matcher(text).find()
                            || text.contains("作业提交阶段") || action(row, REVIEW).count() > 0
                            || CLOSED.matcher(text).find());
                }, new Page.WaitForConditionOptions().setTimeout(8_000));
            } catch (TimeoutError ignored) {}
        }
        check(matches(entry));
        var text = row.innerText();
        var count = MoocRead.COUNT.matcher(text);
        boolean known = count.find();
        boolean submitted = known && Integer.parseInt(count.group(1)) > 0;
        boolean capacity = known && Integer.parseInt(count.group(1)) < Integer.parseInt(count.group(2));
        boolean past = !entry.deadline().isAfter(LocalDateTime.now(clock));
        System.out.printf("MOOC_TARGET type=%s expander=%d past=%b explicitClosed=%b done=%b attemptsKnown=%b prior=%b capacity=%b"
                + " review=%d start=%d retry=%d draftHint=%b uploadHint=%b autoHint=%b timerHint=%b formControls=%d "
                + "reviewTimes=%d loading=%b%n", entry.target(), expander, past, CLOSED.matcher(text).find(),
                text.matches("(?s).*(?:已提交|已完成|已交卷).*"), known, submitted, capacity,
                action(row, REVIEW).count(), action(row, START).count(), action(row, RETRY).count(),
                text.matches("(?s).*(?:草稿|暂存|上次作答).*"), text.contains("上传") || text.contains("附件"),
                AUTO.matcher(text).find(), TIMER.matcher(text).find(),
                row.locator("input:visible,textarea:visible,[contenteditable=true]:visible").count(),
                Math.max(0, MoocRead.times(text).size() - 1), text.contains("正在读取"));
        System.out.printf("MOOC_ENTRY type=%s viewHints=%d hasView=%b previewHint=%b startHint=%b retryHint=%b "
                + "cannotRetryHint=%b gradingHint=%b pastVersions=%b peerReview=%b safeReview=%b%n",
                entry.target(), action(row, Pattern.compile("查看|回顾|回看|预览")).count(),
                text.contains("查看"), text.contains("预览"), START.matcher(text).find(),
                RETRY.matcher(text).find(), text.matches("(?s).*(?:不能|不可|禁止|不允许)(?:再次|重新|重复).*"),
                text.contains("计分") || text.contains("评分"), text.matches("(?s).*(?:提交记录|提交历史|历史版本|上次提交|提交详情).*"),
                text.contains("互评"), readOnlyReview(entry, clock));
        System.out.printf("MOOC_ACTIONS type=%s collapsed=%d detailed=%b links=%d complete=%b submittedHint=%b "
                + "canRepeat=%b notScored=%b history=%b practice=%b reviewHint=%b startTest=%b attemptsLabel=%b "
                + "disabledActions=%d canEdit=%b timeLimit=%b%n",
                entry.target(), expand.count(), text.contains("测验说明") || text.contains("作业说明") || text.contains("提交阶段"),
                row.locator("a:visible,button:visible,[role=button]:visible,[role=link]:visible").count(),
                text.contains("完成"), text.contains("已提交") || text.contains("提交时间"),
                text.matches("(?s).*(?:反复|重复|无限次|不限次数|多次|可重做|可再次|可重新|可修改).*"),
                text.matches("(?s).*(?:不计入|不计分|不算分|不记录成绩|不再计分|不影响成绩|不纳入).*"),
                text.matches("(?s).*(?:提交历史|历次|历史成绩|上次|最后一次|提交记录).*"),
                text.matches("(?s).*(?:练习|模拟|补做|巩固).*"),
                text.matches("(?s).*(?:回看|回顾|解析|答卷|查看|结果|详情|回放).*"),
                text.matches("(?s).*(?:开始|进入|前往|进行)(?:测试|测验|作答|答题).*"),
                text.contains("有效提交次数"), row.locator(":disabled:visible,[aria-disabled=true]:visible").count(),
                text.matches("(?s).*(?:修改|编辑).*"), text.matches("(?s).*(?:限时|测试时间|测验时间|分钟内).*"));
    }

    private static void list(BrowserContext context, Page home) {
        var page = course(context, home);
        var entries = entries(page);
        for (var entry : entries) details(page, entry, Clock.system(ZoneId.of("Asia/Shanghai")));
        check(entries.size() == 2);
    }

    private static final Pattern OPEN_WORK = Pattern.compile("^\\s*前往作答\\s*$");
    private static final Pattern WARNING = Pattern.compile(
            "付费|支付|充值|开通会员|开考|进入即|进入后.{0,8}(?:计时|计次|扣除)|仅有一次|作答次数|已提交|已交卷|提交成功|覆盖|已保存|草稿");

    private static void output(String category, Object summary) {
        var line = new StringBuilder(category);
        for (var field : ((java.util.Map<?,?>) summary).entrySet()) {
            check(field.getKey().toString().matches("[a-zA-Z]+"));
            check(field.getValue() instanceof Number || field.getValue() instanceof Boolean);
            line.append(' ').append(field.getKey()).append('=').append(field.getValue());
        }
        System.out.println(line);
    }

    private static void survey(Page page) {
        check(page.url().startsWith(MoocSession.HOME));
        output("MOOC_PAGE", page.evaluate("""
                () => {
                  const shown = el => el.getClientRects().length > 0 && getComputedStyle(el).visibility === 'visible';
                  const nodes = (selector, root = document) => [...root.querySelectorAll(selector)].filter(shown);
                  const n = selector => nodes(selector).length;
                  const words = document.body.innerText.replace(/\\s+/g,'');
                  const editable = nodes('[contenteditable=true],[role=textbox],textarea');
                  const roots = nodes('article,[class*=question],[class*=Question],[class*=examPaper],[class*=paper-item]');
                  const fields = editable.filter(el => !el.closest('header,nav,footer'));
                  const busy = /正在读取|正在加载|加载中/.test(words);
                  const label = re => nodes('button,a,[role=button],[role=link]').filter(e => re.test(e.innerText)).length;
                  return {weekOne:/第[一1]周单元测[试验]/.test(words), weekFive:/第[五5]周(?:单元)?作业/.test(words),
                    busy, modal:n('dialog,[role=dialog],[aria-modal=true],.m-dialog,.modal'),
                    confirm:label(/^\\s*(确认|确定|我知道了|继续|同意)\\s*$/),
                    timeWarning:/计次|开考|倒计时|计时中|剩余时间|限时/.test(words), fees:/付费|支付|充值/.test(words),
                    overwrite:/覆盖|替换原/.test(words), saved:/草稿|已保存|上次提交|上次作答/.test(words),
                    resubmit:/重新提交|再次提交|可多次|允许多次|重复提交|提交次数不限|重新编辑|允许修改/.test(words),
                    noRetry:/不可(?:再次|重复|重新)|不能(?:修改|再次|重新)|只允许一次/.test(words),
                    auto:/自动(?:上传|保存|提交|交卷)|实时保存|选择即/.test(words),
                    upload:/上传|添加附件|附件大小/.test(words), requiresFile:/(?:必须|需要|请|仅可|务必).{0,12}(?:上传|附件)|附件必[填传]/.test(words),
                    uploadButton:label(/附件|上传/), submitButton:label(/提交作业|提交答案|^\\s*提交\\s*$/),
                    saveButton:label(/暂存|保存草稿|^\\s*保存\\s*$/), fileControls:document.querySelectorAll('input[type=file]').length,
                    radio:n('input[type=radio],[role=radio]'), boxes:n('input[type=checkbox],[role=checkbox]'),
                    texts:n('textarea'), editable:n('[contenteditable=true]'), editors:fields.length,
                    hasValue:fields.some(el => !!(el.value||el.innerText||'').trim() || el.querySelector('img')!==null),
                    frames:n('iframe'), editorTools:n('[role=toolbar],[class*=editor],[class*=Editor]'),
                    bodyCards:roots.length, prompts:n('.j-question,.j-title,.j-content,.j-richTxt,.j-description'),
                    hasText:roots.some(el=>el.innerText.trim().length>0),
                    hasPictures:roots.some(el=>nodes('img,svg,canvas',el).length>0),
                    hasFormula:roots.some(el=>nodes('math,sup,sub,.MathJax,.katex,[class*=formula],[class*=math]',el).length>0
                        || /[$]|\\\\frac|\\\\sqrt/.test(el.innerText)),
                    visibleImages:n('main img,article img,[class*=question] img,[class*=examPaper] img'),
                    shortAnswer:/简答题|解答题|主观题|问答题/.test(words), choice:/单选题|多选题|选择题/.test(words),
                    attachmentOnly:/仅(?:支持|允许|可)(?:上传|附件)/.test(words)};
                }
                """));
        output("MOOC_REVIEW_SHAPE", page.evaluate("""
                () => {
                  const visible = el => el.getClientRects().length && getComputedStyle(el).visibility === 'visible';
                  const all = s => [...document.querySelectorAll(s)].filter(visible);
                  const n = s => all(s).length;
                  const acts = all("button,a,[role=link],[role=button]");
                  const labels = re => acts.filter(node=> re.test(node.innerText.replace(/\\s+/g,''))).length;
                  const first = all('.j-title,.j-richTxt,.m-examPaper-item,.j-question,fieldset,[class*=question]')[0];
                  const count = selector => first?.querySelectorAll(selector).length || 0;
                  return {fields:n('fieldset'),titleCards:n('.j-title'),promptContainers:n('.j-question,.j-questionBody'),
                    items:n('.j-item'), questions:n('.m-question,.u-question'),richText:n('.f-richEditorText'),
                    richClass:n('[class*=rich],[class*=Rich]'), richTitle:n('.j-title .j-richTxt,.j-title.j-richTxt'),
                    listItems:n('.j-list>li'),answers:n('.j-option,.j-options'),groups:n('[role=radiogroup]'),
                    listLabels:n('li label'), labels:n('label'), radios:n('label input[type=radio]'), checks:n('label input[type=checkbox]'),
                    native:document.querySelectorAll('input[type=radio],input[type=checkbox]').length,
                    ordinary:n('.j-title:not(:has(img,svg,canvas,sub,sup,math))'), tables:n('table'),rows:n('table tr'),
                    headings:n('h1,h2,h3,h4'),titleImages:count('img'), titleStyles:count('sup,sub,svg,math'),
                    dataQuestions:n('[data-question-id],[data-quiz-id]'),choiceItems:n('li:has(input[type=radio]),li:has(input[type=checkbox])'),
                    textInputs:n('input[type=text]'), reviewLinks:labels(/查看|回顾|回看/), historyLinks:labels(/提交记录|提交历史/),
                    resultLinks:labels(/查看.*?(?:答卷|作答|试卷|测验|测试|成绩|解析|结果|答案)/),
                    startLinks:labels(/开始(?:测验|测试|答题)|前往作答|重新作答/),
                    dateRows:n('tr'), attempts:n('.j-record,[class*=attempt]'), reveal:n('details')};
                }
                """));
        output("MOOC_STRUCTURE", page.evaluate("""
                () => {
                  const visible = el => el.getClientRects().length && getComputedStyle(el).visibility === 'visible';
                  const n = selector => [...document.querySelectorAll(selector)].filter(visible).length;
                  let sameOriginEditors = 0, filledFrames = 0, unknownFrames = 0;
                  for (const frame of [...document.querySelectorAll('iframe')].filter(visible)) {
                    try {
                      const sub = frame.contentDocument;
                      if (!sub?.body) { unknownFrames++; continue; }
                      if (sub.body.isContentEditable || sub.designMode === 'on') {
                        sameOriginEditors++;
                        if (sub.body.innerText.trim() || sub.body.querySelector('img,video,audio')) filledFrames++;
                      }
                    } catch { unknownFrames++; }
                  }
                  return {sameOriginEditors,filledFrames,unknownFrames,
                    articles:n('article'), listCards:n('.j-list'), examItems:n('.m-examPaper-item'), examRoot:n('.m-examPaper'),
                    questions:n('.j-question'), titles:n('.j-title'), questionText:n('.j-question .j-richTxt'),
                    richTexts:n('.j-richTxt'), contents:n('.j-content'), topic:n('[class*=topic]'), description:n('[class*=description]'),
                    jEditor:n('.j-editor'), richEditor:n('.m-editor'), fields:n('fieldset'),
                    radioLike:n('[class*=radio],[class*=Radio]'), checks:n('[class*=checkbox],[class*=Checkbox]'),
                    choices:n('[class*=choice],[class*=Choice]'), options:n('[class*=option],[class*=Option]'),
                    disabledRadio:n('input[type=radio]:disabled'), disabledBox:n('input[type=checkbox]:disabled')};
                }
                """));
    }

    private static Page openSingle(BrowserContext context, Page page, Locator entry) {
        check(entry.count() == 1 && entry.isVisible() && entry.isEnabled());
        var before = List.copyOf(context.pages());
        var previous = page.url();
        page.onDialog(dialog -> {
            String text = dialog.message();
            System.out.printf("MOOC_DIALOG confirmation=%b warning=%b overwrite=%b timer=%b%n",
                    dialog.type().equals("confirm"), WARNING.matcher(text).find(), text.contains("覆盖"), TIMER.matcher(text).find());
            dialog.dismiss();
        });
        entry.click(new Locator.ClickOptions().setTimeout(7_000));
        try {
            page.waitForCondition(() -> context.pages().size() > before.size() || !previous.equals(page.url())
                    || page.locator("dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,.m-dialog:visible").count() > 0,
                    new Page.WaitForConditionOptions().setTimeout(6500));
        } catch (TimeoutError ignored) {}
        var added = context.pages().stream().filter(next -> !before.contains(next)).toList();
        check(added.size() <= 1);
        var result = added.isEmpty() ? page : added.getFirst();
        try {
            result.waitForCondition(() -> result.url().startsWith(MoocSession.HOME)
                    && result.locator("textarea:visible,[contenteditable=true]:visible,iframe:visible,.j-question:visible,"
                            + "[role=dialog]:visible,input[type=radio]:visible,.m-examPaper-item:visible").count() > 0,
                    new Page.WaitForConditionOptions().setTimeout(12_000));
        } catch (TimeoutError ignored) {}
        result.waitForTimeout(1300);
        System.out.printf("MOOC_DESTINATION official=%b newTab=%b changed=%b%n",
                result.url().startsWith(MoocSession.HOME), !added.isEmpty(), !result.url().equals(previous));
        check(result.url().startsWith(MoocSession.HOME));
        return result;
    }

    private static Page work(BrowserContext context, Page home) {
        var page = course(context, home);
        var entries = entries(page);
        check(entries.size() == 2);
        var clock = Clock.system(ZoneId.of("Asia/Shanghai"));
        var row = entries.getLast();
        check(row.target() == Target.WORK && row.deadline().isAfter(LocalDateTime.now(clock)));
        details(page, row, clock);
        stage = "work-safety";
        var text = row.row().innerText().replaceAll("\\s+", "");
        check(matches(row) && text.contains("作业提交阶段") && !WARNING.matcher(text).find()
                && !AUTO.matcher(text).find() && !TIMER.matcher(text).find()
                && action(row.row(), RETRY).count() == 0 && action(row.row(), START).count() == 1);
        stage = "work-view";
        var work = openSingle(context, page, action(row.row(), OPEN_WORK));
        stage = "work-structure";
        return work;
    }

    private static Entry firstWeekReady(Page page) {
        var entries = entries(page);
        check(entries.size() == 2);
        var clock = Clock.system(ZoneId.of("Asia/Shanghai"));
        var entry = entries.getFirst();
        check(entry.target() == Target.QUIZ && entry.deadline().isBefore(LocalDateTime.now(clock)));
        details(page, entry, clock);
        stage = "quiz-limits";
        var row = entry.row();
        String text = row.innerText().replaceAll("[\\s\\p{Z}]+", "");
        var count = MoocRead.COUNT.matcher(text);
        check(count.find());
        int remaining = Integer.parseInt(count.group(2)) - Integer.parseInt(count.group(1));
        boolean prior = Integer.parseInt(count.group(1)) > 0;
        boolean noScore = text.matches("(?s).*(?:不计入|不计分|不算分|不记录成绩|不再计分|不影响成绩|不纳入).*");
        boolean unlimited = text.matches("(?s).*(?:不限时|时间[:：]?不限|无限制|不限制|没有时间限制|无时间限制|不限时间|无时限|不设时限).*");
        boolean fixed = text.matches("(?s).*\\d+(?:分钟|小时).*");
        var link = action(row, Pattern.compile("查看|回顾|回看"));
        check(link.count() == 1);
        String label = link.innerText().replaceAll("[\\s\\p{Z}]+", "");
        boolean history = label.matches(".*(?:提交记录|提交历史|历史提交|历次提交|答题记录|作答记录|答卷|回顾|回看|解析|结果|查看记录).*");
        System.out.printf("MOOC_LIMITS moreThanOne=%b unlimitedHint=%b fixedHint=%b pastNoScore=%b historyLink=%b "
                + "viewPrefix=%b answerSheet=%b hasResult=%b hasSubmit=%b hasHistory=%b%n",
                remaining > 1, unlimited, fixed, noScore, history, label.startsWith("查看"),
                label.contains("答卷"), label.contains("结果"), label.contains("提交"), label.contains("记录"));
        System.out.printf("MOOC_TIMING positiveRemaining=%b noLimitWord=%b boundaryHint=%b durationHint=%b "
                        + "clockHint=%b countedFromStart=%b unlimitedAttempts=%b testView=%b paperView=%b "
                        + "viewAnswers=%b viewScore=%b simpleView=%b%n",
                remaining > 0, text.contains("不限") || text.contains("无限"),
                text.matches("(?s).*(?:测验|测试)时间.{0,8}\\d{4}[/年-].*"),
                text.matches("(?s).*(?:限时|测验时间|测试时间).{0,10}\\d+(?:分钟|小时|秒钟|分|秒).*"),
                text.matches("(?s).*(?:限时|测验时间|测试时间)[:：]?\\d{1,3}[:：]\\d{2}.*"),
                text.matches("(?s).*(?:点击|开始|进入).{0,10}(?:计时|开始计算|倒计时).*"),
                text.matches("(?s).*(?:无限次|次数不限|不限次数|可反复).*"),
                label.matches(".*(?:测验|测试).*"), label.contains("试卷"), label.contains("答案"),
                label.contains("成绩"), label.equals("查看"));
        check(prior && noScore && matches(entry) && !text.contains("正在读取"));
        return entry;
    }

    private static Page review(BrowserContext context, Page home) {
        var page = course(context, home);
        var entry = firstWeekReady(page);
        var link = action(entry.row(), Pattern.compile("查看|回顾|回看"));
        check(link.count() == 1);
        String label = link.innerText().replaceAll("[\\s\\p{Z}]+", "");
        stage = "quiz-review-safety";
        check(matches(entry) && link.isEnabled() && label.startsWith("查看")
                && label.length() <= 20 && !label.matches(".*(?:重新|再次|计次|保存|收费|进入|开始|支付|修改|删除|继续|参加).*")
                && !START.matcher(label).find() && !RETRY.matcher(label).find()
                && !AUTO.matcher(label).find() && !TIMER.matcher(label).find());
        stage = "quiz-review";
        return openSingle(context, page, link);
    }

    static <T> T withFirstWeekReview(java.util.function.Function<Page,T> reader) {
        try (var pw = Playwright.create(); var context = open(pw)) {
            return reader.apply(review(context, session(context)));
        }
    }

    /** The callback starts at the verified, expanded list item. This method never starts an attempt. */
    static <T> T withFirstWeekReady(java.util.function.BiFunction<Page,Entry,T> reader) {
        try (var pw = Playwright.create(); var context = open(pw)) {
            var page = course(context, session(context));
            var entry = firstWeekReady(page);
            return reader.apply(page, entry);
        }
    }

    static <T> T withFifthWeekWork(java.util.function.Function<Page,T> reader) {
        try (var pw = Playwright.create(); var context = open(pw)) {
            return reader.apply(work(context, session(context)));
        }
    }

    public static void main(String[] args) {
        check(args.length == 1 && Set.of("Session", "List", "Work", "Review").contains(args[0]));
        check(Files.isDirectory(MoocSession.PROFILE));
        // The baseline session check never follows a link, clicks a control or invokes login.
        try (var pw = Playwright.create(); var context = args[0].equals("Session")
                ? MoocSession.open(pw, false) : open(pw)) {
            Page home = session(context);
            if (args[0].equals("List")) list(context, home);
            if (args[0].equals("Work")) survey(work(context, home));
            if (args[0].equals("Review")) survey(review(context, home));
            System.out.println("MOOC_METADATA_OK");
        } catch (RuntimeException failure) {
            System.out.println("MOOC_STOP stage=" + stage + " reason=" + failure.getClass().getSimpleName());
        }
    }
}
