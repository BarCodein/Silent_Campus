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
    private static final Pattern LOGIN = Pattern.compile(
            "扫码登录|重新登录|登录失效|登录已过期|请先登录|登录\\s*[/|]\\s*注册|登录过期|未登录");
    private static final Pattern EXPIRED = Pattern.compile("重新登录|登录失效|登录已过期|登录过期");
    private static final Pattern END = Pattern.compile("没有更多(?:数据|内容)?了?|已加载全部|已全部加载|已到底|到底了");
    private static final Pattern MORE = Pattern.compile("加载更多|查看更多|下一页|下拉加载更多");
    private static final Pattern LOADING = Pattern.compile("加载中|正在加载|加载失败|网络错误|请重试");
    private static final Pattern INACTIVE = Pattern.compile("课程已结束|学期已结束|已结课|已结束|已归档|已过期");
    private static final Pattern ACTION = Pattern.compile("进入课堂|签到|正在上课|正在直播|立即参加|加入课程|开始作业|开始答题");
    private static final Pattern DEADLINE = Pattern.compile(
            "^(?:提交)?截止时间\\s*[：:]?\\s*(\\d{4}[/-]\\d{2}[/-]\\d{2}\\s+\\d{2}:\\d{2})(?:\\s*[(（]北京时间[)）])?$");
    private static final Pattern DAY = Pattern.compile("^(\\d{1,2}-\\d{1,2})\\s*周([一二三四五六日天])$");
    private static final Pattern DATE_TIME = Pattern.compile(
            "^(\\d{1,2}-\\d{1,2}\\s*周[一二三四五六日天])\\s+(\\d{2}:\\d{2})$");
    private static final Pattern TIME = Pattern.compile("^(?:[01]\\d|2[0-3]):[0-5]\\d$");
    private static final Set<String> SUBMISSION = Set.of("已提交", "未提交", "已完成");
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

    static void verify(Page page, CourseBinding binding) throws InputFailure {
        verify(page, binding, new TeachingDiagnostics.Trace());
    }

    static void verify(Page page, CourseBinding binding, TeachingDiagnostics.Trace trace) throws InputFailure {
        if (login(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        int dialogs = page.getByRole(AriaRole.DIALOG).count() + page.getByRole(AriaRole.ALERTDIALOG).count();
        trace.set(Counter.DIALOGS, dialogs);
        require(dialogs == 0
                && page.locator("[aria-busy=true]:visible").count() == 0
                && page.getByText(LOADING).filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
        var banner = page.getByRole(AriaRole.BANNER);
        if (banner.count() == 0) banner = page.locator("header:visible, [role=navigation][aria-label=账号]:visible");
        var accounts = text(banner, binding.accountLabel());
        trace.set(Counter.ACCOUNT_MATCHES, accounts.count());
        only(banner);
        only(accounts);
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
            var container = candidate;
            for (int depth = 0; depth < 5; depth++) {
                container = only(container.locator("xpath=.."));
                if (container.locator("xpath=self::body|self::html|self::main|self::*[@role='tabpanel']").count() != 0
                        || container.getByRole(mooc ? AriaRole.LINK : AriaRole.HEADING).count() > 1
                        || container.locator("article:visible, li:visible, [role=listitem]:visible").count() != 0) break;
                var groups = text(container, binding.group());
                if (groups.count() > 0) {
                    trace.add(Counter.GROUP_MATCHES);
                    only(groups);
                    if (INACTIVE.matcher(container.innerText()).find()) {
                        trace.add(Counter.INACTIVE_CARDS);
                    } else if (ACTION.matcher(container.innerText()).find()) {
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
        require(page.getByText(Pattern.compile("^(?:加载更多|下一页)$"))
                .filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
        var articles = section == Section.MOOC ? page.getByRole(AriaRole.ARTICLE)
                : page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(4))
                .filter(new Locator.FilterOptions().setHasText(Pattern.compile("作业|测试|测验")));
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
            String title = section == Section.SPOC ? entry.innerText().strip() : lines.getFirst();
            require(lines.contains(title));
            String time = null;
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (!line.contains("截止时间") || line.startsWith("互评")) continue;
                if (line.matches("(?:提交)?截止时间[：:]?") && i + 1 < lines.size()) {
                    if (i > 0 && lines.get(i - 1).equals("互评")) continue;
                    line += " " + lines.get(++i);
                }
                var match = DEADLINE.matcher(line);
                require(time == null && match.matches());
                time = match.group(1).replace('-', '/').replaceAll("\\s+", " ");
            }
            require(time != null);
            rows.add(new TeachingReader.Row(title, time, status(lines, SUBMISSION)));
            trace.set(Counter.DEADLINES, rows.size());
        }
        require(count == rows.size() && count == articles.count());
        return List.copyOf(rows);
    }

    static Locator classroom(Page page) {
        var filters = only(page.getByRole(AriaRole.RADIOGROUP));
        return only(filters.getByRole(AriaRole.RADIO, new Locator.GetByRoleOptions().setName("课堂").setExact(true)));
    }

    static Locator logPanel(Page page, CourseBinding binding) {
        courseHeading(page, binding);
        only(text(page.locator("body"), "学习日志"));
        require(classroom(page).isChecked());
        return only(visibleLogPanels(page));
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
                && panel.locator("[aria-label*='下一页']:visible, [aria-label*='分页']:visible").count() == 0;
    }

    static List<TeachingReader.Row> rain(Page page, CourseBinding binding) {
        var panel = logPanel(page, binding);
        var headings = panel.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setLevel(2));
        int count = headings.count();
        require(count > 0 && count <= TeachingInput.MAX_ROWS);
        var titles = headings.allInnerTexts().stream().map(String::strip).toList();
        var lines = logLines(panel.innerText());
        require(!lines.contains("老师还没有发布教学活动"));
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
            result.add(new TeachingReader.Row(title, day + " " + time,
                    status(lines.subList(start, index), ATTENDANCE)));
        }
        require(index == lines.size() && count == result.size() && count == headings.count());
        return List.copyOf(result);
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
