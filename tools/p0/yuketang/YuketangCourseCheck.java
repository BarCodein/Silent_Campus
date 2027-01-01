import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import java.util.regex.Pattern;

/** Visible labels only. A hint or a common ancestor never grants permission to join. */
final class YuketangCourseCheck {
    private static final Pattern HINT = Pattern.compile(
            "正在上课|正在直播|正在授课|上课中|课程进行中|课堂进行中|进入课堂|加入课堂|进入直播|进入教室|"
            + "上课了|去上课|去听课|立即签到|去签到|开始签到|进入雨课堂|正在进行|正在听课|进入上课|"
            + "进入课程|加入直播|进入班级|立即进入|去课堂|课堂已开始|上课提醒|直播中|正在开课|进入听课");

    record Evidence(boolean unique, int groupDepth, int panelHints, int pageHints) {
        boolean adjacent() { return unique && groupDepth > 0; }
    }

    static int visible(Locator locator) {
        return Math.toIntExact(locator.all().stream().filter(Locator::isVisible).count());
    }

    static Evidence inspect(Page page, String course, String group) {
        var unknown = new Evidence(false, 0, 0, 0);
        if (!YuketangWatch.official(page) || YuketangWatch.hasPrompt(page)) return unknown;
        return inspectList(page, course, group);
    }

    static Evidence inspectList(Page page, String course, String group) {
        var unknown = new Evidence(false, 0, 0, 0);
        if (course == null || course.isBlank() || group == null || group.isBlank()
                || !YuketangWatch.selected(page)) return unknown;
        Locator panel = YuketangWatch.panel(page);
        Locator title = YuketangWatch.title(page, course);
        if (panel.count() != 1 || !panel.isVisible() || title.count() != 1 || !title.isVisible()) {
            return unknown;
        }
        var exact = new Locator.GetByTextOptions().setExact(true);
        int inPanel = visible(panel.getByText(HINT));
        int onPage = visible(page.getByText(HINT));
        if (visible(panel.getByText(group, exact)) != 1) return new Evidence(false, 0, inPanel, onPage);
        var current = title;
        // Some layouts use nested divs rather than list items. Do not ascend to a shared list.
        for (int i = 1; i <= 3; i++) {
            current = current.locator("xpath=..");
            if (current.count() != 1 || !current.isVisible()
                    || current.getByRole(AriaRole.HEADING).count() != 1
                    || current.locator("xpath=self::*[@role='tabpanel']").count() != 0
                    || current.getByRole(AriaRole.TABPANEL).count() > 0) break;
            if (visible(current.getByText(group, exact)) == 1) {
                return new Evidence(true, i, inPanel, onPage);
            }
        }
        return new Evidence(true, 0, inPanel, onPage);
    }
}
