package org.quietcampus.teaching;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.quietcampus.teaching.TeachingInput.require;
import static org.quietcampus.teaching.TeachingDiagnostics.Counter;
import static org.quietcampus.teaching.ChromeTeachingReader.Section;

final class TeachingDom {
    private static final Pattern EXPIRED = Pattern.compile("重新登录|登录(?:状态)?已?(?:失效|过期)");
    private static final Pattern LOGIN = Pattern.compile(
            EXPIRED.pattern() + "|请先登录|登录后查看|扫码登录|请使用微信扫码|登录\\s*[/|]\\s*注册|未登录");
    private static final Pattern END = Pattern.compile("没有更多(?:数据|内容)?了?|已加载全部|已全部加载|已到底|到底了");
    private static final Pattern MORE = Pattern.compile(
            "^(?:加载更多|查看更多|下一页|下拉加载更多)(?:数据|项目|任务|作业|测验)?(?:…|[.]*)?$");
    private static final Pattern LOADING = Pattern.compile("加载中|正在加载|正在读取|读取中");
    private static final Pattern UNAVAILABLE = Pattern.compile("加载失败|读取失败|网络错误|请重试|网络异常");
    private static final Pattern EMPTY_TASK = Pattern.compile("暂无(?:作业|测验|任务)|老师还没有发布测试和作业");
    private static final Pattern EMPTY_LOG = Pattern.compile("老师还没有发布教学活动|暂无课堂|暂无学习日志");
    private static final String PAGINATION =
            "[aria-label*='下一页']:visible, [aria-label*='分页']:visible, [aria-label*='加载更多']:visible";
    private static final Pattern INACTIVE = Pattern.compile("课程已结束|学期已结束|已结课|已结束|已归档|已过期");
    private static final Pattern ACTION = Pattern.compile("进入课堂|签到|正在上课|正在直播|立即参加|加入课程|进入教室"
            + "|进入直播|参与课堂|加入课堂|进入考试|(?:开始|继续|前往|立即)(?:作业|答题|作答|考试|测验)|提交作业");
    private static final Pattern DEADLINE = Pattern.compile(
            "^(?:(?:作业)?提交)?截止时间(?:\\s*[(（]北京时间[)）])?\\s*[：:]?\\s*(.*)$");
    private static final Pattern PEER_REVIEW = Pattern.compile("^(?:学生|作业)?互评(?:阶段|截止时间|开始时间|中|[:：]|$)");
    private static final Pattern OTHER_ACTIVITY = Pattern.compile(
            "截止时间|已交卷|未交卷|已提交|未提交|开始答题|开始作答|提交作业|已批阅");
    private static final Pattern DAY = Pattern.compile("^(\\d{1,2}-\\d{1,2})\\s*周([一二三四五六日天])$");
    private static final Pattern DATE_TIME = Pattern.compile(
            "^(\\d{1,2}-\\d{1,2}\\s*周[一二三四五六日天])\\s+(\\d{2}:\\d{2})$");
    private static final Pattern TIME = Pattern.compile("^(?:[01]\\d|2[0-3]):[0-5]\\d$");
    private static final Set<String> SUBMISSION = Set.of("已提交", "未提交", "已完成", "已交卷", "未交卷");
    private static final Set<String> CLOSED = Set.of("已截止", "测验已截止", "测验已关闭", "提交已截止");
    private static final Set<String> ATTENDANCE = Set.of("已签到", "未签到", "缺勤", "迟到", "早退", "请假", "正在上课");

    private TeachingDom() {}

    static Locator text(Locator parent, String label) {
        return parent.getByText(label, new Locator.GetByTextOptions().setExact(true))
                .filter(new Locator.FilterOptions().setVisible(true));
    }

    static Locator role(Page page, AriaRole role, String label) {
        return page.getByRole(role, new Page.GetByRoleOptions().setName(label).setExact(true));
    }

    static Locator only(Locator locator) {
        require(locator.count() == 1 && locator.isVisible());
        return locator;
    }

    static boolean login(Page page) {
        return page.getByText(LOGIN).filter(new Locator.FilterOptions().setVisible(true)).count() > 0
                || page.locator("input[type=password]:visible").count() > 0;
    }

    static boolean expired(Page page) {
        return page.getByText(EXPIRED).filter(new Locator.FilterOptions().setVisible(true)).count() > 0;
    }

    static boolean loading(Page page) {
        return page.locator("[aria-busy=true]:visible, [role=progressbar][aria-label*='加载']:visible").count() > 0
                || page.getByText(LOADING).filter(new Locator.FilterOptions().setVisible(true)).count() > 0;
    }

    static boolean emptyTasks(Page page) {
        return page.getByText(EMPTY_TASK).filter(new Locator.FilterOptions().setVisible(true)).count() > 0;
    }

    static boolean emptyLog(Locator panel) {
        return panel.getByText(EMPTY_LOG).filter(new Locator.FilterOptions().setVisible(true)).count() > 0;
    }

    static boolean unavailable(Page page) {
        return page.getByText(UNAVAILABLE).filter(new Locator.FilterOptions().setVisible(true)).count() > 0;
    }

    static boolean action(String label) {
        return ACTION.matcher(label).find();
    }

    static void verify(Page page, CourseBinding binding) throws InputFailure {
        verify(page, binding, new TeachingDiagnostics.Trace());
    }

    static void verify(Page page, CourseBinding binding, TeachingDiagnostics.Trace trace) throws InputFailure {
        if (login(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        if (unavailable(page)) throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        int dialogs = page.locator("dialog[open]:visible, [role=dialog]:visible, [role=alertdialog]:visible, "
                + "[aria-modal=true]:visible").count();
        trace.set(Counter.DIALOGS, dialogs);
        require(dialogs == 0 && !loading(page));
        var banner = page.getByRole(AriaRole.BANNER);
        if (banner.count() == 0) banner = page.locator("header:visible, [role=navigation][aria-label=账号]:visible");
        only(banner);
        var accounts = text(banner, binding.accountLabel());
        int matches = accounts.count();
        if (matches == 0) {
            if (banner.innerText().strip().equals(binding.accountLabel())) matches = 1;
        } else if (matches == 1 && !only(accounts).innerText().strip().equals(binding.accountLabel())) {
            matches = 0;
        }
        trace.set(Counter.ACCOUNT_MATCHES, matches);
        require(matches == 1);
    }

    static Locator courseCard(Locator panel, CourseBinding binding, boolean mooc) {
        return courseCard(panel, binding, mooc, new TeachingDiagnostics.Trace());
    }

    static Locator courseCard(Locator panel, CourseBinding binding, boolean mooc, TeachingDiagnostics.Trace trace) {
        var title = mooc ? text(panel, binding.course()) : panel.getByRole(AriaRole.HEADING,
                new Locator.GetByRoleOptions().setName(binding.course()).setExact(true));
        int count = title.count();
        trace.set(Counter.COURSE_TITLES, count);
        require(count > 0 && count <= 32);
        var matches = new ArrayList<Locator>();
        for (var candidate : title.all()) {
            if (!candidate.innerText().strip().equals(binding.course())) continue;
            var container = candidate;
            for (int depth = 0; depth < 5; depth++) {
                container = only(container.locator("xpath=.."));
                if (container.and(panel).count() != 0
                        || container.locator("xpath=self::body|self::html|self::main|self::*[@role='tabpanel']").count() != 0
                        || container.getByRole(mooc ? AriaRole.LINK : AriaRole.HEADING).count() > 1
                        || container.locator("article:visible, li:visible, [role=listitem]:visible").count() != 0) break;
                var groups = text(container, binding.group());
                if (groups.count() > 0) {
                    require(only(groups).innerText().strip().equals(binding.group()));
                    trace.add(Counter.GROUP_MATCHES);
                    if (INACTIVE.matcher(container.innerText()).find()) {
                        trace.add(Counter.INACTIVE_CARDS);
                    } else if (action(container.innerText())) {
                        trace.add(Counter.ACTION_BLOCKS);
                    } else {
                        matches.add(candidate);
                    }
                    break;
                }
                if (container.locator("xpath=self::article|self::li|self::*[@role='listitem']").count() != 0) break;
            }
        }
        trace.set(Counter.TARGET_CARDS, matches.size());
        require(matches.size() == 1 && title.count() == count);
        return only(matches.getFirst());
    }

    static void courseHeading(Page page, CourseBinding binding) {
        var heading = only(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(1)));
        var labels = lines(heading.innerText());
        if (labels.equals(List.of(binding.course(), binding.group()))
                || labels.equals(List.of(binding.course() + " " + binding.group()))) return;
        require(labels.equals(List.of(binding.course())));
        var container = only(heading.locator("xpath=.."));
        require(container.locator("xpath=self::body|self::html|self::main").count() == 0);
        require(lines(container.innerText()).equals(List.of(binding.course(), binding.group())));
        only(text(container, binding.group()));
    }

    static List<TeachingReader.Row> mooc(Page page, CourseBinding binding) {
        return mooc(page, binding, Section.MOOC, new TeachingDiagnostics.Trace());
    }

    static List<TeachingReader.Row> mooc(Page page, CourseBinding binding, Section section,
                                         TeachingDiagnostics.Trace trace) {
        courseHeading(page, binding);
        if (section == Section.MOOC) only(role(page, AriaRole.HEADING, "测验与作业"));
        else only(role(page, AriaRole.MENUITEM, "测验与作业"));
        if (emptyTasks(page)) {
            require(section == Section.SPOC);
            only(text(page.locator("body"), "源课程内容"));
        }
        require(!loading(page) && !unavailable(page) && page.locator(PAGINATION).count() == 0);
        require(page.getByText(MORE).filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
        var articles = section == Section.MOOC ? page.getByRole(AriaRole.ARTICLE)
                : page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(4))
                .filter(new Locator.FilterOptions().setHasText(MoocInput.TASK));
        int count = articles.count();
        trace.set(section == Section.MOOC ? Counter.ARTICLES : Counter.TASK_HEADINGS, count);
        require(count > 0 && count <= TeachingInput.MAX_ROWS);
        var rows = new ArrayList<TeachingReader.Row>();
        for (var entry : articles.all()) {
            var article = entry;
            if (section == Section.SPOC) {
                article = only(entry.locator("xpath=ancestor::*[contains(.,'截止时间')][1]"));
                require(article.locator("xpath=self::html|self::body|self::main").count() == 0
                        && article.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setLevel(4)).count() == 1);
            }
            var lines = lines(article.innerText());
            require(lines.size() >= 2);
            String title;
            if (section == Section.SPOC) {
                title = entry.innerText().strip();
            } else {
                var headings = article.getByRole(AriaRole.HEADING);
                title = headings.count() == 0 ? lines.getFirst() : only(headings).innerText().strip();
            }
            rows.add(taskRow(title, lines));
            trace.set(Counter.DEADLINES, rows.size());
        }
        require(count == rows.size() && count == articles.count());
        return List.copyOf(rows);
    }

    // 阶段名称、截止标签和日期可能各占一行。互评阶段的已完成不代表本人已提交作业。
    static TeachingReader.Row taskRow(String title, List<String> lines) {
        require(lines.contains(title));
        String displayTitle = title;
        if (!MoocInput.TASK.matcher(title).find()) {
            // 独立类型标签与标题组合，避免把同日的不同实验都记为“作业”。
            require(lines.size() > 1 && lines.get(1).equals(title) && MoocInput.TASK.matcher(lines.getFirst()).matches());
            displayTitle = "【" + lines.getFirst() + "】" + title;
        }
        String time = null;
        boolean peer = false;
        var submission = new ArrayList<String>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            require(!ATTENDANCE.contains(line));
            if (line.equals(title)) continue;
            if (PEER_REVIEW.matcher(line).find()) peer = true;
            if (line.matches("(?:作业)?提交(?:阶段)?") || line.startsWith("作业提交截止时间")) peer = false;
            if (peer) continue;
            if (!line.contains("截止时间")) {
                submission.add(line);
                continue;
            }
            var match = DEADLINE.matcher(line);
            require(time == null && match.matches());
            String value = match.group(1);
            if (value.isBlank()) {
                require(i + 1 < lines.size());
                value = lines.get(++i);
            }
            if (!value.contains(":") && i + 1 < lines.size()) value += " " + lines.get(++i);
            time = TeachingTime.display(TeachingTime.deadline(value));
        }
        require(time != null);
        String progress = status(submission, SUBMISSION);
        if (progress.isEmpty() && submission.stream().anyMatch(CLOSED::contains)) progress = "已截止";
        return new TeachingReader.Row(displayTitle, time, progress);
    }

    static Locator classroom(Page page) {
        var filters = only(page.getByRole(AriaRole.RADIOGROUP));
        return only(filters.getByRole(AriaRole.RADIO, new Locator.GetByRoleOptions().setName("课堂").setExact(true)));
    }

    static Locator logPanel(Page page, CourseBinding binding) {
        courseHeading(page, binding);
        var log = only(text(page.locator("body"), "学习日志"));
        var radio = classroom(page);
        require(radio.isChecked());
        only(page.getByRole(AriaRole.RADIOGROUP).getByRole(AriaRole.RADIO,
                new Locator.GetByRoleOptions().setChecked(true)));
        var panel = only(visibleLogPanels(page));
        String label = panel.getAttribute("aria-label");
        require(label == null || Set.of("课堂", "课堂日志", "学习日志").contains(label.strip()));
        String labelledBy = panel.getAttribute("aria-labelledby");
        require(labelledBy == null || labelledBy.equals(radio.getAttribute("id"))
                || labelledBy.equals(log.getAttribute("id")));
        String controls = radio.getAttribute("aria-controls");
        require(controls == null || controls.equals(panel.getAttribute("id")));
        return panel;
    }

    static Locator visibleLogPanels(Page page) {
        var panels = page.getByRole(AriaRole.TABPANEL);
        return panels.count() == 0 ? page.locator("section[aria-label=学习日志]:visible, [role=region][aria-label=学习日志]:visible")
                : panels;
    }

    static boolean complete(Locator panel) {
        var lines = lines(panel.innerText());
        return !lines.isEmpty() && END.matcher(lines.getLast()).matches()
                && lines.stream().noneMatch(line -> MORE.matcher(line).matches())
                && panel.locator(PAGINATION).count() == 0;
    }

    static List<TeachingReader.Row> rain(Page page, CourseBinding binding) {
        var panel = logPanel(page, binding);
        var headings = panel.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setLevel(2));
        int count = headings.count();
        require(count > 0 && count <= TeachingInput.MAX_ROWS);
        var titles = headings.allInnerTexts().stream().map(String::strip).toList();
        var lines = logLines(panel.innerText());
        require(!emptyLog(panel));
        require(lines.stream().noneMatch(line -> OTHER_ACTIVITY.matcher(line).find()));
        var result = new ArrayList<TeachingReader.Row>();
        String day = null;
        int index = 0;
        // A day can cover several consecutive lessons. A time and personal label never carry over.
        for (String title : titles) {
            require(index < lines.size());
            var date = DAY.matcher(lines.get(index));
            if (date.matches()) {
                day = date.group(1) + " 周" + date.group(2);
                index++;
            }
            require(day != null && index + 1 < lines.size() && TIME.matcher(lines.get(index)).matches());
            String time = lines.get(index++);
            require(lines.get(index++).equals(title));
            int start = index;
            while (index < lines.size() && !DAY.matcher(lines.get(index)).matches()
                    && !TIME.matcher(lines.get(index)).matches()) {
                index++;
            }
            String attendance = status(lines.subList(start, index), ATTENDANCE);
            if (!attendance.isEmpty()) {
                checkAttendance(headings.nth(result.size()), time, title, attendance);
            }
            result.add(new TeachingReader.Row(title, day + " " + time, attendance));
        }
        require(index == lines.size() && count == result.size() && count == headings.count());
        return List.copyOf(result);
    }

    private static void checkAttendance(Locator heading, String time, String title, String attendance) {
        var item = heading.locator("xpath=ancestor::*[self::article or self::li or @role='listitem'][1]");
        if (item.count() > 0) {
            var local = logLines(only(item).innerText());
            only(item.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setLevel(2)));
            require(local.contains(time) && local.contains(title) && local.contains(attendance));
            if (attendance.equals("正在上课")) {
                var state = only(text(item, attendance));
                require(state.locator("xpath=ancestor-or-self::*[self::aside or self::footer or self::nav"
                        + " or self::header or @role='alert']").count() == 0);
            }
        } else if (attendance.equals("正在上课")) {
            // 无行容器时只接受上一个相邻元素的开始时刻和下一个相邻元素的单独提示。
            var before = only(heading.locator("xpath=preceding-sibling::*[1]"));
            var after = only(heading.locator("xpath=following-sibling::*[1]"));
            require(after.locator("xpath=self::aside|self::footer|self::nav|self::header|self::*[@role='alert']")
                    .count() == 0 && after.innerText().strip().equals(attendance));
            var lines = logLines(before.innerText());
            require(!lines.isEmpty() && lines.getLast().equals(time));
        }
    }

    private static List<String> logLines(String content) {
        var raw = lines(content);
        var result = new ArrayList<String>();
        for (int i = 0; i < raw.size(); i++) {
            String line = raw.get(i);
            if (i == 0 && (line.equals("学习日志") || line.equals("课堂"))) continue;
            if (line.matches("\\d{1,2}-\\d{1,2}") && i + 1 < raw.size()
                    && raw.get(i + 1).matches("周[一二三四五六日天]")) {
                line += " " + raw.get(++i);
            }
            var combined = DATE_TIME.matcher(line);
            if (combined.matches()) {
                result.add(combined.group(1));
                result.add(combined.group(2));
            } else {
                result.add(line);
            }
        }
        return result;
    }

    private static List<String> lines(String content) {
        require(content.length() <= 262144);
        return content.lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    private static String status(List<String> lines, Set<String> labels) {
        var matches = lines.stream().filter(labels::contains).toList();
        require(matches.size() <= 1);
        return matches.isEmpty() ? "" : matches.getFirst();
    }
}
