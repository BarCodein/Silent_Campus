package org.quietcampus.mooc;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.WaitUntilState;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.regex.Pattern;

import static org.quietcampus.mooc.MoocConnector.require;

/** Only the enrolled, synchronized course's test list. Never follow the record's view link. */
public final class SpocReceipt {
    private SpocReceipt() {}
    private static final ZoneId CHINA = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu/MM/dd HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern SCORE = Pattern.compile("(\\d{1,5}(?:\\.\\d{1,2})?)分?(?:\\(最终\\))?");
    private static final Pattern QUIZ = Pattern.compile(
            "第([1-9][0-9]*|[一二三四五六七八九十][零一二三四五六七八九十百千万亿]*)(周?)[:·、._-]*单元(?:测试|测验)");

    public static boolean validAddress(String address) {
        return address != null && address.matches(
                "https://www\\.icourse163\\.org/spoc/learn/[a-zA-Z0-9_]+-[1-9][0-9]{0,23}\\?tid=[1-9][0-9]{0,23}#/learn/testlist");
    }

    public record Record(int used, int total, Instant minute, BigDecimal points, BigDecimal maximum) {
        public boolean confirms(int limit, Instant sent, Instant now) {
            return confirms(0, limit, sent, now);
        }
        public boolean confirms(int previous, int limit, Instant sent, Instant now) {
            return (previous == 0 || previous == 1 && limit == 2)
                    && used == previous + 1 && total == limit && sent != null && !sent.isAfter(now)
                    && minute != null && points != null && maximum != null
                    && !minute.isBefore(sent.truncatedTo(ChronoUnit.MINUTES))
                    && !minute.isAfter(now) && !minute.isAfter(sent.plusSeconds(120));
        }
        public String display() {
            if (used == 0) return "SPOC 有效提交 0/" + total;
            return "SPOC 第 " + used + " 次 · " + DATE.format(minute.atZone(CHINA)) + " · "
                    + points.toPlainString() + "/" + maximum.toPlainString() + " 分 · 有效提交 " + used + "/" + total;
        }
        @Override public String toString() { return "SpocReceipt[private]"; }
    }

    public static boolean supportsTitle(String title) {
        return title != null && quizTitle(title).matches();
    }

    private static java.util.regex.Matcher quizTitle(String title) {
        return QUIZ.matcher(java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFKC)
                .replaceAll("[\\s\\p{Z}]+", ""));
    }

    static Pattern heading(String title) throws InputFailure {
        require(title != null);
        var m = quizTitle(title);
        require(m.matches());
        String n = m.group(1);
        int index = "零一二三四五六七八九".indexOf(n);
        if (n.matches("[1-9]")) index = Integer.parseInt(n);
        String week = index > 0 && n.length() == 1
                ? "[" + index + "零一二三四五六七八九".charAt(index) + (char)('０' + index) + "]" : n;
        if (n.length() > 1 && n.matches("[0-9]+")) {
            var digits = new StringBuilder();
            for (char c : n.toCharArray()) digits.append('[').append(c).append((char)('０' + c - '0')).append(']');
            week = digits.toString();
        }
        return Pattern.compile("^\\s*第\\s*" + week + "\\s*" + m.group(2) + "[\\s:：·、._-]*单元\\s*(?:测验|测试)\\s*$");
    }

    static Record read(BrowserContext context, String url, String account, String term, RawItem item,
            java.util.function.BiConsumer<String,Integer> diagnostics) throws InputFailure {
        require(validAddress(url));
        var page = context.newPage();
        try {
            diagnostics.accept("SPOC_LIST", 1);
            page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            var title = page.locator("h4:visible").filter(new Locator.FilterOptions().setHasText(heading(item.title())));
            page.waitForCondition(() -> !url.equals(page.url()) || title.count() > 0,
                    new Page.WaitForConditionOptions().setTimeout(10000));
            diagnostics.accept("SPOC_OWNER", 1);
            verify(page, url, account, term, title);
            diagnostics.accept("SPOC_DETAIL", 1);
            String due = DATE.format(item.dueAt().orElseThrow().atZone(CHINA));
            var fields = extract(title, due);
            if (fields == null) {
                require(Boolean.TRUE.equals(title.evaluate("""
                        h => !h.closest('a,form,button,[role=button][data-action]') &&
                            !h.querySelector('button,a,input,[role=button]')""")));
                title.click(new Locator.ClickOptions().setTimeout(3000));
                page.waitForCondition(() -> extract(title, due) != null,
                        new Page.WaitForConditionOptions().setTimeout(12000));
                fields = extract(title, due);
            }
            if (fields != null && fields.isEmpty()) {
                page.waitForCondition(() -> {
                    var next = extract(title, due);
                    return next != null && !next.isEmpty();
                }, new Page.WaitForConditionOptions().setTimeout(5000));
                fields = extract(title, due);
            }
            diagnostics.accept("SPOC_RECORD", 1);
            var first = parse(fields);
            verify(page, url, account, term, title);
            require(first.equals(parse(extract(title, due))));
            diagnostics.accept("SPOC_RECHECK", 1);
            return first;
        } finally {
            page.close();
        }
    }

    private static void verify(Page page, String url, String account, String term, Locator title) throws InputFailure {
        require(url.equals(page.url()) && title.count() == 1 && MoocIdentity.ownerMarker(page, account) == 1
                && Boolean.TRUE.equals(page.evaluate("""
                    term => String(window.moocTermDto?.id) === term
                        && ![...document.querySelectorAll('dialog[open],[role=dialog]')].some(e=>
                            e.getClientRects().length && e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true}))
                    """, term)));
    }

    // Return only the counts, labeled total and four cells from the same visible attempt row.
    private static List<?> extract(Locator title, String due) {
        return (List<?>) title.evaluate("""
            (h,due) => {
              const text=e=>e.innerText.normalize('NFKC').trim().replace(/-/g,'/').replace(/\\s+/g,' ');
              const visible=e=>e.getClientRects().length && !e.closest('[hidden],[aria-hidden=true]') &&
                  e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true});
              let r=h.parentElement;
              for(let i=0;i<9 && r && r!==document.body;i++,r=r.parentElement){
                if(r.querySelectorAll('h4').length!==1)break;
                const t=text(r);
                if(!t.includes('有效提交次数'))continue;
                const dates=[...t.matchAll(/截止时间\\s*:?\\s*(20\\d\\d\\/\\d\\d\\/\\d\\d \\d\\d:\\d\\d)(?![:\\d])/g)];
                const count=[...t.matchAll(/有效提交次数\\s*:?\\s*(\\d+)\\s*\\/\\s*(\\d+)/g)];
                if(!dates.length||dates.some(m=>m[1]!==due)||count.length!==1)return [];
                const scores=[...t.matchAll(/有效分数\\s*:?\\s*(\\d+(?:\\.\\d+)?)\\s*\\/\\s*(\\d+(?:\\.\\d+)?)(?![.\\d])/g)];
                const cells=[...r.querySelectorAll('tr,div,li,p,section')].filter(visible)
                    .map(e=>[...e.children].filter(visible).map(text).filter(Boolean)).filter(a=>a.length===4);
                const headers=cells.filter(a=>a.join('|')==='次数|测试时间|得分|操作');
                const rows=cells.filter(a=>/^\\d+$/.test(a[0]) && a[3]==='查看');
                const [used,total]=count[0].slice(1);
                if(used==='0')return rows.length || scores.some(s=>Number(s[1])!==0) ||
                    /20\\d\\d\\/\\d\\d\\/\\d\\d \\d\\d:\\d\\d\\s+\\d+\\.\\d+\\s*(?:\\(最终\\))?\\s*查看/.test(t)
                    ? [] : [used,total];
                if(headers.length!==1||rows.length!==Number(used)||scores.length!==1)return [];
                return [used,total,...scores[0].slice(1),...rows.flatMap(a=>a.slice(0,3))];
              }
              return null;
            }
            """, due);
    }

    static Record parse(List<?> data) throws InputFailure {
        require(data != null && data.size() >= 2);
        try {
            int used = Integer.parseInt((String)data.get(0)), total = Integer.parseInt((String)data.get(1));
            require(total > 0 && total <= 10000);
            if (used == 0 && data.size() == 2) return new Record(0, total, null, null, null);
            require(used >= 1 && used <= total && data.size() == 4 + 3 * used);
            var maximum = new BigDecimal((String)data.get(3));
            require(maximum.signum() > 0);
            var attempts = new Record[used];
            var best = BigDecimal.ZERO;
            for (int i = 4; i < data.size(); i += 3) {
                int number = Integer.parseInt((String)data.get(i));
                require(number > 0 && number <= used && attempts[number - 1] == null);
                var minute = LocalDateTime.parse((String)data.get(i + 1), DATE).atZone(CHINA).toInstant();
                var score = SCORE.matcher(((String)data.get(i + 2)).replaceAll("\\s+", ""));
                require(score.matches());
                var points = new BigDecimal(score.group(1));
                require(points.compareTo(maximum) <= 0);
                attempts[number - 1] = new Record(number, total, minute, points, maximum);
                best = best.max(points);
            }
            for (int i = 1; i < used; i++)
                require(!attempts[i].minute().isBefore(attempts[i - 1].minute()));
            require(best.compareTo(new BigDecimal((String)data.get(2))) == 0);
            return attempts[used - 1];
        } catch (RuntimeException bad) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }
}
