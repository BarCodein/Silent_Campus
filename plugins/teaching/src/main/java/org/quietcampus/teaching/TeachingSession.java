package org.quietcampus.teaching;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.WaitUntilState;
import org.quietcampus.api.InputFailure;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import static org.quietcampus.teaching.ChromeTeachingReader.Section;
import static org.quietcampus.teaching.TeachingDiagnostics.Counter;
import static org.quietcampus.teaching.TeachingDiagnostics.Stage;
import static org.quietcampus.teaching.TeachingDom.*;
import static org.quietcampus.teaching.TeachingInput.checkInterrupted;
import static org.quietcampus.teaching.TeachingInput.require;

/** 每轮独立上下文。点击范围仅含列表导航、已核实的课程卡、任务菜单和课堂日志筛选。 */
final class TeachingSession {
    private final BrowserContext context;
    private final CourseBinding binding;
    private final Section section;
    private final Set<String> staticHosts;
    private final TeachingDiagnostics.Trace trace;
    private final boolean mooc;
    private int knownPages = 1;

    TeachingSession(BrowserContext context, CourseBinding binding, Section section, Set<String> staticHosts,
                    TeachingDiagnostics.Trace trace) {
        this.context = context;
        this.binding = binding;
        this.section = section;
        this.staticHosts = staticHosts;
        this.trace = trace;
        mooc = MoocInput.ID.equals(binding.source().pluginId());
    }

    TeachingReader.View collect() throws InputFailure, InterruptedException {
        try {
            require(mooc || YuketangInput.ID.equals(binding.source().pluginId()));
            require(context.pages().size() <= 1);
            context.setDefaultTimeout(12000);
            context.routeWebSocket("**/*", socket -> {
                trace.add(Counter.BLOCKED_SOCKET);
                socket.close();
            });
            context.route("**/*", route -> {
                var request = route.request();
                boolean document = request.isNavigationRequest();
                if (!"GET".equals(request.method())) {
                    trace.add(Counter.BLOCKED_METHOD);
                    route.abort();
                } else if (TeachingRoutes.allowed(request.url(), mooc, document, staticHosts)) {
                    if (document) trace.add(Counter.DOCUMENTS);
                    else if (Set.of("stylesheet", "script", "font", "image").contains(request.resourceType())) {
                        trace.add(Counter.STATIC_RESOURCES);
                    }
                    route.fallback();
                } else {
                    trace.add(document ? Counter.BLOCKED_DOCUMENT : Counter.BLOCKED_RESOURCE);
                    route.abort();
                }
            });
            trace.at(Stage.LANDING);
            Page home = context.pages().isEmpty() ? context.newPage() : context.pages().getFirst();
            require(home.url().equals("about:blank"));
            checkInterrupted();
            home.navigate(mooc ? ChromeTeachingReader.MOOC : ChromeTeachingReader.RAIN,
                    new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(30000));
            var page = mooc ? moocList(home) : rainLog(home);
            check(page);
            var rows = mooc ? taskRows(page) : allLessons(page);
            check(page);
            trace.set(Counter.ROWS, rows.size());
            return new TeachingReader.View(binding, rows);
        } catch (IllegalArgumentException invalid) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        } catch (PlaywrightException unavailable) {
            checkInterrupted();
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    private List<TeachingReader.Row> taskRows(Page page) throws InputFailure, InterruptedException {
        trace.at(Stage.TASK_LIST);
        var rows = TeachingDom.mooc(page, binding, section, trace);
        check(page);
        require(rows.equals(TeachingDom.mooc(page, binding, section, trace)));
        return rows;
    }

    private List<TeachingReader.Row> allLessons(Page page) throws InputFailure, InterruptedException {
        trace.at(Stage.LOG_LIST);
        var rows = rain(page, binding);
        for (int scrolls = 0; scrolls <= 8; scrolls++) {
            check(page);
            var panel = logPanel(page, binding);
            trace.set(Counter.LOG_HEADINGS, rows.size());
            if (complete(panel)) {
                trace.set(Counter.END_MARKERS, 1);
                require(rows.equals(rain(page, binding)) && complete(panel));
                return rows;
            }
            require(scrolls < 8);
            trace.at(Stage.SCROLL);
            trace.add(Counter.SCROLLS);
            var headings = panel.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setLevel(2));
            int previous = rows.size();
            headings.last().scrollIntoViewIfNeeded();
            page.waitForCondition(() -> login(page) || complete(panel) || headings.count() > previous,
                    new Page.WaitForConditionOptions().setTimeout(5000));
            check(page);
            var expanded = rain(page, binding);
            require(expanded.size() >= rows.size() && expanded.subList(0, rows.size()).equals(rows));
            require(expanded.size() > rows.size() || complete(logPanel(page, binding)));
            rows = expanded;
        }
        throw new InputFailure(InputFailure.Reason.INVALID_DATA);
    }

    private Locator section(Page page, Section target) {
        return page.getByText(sectionLabel(target))
                .filter(new Locator.FilterOptions().setVisible(true));
    }

    private static Pattern sectionLabel(Section target) {
        return Pattern.compile("^" + target.name() + "课程(?:\\s*[（(]?\\d+[)）]?)?$");
    }

    private Locator menu(Page page) {
        return role(page, section == Section.MOOC ? AriaRole.LINK : AriaRole.MENUITEM, "测验与作业");
    }

    private Locator courseList(Page center, Locator category) {
        String controlled = category.getAttribute("aria-controls");
        if (controlled != null) {
            require(controlled.matches("[A-Za-z0-9_.:-]{1,100}"));
            return only(center.locator("[id='" + controlled + "']"));
        }
        var panels = center.getByRole(AriaRole.TABPANEL);
        if (panels.count() != 0) {
            var panel = only(panels);
            String label = panel.getAttribute("aria-label");
            if (label != null) require(sectionLabel(section).matcher(label.strip()).matches());
            String labelledBy = panel.getAttribute("aria-labelledby");
            if (labelledBy != null) require(labelledBy.equals(category.getAttribute("id")));
            return panel;
        }
        var container = category.locator("xpath=ancestor::section[1]");
        if (container.count() > 0) return only(container);
        // 旧版只有单一共享列表。两个分区都在场时必须能证明选择已完成。
        if (section(center, section == Section.MOOC ? Section.SPOC : Section.MOOC).count() > 0) {
            require("true".equals(category.getAttribute("aria-selected")));
        }
        return center.locator("body");
    }

    private Page moocList(Page home) throws InputFailure, InterruptedException {
        var button = role(home, AriaRole.BUTTON, "我的课程");
        var link = role(home, AriaRole.LINK, "个人中心");
        landing(home, () -> button.first().isVisible() || link.first().isVisible());
        trace.at(Stage.COURSE_CENTER);
        var center = follow(home, only(button.count() > 0 ? button : link),
                () -> section(home, Section.MOOC).first().isVisible());
        ready(center, () -> section(center, Section.MOOC).first().isVisible());
        trace.at(Stage.COURSE_SECTION);
        var category = section(center, section);
        trace.set(Counter.SECTION_MATCHES, category.count());
        only(category);
        if ((section == Section.SPOC && !"true".equals(category.getAttribute("aria-selected")))
                || "false".equals(category.getAttribute("aria-selected"))) {
            require(follow(center, category, () -> "true".equals(category.getAttribute("aria-selected"))
                    || category.getAttribute("aria-selected") == null
                    && text(center.locator("body"), binding.course()).first().isVisible()) == center);
        }
        require(!"false".equals(category.getAttribute("aria-selected")));
        trace.at(Stage.COURSE_CARD);
        ready(center, () -> text(center.locator("body"), binding.course()).first().isVisible());
        var target = courseCard(courseList(center, only(category)), binding, true, trace);
        var anchor = only(target.locator("xpath=ancestor-or-self::a[1]"));
        var page = follow(center, anchor, () -> menu(center).first().isVisible());
        trace.at(Stage.TASK_MENU);
        ready(page, () -> menu(page).first().isVisible());
        trace.set(Counter.MENU_MATCHES, menu(page).count());
        heading(page);
        trace.at(Stage.TASK_MENU);
        var list = follow(page, only(menu(page)), () -> tasksVisible(page));
        trace.at(Stage.TASK_LIST);
        ready(list, () -> tasksVisible(list));
        return list;
    }

    private boolean tasksVisible(Page page) {
        // SPOC 的本班空提示与源课程任务可能同时存在，不能以该提示提前结束等待。
        return page.getByText(Pattern.compile("截止时间")).filter(new Locator.FilterOptions().setVisible(true))
                .first().isVisible() || section == Section.MOOC && emptyTasks(page);
    }

    private Page rainLog(Page home) throws InputFailure, InterruptedException {
        var student = role(home, AriaRole.TAB, "我听的课");
        landing(home, () -> student.first().isVisible());
        trace.at(Stage.STUDENT_TAB);
        if (!"true".equals(only(student).getAttribute("aria-selected"))) {
            require(follow(home, student, () -> "true".equals(student.getAttribute("aria-selected"))) == home);
        }
        var panel = role(home, AriaRole.TABPANEL, "我听的课");
        ready(home, () -> text(panel, binding.course()).first().isVisible());
        require("true".equals(only(student).getAttribute("aria-selected")));
        trace.at(Stage.COURSE_CARD);
        var title = courseCard(only(panel), binding, false, trace);
        var log = follow(home, title, () -> home.getByRole(AriaRole.RADIOGROUP).first().isVisible());
        trace.at(Stage.LOG_FILTER);
        ready(log, () -> log.getByRole(AriaRole.RADIOGROUP).first().isVisible());
        heading(log);
        trace.at(Stage.LOG_FILTER);
        only(text(log.locator("body"), "学习日志"));
        var radio = classroom(log);
        var panels = visibleLogPanels(log);
        trace.set(Counter.LOG_PANELS, panels.count());
        if (!radio.isChecked()) {
            var previous = only(panels).innerText();
            require(follow(log, radio, radio::isChecked) == log);
            ready(log, () -> radio.isChecked() && panels.count() == 1 && !previous.equals(panels.first().innerText()));
        }
        trace.at(Stage.LOG_LIST);
        ready(log, () -> visibleLogPanels(log).getByRole(AriaRole.HEADING,
                new Locator.GetByRoleOptions().setLevel(2)).first().isVisible()
                || emptyLog(visibleLogPanels(log)));
        return log;
    }

    private void heading(Page page) {
        trace.at(Stage.COURSE_HEADING);
        trace.set(Counter.COURSE_HEADINGS, page.getByRole(AriaRole.HEADING,
                new Page.GetByRoleOptions().setLevel(1)).count());
        courseHeading(page, binding);
    }

    private void landing(Page page, BooleanSupplier expected) throws InputFailure, InterruptedException {
        try {
            page.waitForCondition(() -> expired(page) || unavailable(page) || (!login(page) && expected.getAsBoolean()),
                    new Page.WaitForConditionOptions().setTimeout(45000));
        } catch (TimeoutError timeout) {
            checkInterrupted();
            if (login(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            throw timeout;
        }
        trace.at(Stage.ACCOUNT);
        check(page);
    }

    private void ready(Page page, BooleanSupplier expected) throws InputFailure, InterruptedException {
        page.waitForCondition(() -> login(page) || unavailable(page) || expected.getAsBoolean(),
                new Page.WaitForConditionOptions().setTimeout(35000));
        check(page);
    }

    private void check(Page page) throws InputFailure, InterruptedException {
        checkInterrupted();
        verifyLocation(page);
        if (loading(page)) {
            trace.add(Counter.LOADING_WAITS);
            page.waitForCondition(() -> Thread.currentThread().isInterrupted() || login(page)
                    || unavailable(page) || !loading(page), new Page.WaitForConditionOptions().setTimeout(10000));
            checkInterrupted();
            verifyLocation(page);
        }
        verify(page, binding, trace);
    }

    private void verifyLocation(Page page) {
        require(context.pages().size() == knownPages && trace.count(Counter.BLOCKED_DOCUMENT) == 0);
        require(ChromeTeachingReader.allowed(page.url(), mooc, true));
    }

    private Page follow(Page page, Locator target, BooleanSupplier samePageReady)
            throws InputFailure, InterruptedException {
        check(page);
        only(target);
        checkNavigationLabel(target);
        var button = target.locator("xpath=ancestor::*[self::button or @role='button'][1]");
        if (button.count() > 0) checkNavigationLabel(only(button));
        var link = target.locator("xpath=ancestor-or-self::a[1]");
        if (link.count() != 0) {
            checkNavigationLabel(link);
            String href = link.getAttribute("href");
            require(href != null && !href.isBlank() && ChromeTeachingReader.allowed(
                    URI.create(page.url()).resolve(href).toString(), mooc, true));
        }
        require(target.locator("xpath=ancestor-or-self::*[self::form or @form or @formaction or @download]"
                + " | descendant::*[self::form or @form or @formaction or @download]").count() == 0);
        List<Page> before = List.copyOf(context.pages());
        target.click(new Locator.ClickOptions().setTimeout(5000));
        page.waitForCondition(() -> context.pages().size() != before.size() || login(page) || unavailable(page)
                || trace.count(Counter.BLOCKED_DOCUMENT) != 0 || samePageReady.getAsBoolean(),
                new Page.WaitForConditionOptions().setTimeout(12000));
        var opened = context.pages().stream().filter(candidate -> !before.contains(candidate)).toList();
        trace.set(Counter.POPUPS, trace.count(Counter.POPUPS) + opened.size());
        require(opened.size() <= 1 && trace.count(Counter.BLOCKED_DOCUMENT) == 0);
        knownPages += opened.size();
        if (opened.isEmpty()) check(page);
        return opened.isEmpty() ? page : opened.getFirst();
    }

    private static void checkNavigationLabel(Locator locator) {
        for (String attribute : List.of("aria-label", "title")) {
            String label = locator.getAttribute(attribute);
            require(label == null || !action(label));
        }
        require(!action(locator.innerText()));
    }
}
