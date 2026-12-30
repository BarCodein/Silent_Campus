import com.microsoft.playwright.Page;
import org.quietcampus.core.StudyQuiz;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Only for the verified week-one page. Does not read selections, scores or platform IDs. */
final class MoocFirstWeek {
    private static String stage = "start";
    record Item(int ordinal, StudyQuiz.Question question) {
        @Override public String toString() { return "Item[local]"; }
    }

    private static void check(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Unverified week-one structure");
    }

    private static final String READ = """
            ({locked, one}) => {
              const titleSelector = '.j-title .j-richTxt,.j-title.j-richTxt';
              const seen = el => !!el && el.getClientRects().length > 0 && getComputedStyle(el).visibility==='visible';
              const titles = [...document.querySelectorAll(titleSelector)].filter(seen);
              const controls = [...document.querySelectorAll('li input[type=radio]')].filter(seen);
              const stats = {prompts:titles.length, controls:controls.length, groups:0, promptImages:0,
                choiceImages:0, picturedPrompts:0, picturedOptions:0, choiceText:0, plainOptions:0,
                plainGroups:0, richOptions:0, labels:0, superscript:0, richPrompts:0, missing:0,
                blankOrDuplicate:0, formatRejected:0, unsafeRejected:0, edgeBlanks:0, zeroSpaces:0,
                joiners:0, directional:0, softHyphens:0, eligible:0};
              const questions = [];
              const plain = el => seen(el) && !el.querySelector('a,button,textarea,input,script,style,select,img,svg,math,sub,sup,canvas,iframe,table,video,audio,[hidden],[aria-hidden],[contenteditable],.MathJax,.katex')
                  && [...el.querySelectorAll('*')].every(n=> /^(P|SPAN|STRONG|B|I|EM|U|BR|DIV|FONT)$/.test(n.tagName)
                      && getComputedStyle(n).visibility==='visible' && getComputedStyle(n).display!=='none');
              // Editors put word-break markers in the middle of otherwise visible text.
              // Only layout marks on this Chinese physics sheet. Bidi overrides remain invalid.
              // Always check the joined text again for duplicate options, metadata and links.
              const clean = el => el.innerText.replace(/[\\u200B-\\u200F\\u2060\\uFEFF]/gu,'').trim().replace(/\\s+/g,' ');
              const unsafe = /(?:https?[:：]|www\\.|mailto:|javascript:|file:|data:|@|<\\/?[a-z]|!\\[|(?:token|secret|password|userId|session|cookie|courseId|account|id)\\s*[:=]|学号|学校|账号|用户名|姓名|手机号|身份证|班级|得分|满分|成绩|正确答案|我的答案|你的答案|您的答案|参考答案|答案解析|解析[:：]|学生姓名|答题记录|已提交|教师评语|附件|见图|下图|如图|(?:\\d[ -]?){10}\\d)/iu;
              let scoped = [...document.querySelectorAll('h1,h2,h3,h4,.j-title')].some(n =>
                  seen(n) && /第[一1]周单元测[试验]/.test(n.innerText.replace(/\\s/g,'')));
              if (!scoped) scoped = /第[一1]周单元测[试验]/.test(document.body.innerText.replace(/\\s/g,''));
              if (!scoped || controls.length !== 40 || titles.length !== 10 || controls.some(el=>el.disabled!==locked))
                return {stats,questions};
              for (const [index,title] of titles.entries()) {
                let group = title.parentElement;
                while (group && group!==document.body && !group.querySelector('li input[type=radio]')) group=group.parentElement;
                if (!group || group === document.body || group.querySelectorAll(titleSelector).length !== 1) continue;
                const radios = [...group.querySelectorAll('li input[type=radio]')];
                if (radios.length!==4 || radios.some((r,i)=>r!==controls[4*index+i])) continue;
                stats.groups++;
                const prompt = title.matches('.f-richEditorText') ? title : title.querySelector('.f-richEditorText') || title;
                if (prompt.matches('.f-richEditorText')) stats.richPrompts++;
                const pics=prompt.querySelectorAll('img').length;
                stats.promptImages+=pics;
                if (pics) stats.picturedPrompts++;
                stats.superscript += prompt.querySelectorAll('sup,sub,math,svg').length;
                const options=[];
                for (const r of radios) {
                  const row=r.closest('li');
                  const imgs = row.querySelectorAll('img').length;
                  stats.choiceImages+=imgs;
                  if (imgs) stats.picturedOptions++;
                  if (row.querySelectorAll('label').length===1) stats.labels++;
                  const nodes=[...row.querySelectorAll('.f-richEditorText')].filter(seen);
                  if (nodes.length!==1) { stats.missing++; continue; }
                  stats.richOptions++;
                  if (nodes[0].innerText.trim()) stats.choiceText++;
                  if (plain(nodes[0]) && !imgs) { stats.plainOptions++; options.push(nodes[0]); }
                }
                if (!plain(prompt) || options.length!==4) continue;
                stats.plainGroups++;
                const fields = [prompt,...options];
                if (fields.some(el=>/^[\\s\\u200B\\uFEFF]*[\\u200B\\uFEFF]|[\\u200B\\uFEFF][\\s\\u200B\\uFEFF]*$/u.test(el.innerText))) stats.edgeBlanks++;
                const raw = fields.map(el=>el.innerText).join('');
                stats.zeroSpaces += (raw.match(/[\\u200B\\uFEFF]/gu)||[]).length;
                stats.joiners += (raw.match(/[\\u200C\\u200D\\u2060]/gu)||[]).length;
                stats.directional += (raw.match(/[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]/gu)||[]).length;
                stats.softHyphens += (raw.match(/[\\u00AD]/gu)||[]).length;
                const texts = fields.map(clean);
                if (texts.some(s=>!s || s.length>1200)
                    || new Set(texts.slice(1).map(s=>s.normalize("NFKC").replace(/\\s/g,''))).size!==4) {
                  stats.blankOrDuplicate++; continue;
                }
                if (texts.some(s=>/[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]/u.test(s))) { stats.formatRejected++; continue; }
                if (texts.some(s=>unsafe.test(s.normalize("NFKC")))) { stats.unsafeRejected++; continue; }
                stats.eligible++;
                if (!one || !questions.length) questions.push({ordinal:index,prompt:clean(prompt),options:options.map(clean)});
              }
              return {stats,questions};
            }
            """;

    static List<Item> extract(Page page, boolean locked, boolean firstOnly) {
        check(page.url().startsWith(MoocSession.HOME));
        return parse(page, locked, firstOnly);
    }

    static List<Item> synthetic(Page page, boolean locked, boolean firstOnly) {
        check(page.url().equals("about:blank"));
        return parse(page, locked, firstOnly);
    }

    private static List<Item> parse(Page page, boolean locked, boolean firstOnly) {
        page.waitForCondition(() -> page.locator("li input[type=radio]:visible").count() == 40,
                new Page.WaitForConditionOptions().setTimeout(12_000));
        var params = Map.of("locked", locked, "one", firstOnly);
        var first = (Map<?,?>) page.evaluate(READ, params);
        var stats = (Map<?,?>) first.get("stats");
        StringBuilder line = new StringBuilder("MOOC_REVIEW_CONTROLS");
        for (var field : stats.entrySet()) {
            check(field.getKey().toString().matches("[A-Za-z]+") && field.getValue() instanceof Integer);
            line.append(" ").append(field.getKey()).append("=").append(field.getValue());
        }
        if (!page.url().equals("about:blank")) System.out.println(line);
        stage = "repeat";
        check(first.equals(page.evaluate(READ, params)));
        check(stats.get("groups").equals(10) && stats.get("richPrompts").equals(10)
                && stats.get("richOptions").equals(40) && stats.get("labels").equals(40));
        var items = new ArrayList<Item>();
        for (var value : (List<?>) first.get("questions")) {
            var row = (Map<?,?>) value;
            stage = "ordinary";
            var question = new MoocReviewCopy.Question((String) row.get("prompt"),
                    ((List<?>) row.get("options")).stream().map(String.class::cast).toList(), false);
            stage = "quiz";
            items.add(new Item((int) row.get("ordinal"), new StudyQuiz.Question(
                    StudyQuiz.Kind.SINGLE, question.prompt(), question.options())));
        }
        return List.copyOf(items);
    }

    static List<Item> firstReviewItem() {
        return MoocQuizMetadata.withFirstWeekReview(page -> extract(page, true, true));
    }

    public static void main(String[] args) {
        try {
            check(args.length == 0);
            var items = firstReviewItem();
            stage = "one";
            check(items.size() == 1);
            var question = items.getFirst().question();
            stage = "mirror";
            MoocReviewCopy.verifyLocal(new MoocReviewCopy.Question(question.prompt(), question.options(), false));
            System.out.println("MOOC_REAL_REVIEW_COPY_OK selectedQuestions=1 realInteractions=0");
        } catch (Exception | AssertionError failure) {
            System.out.println("MOOC_REAL_REVIEW_STOP stage=" + stage + " type=" + failure.getClass().getSimpleName());
        }
    }
}
