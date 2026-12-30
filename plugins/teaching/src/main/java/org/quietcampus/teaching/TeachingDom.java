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

final class TeachingDom {
    private static final Pattern LOGIN = Pattern.compile(
            "扫码登录|重新登录|登录失效|登录已过期|请先登录|登录\\s*[/|]\\s*注册|登录过期|未登录");
    private static final Pattern EXPIRED = Pattern.compile("重新登录|登录失效|登录已过期|登录过期");
    private static final Pattern END = Pattern.compile("没有更多(?:数据|内容)?了?|已加载全部|已全部加载|已到底|到底了");
    private static final Pattern MORE = Pattern.compile("加载更多|查看更多|下一页|下拉加载更多");
    private static final Pattern LOADING = Pattern.compile("加载中|正在加载|加载失败|网络错误|请重试");
    private static final Pattern DEADLINE = Pattern.compile(
            "^(?:提交)?截止时间\\s*[：:]?\\s*(\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2})$");
    private static final Pattern DAY = Pattern.compile("^(\\d{1,2}-\\d{1,2})\\s*周([一二三四五六日天])$");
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
        if (login(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        require(page.getByRole(AriaRole.DIALOG).count() == 0
                && page.getByRole(AriaRole.ALERTDIALOG).count() == 0
                && page.locator("[aria-busy=true]:visible").count() == 0
                && page.getByText(LOADING).filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
        var banner = only(page.getByRole(AriaRole.BANNER));
        only(text(banner, binding.accountLabel()));
    }

    static Locator courseCard(Locator panel, CourseBinding binding, boolean mooc) {
        var title = mooc ? text(panel, binding.course()) : panel.getByRole(AriaRole.HEADING,
                new Locator.GetByRoleOptions().setName(binding.course()).setExact(true));
        only(title);
        var container = title;
        for (int depth = 0; depth < 4; depth++) {
            container = only(container.locator("xpath=.."));
            require(container.locator("xpath=self::body|self::html|self::main|self::*[@role='tabpanel']").count() == 0);
            require(container.getByRole(mooc ? AriaRole.LINK : AriaRole.HEADING).count() <= 1);
            require(container.locator("article:visible, li:visible, [role=listitem]:visible").count() == 0);
            if (text(container, binding.group()).count() > 0) {
                only(text(container, binding.group()));
                require(container.getByText(Pattern.compile("进入课堂|签到|正在上课|正在直播|立即参加|加入课程"))
                        .filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
                return title;
            }
        }
        throw new IllegalArgumentException("No verified course card");
    }

    static void courseHeading(Page page, CourseBinding binding) {
        var heading = only(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(1)));
        var labels = lines(heading.innerText());
        require(labels.equals(List.of(binding.course(), binding.group()))
                || (labels.size() == 1 && labels.getFirst().equals(binding.course() + " " + binding.group())));
    }

    static List<TeachingReader.Row> mooc(Page page, CourseBinding binding) {
        courseHeading(page, binding);
        only(role(page, AriaRole.HEADING, "测验与作业"));
        require(page.getByText(Pattern.compile("^(?:加载更多|下一页)$"))
                .filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
        var articles = page.getByRole(AriaRole.ARTICLE);
        int count = articles.count();
        require(count > 0 && count <= TeachingInput.MAX_ROWS);
        var rows = new ArrayList<TeachingReader.Row>();
        for (var article : articles.all()) {
            var lines = lines(article.innerText());
            require(lines.size() >= 2);
            String time = null;
            for (int i = 1; i < lines.size(); i++) {
                String line = lines.get(i);
                if (!line.contains("截止时间") || line.startsWith("互评")) continue;
                if (line.matches("(?:提交)?截止时间[：:]?") && i + 1 < lines.size()) {
                    line += " " + lines.get(++i);
                }
                var match = DEADLINE.matcher(line);
                require(time == null && match.matches());
                time = match.group(1);
            }
            require(time != null);
            rows.add(new TeachingReader.Row(lines.getFirst(), time, status(lines.subList(1, lines.size()), SUBMISSION)));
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
        return only(page.getByRole(AriaRole.TABPANEL));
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
        var lines = lines(panel.innerText());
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
