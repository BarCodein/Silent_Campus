package org.quietcampus.demo;

import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/** 离线样本按本机日期换版。第二页故意重叠一条，模拟断点补拉。 */
public final class DemoPlugin implements PullInput {
    @Override
    public String id() { return "demo"; }

    @Override
    public int apiMajor() { return 1; }

    @Override
    public Origin origin() { return Origin.DEMO; }

    @Override
    public Page pull(SourceKey source, Optional<String> cursor) {
        var zone = ZoneId.systemDefault();
        var today = LocalDate.now(zone);
        var observed = today.atStartOfDay(zone).toInstant();
        long revision = today.toEpochDay();
        var report = new RawItem(new ItemKey(source, "01"), revision, RawItem.Kind.ASSIGNMENT,
                "提交实验报告", "整理本周的实验数据，附上结果分析和复现步骤。",
                observed, Optional.of(today.atTime(22, 0).atZone(zone).toInstant()), RawItem.Progress.OPEN);
        var notice = new RawItem(new ItemKey(source, "02"), revision, RawItem.Kind.ANNOUNCEMENT,
                "答疑教室调整", "本周答疑改在图书馆二层研讨室进行，时间不变。",
                observed, Optional.empty(), RawItem.Progress.UNKNOWN);
        if (cursor.isEmpty()) {
            return new Page(List.of(report, notice), Optional.of("second"), true);
        }
        var quiz = new RawItem(new ItemKey(source, "03"), revision, RawItem.Kind.QUIZ,
                "完成章节自测", "复习本章的基本概念，完成课后自测。",
                observed, Optional.of(today.plusDays(2).atTime(18, 0).atZone(zone).toInstant()),
                RawItem.Progress.OPEN);
        return new Page(List.of(notice, quiz), Optional.empty(), false);
    }
}
