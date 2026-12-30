import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import org.quietcampus.core.StudyQuiz;

import java.util.ConcurrentModificationException;
import java.util.List;

/**
 * Week-one radio mapping only. The caller must authorize the active attempt and use a fresh
 * extraction from that very page. No navigation, model call, form submission, reset or retry.
 */
final class MoocQuizForm {
    private static final String RADIOS = "li input[type=radio]:visible";
    private static final int TOTAL = 40;
    private static final int WIDTH = 4;

    private MoocQuizForm() {}

    static int fill(Page page, List<MoocFirstWeek.Item> items, List<String> answers) {
        return run(page, items, answers, true);
    }

    static int verify(Page page, List<MoocFirstWeek.Item> items, List<String> answers) {
        return run(page, items, answers, false);
    }

    private static int run(Page page, List<MoocFirstWeek.Item> items, List<String> answers, boolean apply) {
        try {
            var expected = List.copyOf(items);
            var values = List.copyOf(answers);
            long desired = plan(expected, values);
            String location = page.url();
            var controls = page.locator(RADIOS);
            if (!apply) {
                verifyState(page, location, controls, expected, desired);
                return Long.bitCount(desired);
            }

            // The complete answer set is checked before the first interaction. Every omitted
            // ordinal, including an image question, remains explicitly unchecked in this mask.
            long written = 0;
            verifyState(page, location, controls, expected, written);
            for (int i = 0; i < expected.size(); i++) {
                if (values.get(i).isEmpty()) continue;
                var item = expected.get(i);
                int option = values.get(i).charAt(0) - 'A';
                int index = item.ordinal() * WIDTH + option;
                verifyState(page, location, controls, expected, written);
                var handle = controls.nth(index).elementHandle(new Locator.ElementHandleOptions().setTimeout(3000));
                try {
                    // An element handle cannot silently retarget a replacement node during check().
                    same(Boolean.TRUE.equals(handle.evaluate(MATCH, List.of(index, item.question().prompt(),
                            item.question().options().get(option)))));
                    same(!Thread.currentThread().isInterrupted() && location.equals(page.url()));
                    handle.check(new ElementHandle.CheckOptions().setTimeout(3500));
                    same(handle.isChecked());
                } finally {
                    handle.dispose();
                }
                written |= 1L << index;
                verifyState(page, location, controls, expected, written);
            }
            same(written == desired);
            verifyState(page, location, controls, expected, desired);
            return Long.bitCount(written);
        } catch (NullPointerException invalid) {
            throw new IllegalArgumentException("Invalid quiz mapping");
        } catch (PlaywrightException unavailable) {
            // Do not expose selector diagnostics, page excerpts or application state in logs.
            throw new IllegalStateException("Quiz controls unavailable");
        }
    }

    private static long plan(List<MoocFirstWeek.Item> items, List<String> answers) {
        if (items.size() != answers.size() || items.size() > TOTAL / WIDTH) throw invalid();
        long result = 0;
        int last = -1;
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var answer = answers.get(i);
            if (item.ordinal() <= last || item.ordinal() >= TOTAL / WIDTH
                    || item.question().kind() != StudyQuiz.Kind.SINGLE || item.question().options().size() != WIDTH) {
                throw invalid();
            }
            last = item.ordinal();
            if (answer.isEmpty()) continue;
            if (answer.length() != 1 || answer.charAt(0) < 'A' || answer.charAt(0) > 'D') throw invalid();
            result |= 1L << (last * WIDTH + answer.charAt(0) - 'A');
        }
        return result;
    }

    private static void verifyState(Page page, String location, Locator controls,
                                    List<MoocFirstWeek.Item> expected, long mask) {
        same(!Thread.currentThread().isInterrupted() && location.equals(page.url()));
        same(expected.equals(MoocFirstWeek.extract(page, false, false)));
        var states = (List<?>) controls.evaluateAll("""
                nodes => nodes.map(input => input.isConnected && !input.disabled && input.type === 'radio'
                    && input.getAttribute('aria-disabled') !== 'true' ? input.checked : null)
                """);
        same(states.size() == TOTAL);
        for (int i = 0; i < TOTAL; i++) {
            same(Boolean.valueOf((mask & (1L << i)) != 0).equals(states.get(i)));
        }
        same(location.equals(page.url()));
    }

    private static final String MATCH = """
            (input, [index, prompt, option]) => {
              const visible = el => el.getClientRects().length && getComputedStyle(el).visibility === 'visible';
              const clean = el => el.innerText.replace(/[\\u200B-\\u200F\\u2060\\uFEFF]/gu,'').trim().replace(/\\s+/g,' ');
              const controls = [...document.querySelectorAll('li input[type=radio]')].filter(visible);
              if (controls.length !== 40 || controls[index] !== input || input.disabled || input.checked
                  || !input.isConnected || input.closest('[hidden],[inert],[aria-hidden=true],[aria-disabled=true]')) return false;
              const labels = [...input.closest('li').querySelectorAll('.f-richEditorText')].filter(visible);
              if (labels.length !== 1 || clean(labels[0]) !== option) return false;
              const titleSelector = '.j-title .j-richTxt,.j-title.j-richTxt';
              const titles = [...document.querySelectorAll(titleSelector)].filter(visible);
              const ordinal = Math.floor(index/4);
              if (titles.length !== 10) return false;
              const title = titles[ordinal];
              const stem = title.matches('.f-richEditorText') ? title : title.querySelector('.f-richEditorText') || title;
              if (clean(stem) !== prompt) return false;
              let group = title.parentElement;
              while (group && group !== document.body && !group.querySelector('li input[type=radio]')) group = group.parentElement;
              if (!group || group === document.body || group.querySelectorAll(titleSelector).length !== 1) return false;
              const radios = [...group.querySelectorAll('li input[type=radio]')];
              return radios.length === 4 && radios.every((r,i) => r === controls[4*ordinal+i] && !r.checked);
            }
            """;

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid quiz mapping");
    }

    private static void same(boolean value) {
        if (!value) throw new ConcurrentModificationException("Quiz or selection changed");
    }
}
