package org.quietcampus.mooc;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;

import java.net.URI;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Pattern;

import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.mooc.MoocConnector.*;

final class MoocBrowser implements Pages {
    private static final String HOME = "https://www.icourse163.org/";
    private static final Pattern TERM = Pattern.compile("第[一二三四五六七八九十百0-9]+(?:次开课|期|学期)|20\\d\\d[-年春秋][^\\n]{0,24}学期");
    private static final Pattern TASK = Pattern.compile("作业|测验|测试");
    private Playwright driver;
    private BrowserContext browser;
    private Page center;
    private Page course;
    private Selection query;
    private Directory original;
    private Locator blocks;
    private List<MoocSnapshot.Row> collected;
    private boolean spoc;
    private String expectedCourse;
    private boolean blocked;

    private static void check() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    private static Locator named(Page page, AriaRole role, String name) {
        return page.getByRole(role, new Page.GetByRoleOptions().setName(name).setExact(true));
    }

    private static Locator category(Page page, String section) {
        return page.getByText(Pattern.compile("^" + section.toUpperCase(Locale.ROOT) + "课程(?:\\s*[（(]?\\d+[)）]?)?$"))
                .filter(new Locator.FilterOptions().setVisible(true));
    }

    private static boolean login(Page page) {
        return page.getByText(Pattern.compile("^登录\\s*[|/]\\s*注册$")).first().isVisible();
    }

    private void verify(Page page) throws InputFailure, InterruptedException {
        check();
        if (login(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        require(!blocked && page.url().startsWith(HOME));
        complete(page);
    }

    static void complete(Page page) throws InputFailure {
        available(page.locator("[aria-busy=true]:visible,.loading:visible").count() == 0);
        available(page.getByText(Pattern.compile("^(正在读取|加载中|加载失败|暂无权限|源课程已失效|加载更多)")).count() == 0);
        require(page.locator(".pagination:visible,.u-pager:visible,[aria-label=分页]:visible").count() == 0);
        available(page.getByText("下一页", new Page.GetByTextOptions().setExact(true)).count() == 0);
    }

    static String courseKey(String address) {
        var uri = URI.create(address);
        if (!address.startsWith(HOME) || !uri.getRawPath().matches("/(?:learn|course|spoc/learn)/[A-Za-z0-9_-]{1,128}/?")
                || address.length() > 2048) throw new IllegalArgumentException();
        String fragment = Objects.toString(uri.getRawFragment(), "");
        if (!fragment.matches("(?:/(?:spoc/)?learn/(?:announce|content|quizlist|homework)/?)?")) {
            throw new IllegalArgumentException();
        }
        var parameters = new TreeMap<String, String>();
        if (uri.getRawQuery() != null) {
            for (String pair : uri.getRawQuery().split("&", -1)) {
                if (!pair.matches("(?:tid|termId|cid|courseId|classId|sourceTermId)=[1-9][0-9]{0,23}")) {
                    throw new IllegalArgumentException();
                }
                String[] field = pair.split("=");
                if (parameters.put(field[0], field[1]) != null) throw new IllegalArgumentException();
            }
        }
        if (parameters.containsKey("tid") && parameters.containsKey("termId")
                && !parameters.get("tid").equals(parameters.get("termId"))) throw new IllegalArgumentException();
        return uri.getRawPath() + parameters;
    }

    private boolean allowed(String url) {
        if (!url.startsWith(HOME)) return false;
        if (expectedCourse == null) {
            return url.equals(HOME) || url.substring(HOME.length()).matches("(?:home|user|personal)(?:\\.htm|/index\\.htm)?(?:\\?userId=[0-9]+)?(?:#/?(?:home|course|learn|myCourse)?/?)?");
        }
        try {
            return courseKey(url).equals(expectedCourse);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    @Override public Directory directory(Selection selection) throws InputFailure, InterruptedException {
        check();
        query = selection;
        available(Files.isDirectory(query.profile()));
        driver = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        check();
        browser = driver.chromium().launchPersistentContext(query.profile(),
                new BrowserType.LaunchPersistentContextOptions().setChannel("chrome").setHeadless(true)
                        .setAcceptDownloads(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                        .setArgs(List.of("--disable-background-networking", "--disable-sync", "--disable-extensions"))
                        .setLocale("zh-CN").setTimezoneId(query.clock().getZone().getId())
                        .setTimeout(query.timeout().toMillis()));
        browser.setDefaultTimeout(Math.min(25000, query.timeout().toMillis()));
        browser.routeWebSocket("**/*", socket -> socket.close());
        browser.route("**/*", route -> {
            var request = route.request();
            if (Thread.currentThread().isInterrupted()) {
                route.abort();
                return;
            }
            if (request.isNavigationRequest()) {
                if (!request.method().equals("GET") || !allowed(request.url())) {
                    blocked = true;
                    route.abort();
                    return;
                }
            } else if (!request.url().matches("https://(?:[a-zA-Z0-9-]+\\.)*(?:icourse163\\.org|edu-image\\.nosdn\\.127\\.net|edu-cms\\.nosdn\\.127\\.net|edu-ws\\.nosdn\\.127\\.net|edu-common\\.nosdn\\.127\\.net)/.*")
                    || Set.of("image", "media", "eventsource").contains(request.resourceType())
                    || !readRequest(request.method(), request.url())) {
                route.abort();
                return;
            }
            route.resume();
        });
        check();
        var home = browser.newPage();
        home.navigate(HOME, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        var mine = named(home, AriaRole.BUTTON, "我的课程");
        var personal = named(home, AriaRole.LINK, "个人中心");
        home.waitForCondition(() -> mine.isVisible() || personal.isVisible() || login(home));
        verify(home);
        (mine.isVisible() ? mine : personal).click();
        browser.waitForCondition(() -> browser.pages().stream().anyMatch(p ->
                p.url().startsWith(HOME) && (category(p, "mooc").count() > 0 || login(p))));
        var centers = browser.pages().stream().filter(p -> p.url().startsWith(HOME)
                && (category(p, "mooc").count() > 0 || login(p))).toList();
        require(centers.size() == 1);
        center = centers.getFirst();
        verify(center);
        var tab = category(center, query.section());
        require(tab.count() == 1);
        if (!active(tab)) {
            var old = links(center, query.courseHint()).all().stream().map(Locator::elementHandle).toList();
            check();
            tab.click();
            center.waitForCondition(() -> login(center) || active(tab) && old.stream().noneMatch(ElementHandle::isVisible));
        }
        center.waitForCondition(() -> links(center, query.courseHint()).count() > 0 || login(center)
                || center.getByText("学期结束").first().isVisible());
        verify(center);
        original = cards(center, query);
        return original;
    }

    static boolean readRequest(String method, String url) {
        var uri = URI.create(url);
        String path = uri.getPath();
        if (path == null || path.contains("%") || path.contains("..") || path.contains("\\")) return false;
        String query = Objects.toString(uri.getQuery(), "");
        if (query.contains("%") || (path + "?" + query).matches(
                "(?i).*(submit|save|update|delete|startAttempt|heartbeat|checkin|upload|recordProgress|logout).*")) {
            return false;
        }
        if (method.equals("GET") || method.equals("HEAD")) return true;
        return method.equals("POST") && url.startsWith(HOME)
                && path.matches("/(?:dwr/call/plaincall|web/j|mob/course)/[a-zA-Z0-9_./]*(?:[./])(?:get|list|query|find|load)[A-Za-z0-9_]+\\.(?:dwr|json|rpc|htm)");
    }

    private static boolean active(Locator tab) {
        String selected = tab.getAttribute("aria-selected");
        return selected != null ? selected.equals("true") : Boolean.TRUE.equals(tab.evaluate("""
                e => !!e.closest('.active,.selected,.current,.z-sel,.j-active,[aria-current="page"]')
                """));
    }

    private static Locator links(Page center, String hint) {
        return center.locator("a:visible").filter(new Locator.FilterOptions().setHasText(hint));
    }

    static Directory cards(Page center, Selection query) throws InputFailure {
        var tab = category(center, query.section());
        require(tab.count() == 1 && active(tab));
        var labels = accounts(center);
        require(labels.count() == 1);
        var account = labels.innerText().strip();
        require(!account.isBlank());
        var cards = new ArrayList<Card>();
        for (var link : links(center, query.courseHint()).all()) {
            String name = link.innerText().strip();
            if (!name.contains(query.courseHint())) continue;
            var parent = link.locator("xpath=../..");
            String info = parent.innerText();
            if (info.contains("已结束") || info.contains("已结课")) continue;
            require(info.contains("学期结束") && !info.contains("未开课"));
            String href = link.getAttribute("href");
            require(href != null && !href.isBlank());
            String address = URI.create(HOME).resolve(href).toString();
            courseKey(address);
            var group = parent.locator(".term:visible,.semester:visible,[data-role=term]:visible");
            require(group.count() <= 1);
            String label = group.count() == 1 ? group.innerText().strip() : "";
            if (label.isEmpty()) {
                var match = TERM.matcher(info.replace(name, ""));
                if (match.find()) {
                    label = match.group();
                    require(!match.find());
                } else {
                    var tid = Pattern.compile("[?&](tid|termId)=([0-9]+)").matcher(address);
                    if (tid.find()) label = "学期 " + tid.group(2);
                }
            }
            cards.add(new Card(name, label, false, address));
        }
        return new Directory(account, query.section(), List.copyOf(cards));
    }

    private static Locator accounts(Page page) {
        return page.locator(".j-userName:visible,.u-userInfo .name:visible,.user-info .nickname:visible,"
                + ".m-personInfo .name:visible,.u-navUser .name:visible,.j-nickname:visible,[data-role=account-name]:visible");
    }

    @Override public MoocSnapshot tasks(Binding binding, Card card) throws InputFailure, InterruptedException {
        verify(center);
        require(original.equals(cards(center, query)));
        expectedCourse = courseKey(card.link());
        course = browser.newPage();
        check();
        course.navigate(card.link(), new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        spoc = binding.section().equals("spoc");
        var nav = named(course, spoc ? AriaRole.MENUITEM : AriaRole.LINK, "测验与作业");
        course.waitForCondition(() -> nav.count() > 0 || login(course));
        verifyCourse(binding);
        require(nav.count() == 1 && named(course, spoc ? AriaRole.LINK : AriaRole.MENUITEM, "测验与作业").count() == 0);
        String href = nav.getAttribute("href");
        if (href != null && !href.isBlank() && !href.equals("#") && !href.matches("javascript:void\\(0\\);?")) {
            require(allowed(URI.create(course.url()).resolve(href).toString()));
        }
        check();
        nav.click();
        blocks = blocks(course, spoc);
        var empty = course.getByText("老师还没有发布测试和作业", new Page.GetByTextOptions().setExact(true));
        course.waitForCondition(() -> blocks.count() > 0 || login(course) || (!spoc && empty.isVisible()));
        verifyCourse(binding);
        if (blocks.count() == 0) {
            available(!spoc && empty.isVisible() && course.getByText("源课程").count() == 0);
            return new MoocSnapshot(expectedCourse, List.of(), true);
        }
        int size = blocks.count();
        available(size <= 2000);
        if (spoc) require(size == headings(course).count());
        var names = new LinkedHashSet<String>();
        for (var block : blocks.all()) {
            var heading = title(block, spoc);
            require(TASK.matcher(heading).find() && names.add(heading));
        }
        var ordered = List.copyOf(names);
        var rows = new ArrayList<MoocSnapshot.Row>();
        for (int i = 0; i < size; i++) {
            check();
            var block = blocks.nth(i);
            String title = title(block, spoc);
            require(ordered.get(i).equals(title));
            if (!spoc) {
                var expand = block.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("展开详情").setExact(true));
                require(expand.count() <= 1);
                if (expand.count() == 1) {
                    require(Boolean.TRUE.equals(expand.evaluate("e => !e.closest('a,form') && !e.hasAttribute('formaction')")));
                    check();
                    expand.click();
                    course.waitForCondition(() -> expand.count() == 0 && block.getByText(
                            Pattern.compile("有效提交次数|作业提交阶段|已结束|测验已关闭|查看答卷|查看提交|已完成")).count() > 0);
                }
            }
            require(title.equals(title(block, spoc)));
            rows.add(row(block, title));
        }
        verifyCourse(binding);
        require(size == blocks.count() && (!spoc || size == headings(course).count()));
        for (int i = 0; i < size; i++) require(ordered.get(i).equals(title(blocks.nth(i), spoc)));
        collected = List.copyOf(rows);
        return new MoocSnapshot(expectedCourse, rows, false);
    }

    private void verifyCourse(Binding b) throws InputFailure, InterruptedException {
        verify(course);
        require(allowed(course.url()) && original.equals(cards(center, query)));
        var account = accounts(course);
        require(account.count() == 0 || account.count() == 1 && account.innerText().strip().equals(original.account()));
        var title = course.getByText(b.course(), new Page.GetByTextOptions().setExact(true))
                .filter(new Locator.FilterOptions().setVisible(true));
        require(title.count() == 1);
    }

    static Locator blocks(Page page, boolean spoc) {
        if (!spoc) return page.getByRole(AriaRole.ARTICLE);
        return headings(page).locator("xpath=ancestor::*[contains(.,'截止时间')][1]");
    }

    private static Locator headings(Page page) {
        return page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(4))
                .filter(new Locator.FilterOptions().setHasText(TASK));
    }

    static String title(Locator block, boolean spoc) throws InputFailure {
        var node = spoc ? block.locator("h4:visible").filter(new Locator.FilterOptions().setHasText(TASK)) : block;
        require(node.count() == 1);
        return (String) node.evaluate("e => e.innerText.trim().split(/\\n/)[0].trim()");
    }

    static MoocSnapshot.Row row(Locator block, String title) throws InputFailure {
        var meta = (List<?>) block.evaluate("""
                e => {
                    const reviews = e.querySelectorAll('[data-review-id]');
                    const r = reviews.length === 1 ? reviews[0] : null;
                    const batch = r && r.matches('[aria-readonly=true][data-status=ended][data-question-id][data-choice-count]') &&
                        r.checkVisibility({opacityProperty:true,visibilityProperty:true}) && !r.closest('[aria-hidden=true],[hidden]') &&
                        !r.querySelector('button,a,form,input:enabled,[contenteditable=true],textarea,select') &&
                        r.querySelectorAll('.j-title .j-richTxt,.j-title.j-richTxt').length === 1
                        ? r.dataset.reviewId : '';
                    const lines = [];
                    const walker = document.createTreeWalker(e, NodeFilter.SHOW_TEXT);
                    while (walker.nextNode()) {
                        const parent = walker.currentNode.parentElement;
                        if (parent.closest('[data-review-id],.j-richTxt,.f-richEditorText,script,style') ||
                            !parent.checkVisibility()) continue;
                        const text = walker.currentNode.textContent.trim();
                        if (text) lines.push(text);
                    }
                    const evidence = lines.filter(t => /截止时间|互评|有效提交次数|提交结果未知|正在读取|加载中|^(本人)?(已提交|未提交|已结束)$/.test(t)
                        || /^[0-9/：:\\s]+$/.test(t));
                    return [e.dataset.quizId || e.dataset.homeworkId || '', evidence.join('\\n'), batch];
                }
                """);
        String details = (String) meta.get(1);
        available(!details.contains("正在读取") && !details.contains("加载中"));
        available(!details.contains("学生互评") || details.indexOf("截止时间") != details.lastIndexOf("截止时间"));
        return new MoocSnapshot.Row((String) meta.get(0), title, details, (String) meta.get(2));
    }

    @Override public QuestionData question(int position, String batch) throws InputFailure, InterruptedException {
        verify(course);
        require(allowed(course.url()) && original.equals(cards(center, query)));
        var block = blocks.nth(position);
        require(collected.get(position).equals(row(block, title(block, spoc))));
        check();
        return one(block, batch);
    }

    static QuestionData one(Locator block, String batch) throws InputFailure {
        var data = (List<?>) block.evaluate("""
                (e, batch) => {
                    const roots = e.querySelectorAll('[data-review-id]');
                    const r = roots[0];
                    const visible = n => n && n.checkVisibility({opacityProperty:true,visibilityProperty:true})
                        && !n.closest('[aria-hidden=true],[hidden]') && n.getClientRects().length;
                    const plain = n => visible(n) && [...n.querySelectorAll('*')].every(c =>
                        visible(c) && ['SPAN','P','B','STRONG','EM'].includes(c.tagName) &&
                        !c.attributes.length) && !n.matches('[style],[dir]') && !n.querySelector('img,math,svg')
                        && !/[\\u200b-\\u200f\\u202a-\\u202e\\u2060-\\u206f\\ufeff]/.test(n.textContent)
                        ? n.textContent.trim() : '';
                    if (roots.length !== 1 || !visible(r) || r.dataset.reviewId !== batch ||
                        !r.matches('[aria-readonly=true][data-status=ended]') ||
                        r.querySelector('button,a,form,input:enabled,textarea,select,[contenteditable=true]')) return [];
                    const titles = r.querySelectorAll('.j-title .j-richTxt,.j-title.j-richTxt');
                    const inputs = [...r.querySelectorAll('input')];
                    if (titles.length !== 1 || !inputs.length || inputs.length !== r.querySelectorAll('li').length ||
                        inputs.length !== Number(r.dataset.choiceCount)) return [];
                    const result = [r.dataset.questionId, plain(titles[0]), inputs[0].type];
                    for (const input of inputs) {
                        const li = input.closest('li');
                        if (!visible(input) || !input.disabled || !li || input.type !== inputs[0].type ||
                            li.querySelectorAll('.f-richEditorText').length !== 1) return [];
                        result.push(input.dataset.optionId, plain(li.querySelector('.f-richEditorText')));
                    }
                    return result;
                }
                """, batch);
        require(data != null && data.size() >= 7 && data.stream().allMatch(v -> v instanceof String s && !s.isBlank()));
        require(data.get(2).equals("radio") || data.get(2).equals("checkbox"));
        var choices = new ArrayList<QuizInput.Choice>();
        for (int i = 3; i < data.size(); i += 2) {
            choices.add(new QuizInput.Choice(alias(data.get(i)), (String) data.get(i + 1)));
        }
        return new QuestionData(alias(data.getFirst()), (String) data.get(1), List.copyOf(choices),
                data.get(2).equals("radio") ? QuizInput.Kind.SINGLE : QuizInput.Kind.MULTIPLE);
    }

    private static String alias(Object id) throws InputFailure {
        require(id instanceof String s && s.matches("[A-Za-z0-9_-]{1,80}"));
        return id.toString();
    }

    @Override public void close() {
        Thread.interrupted();
        try {
            if (browser != null) browser.close();
        } finally {
            if (driver != null) driver.close();
        }
    }
}
