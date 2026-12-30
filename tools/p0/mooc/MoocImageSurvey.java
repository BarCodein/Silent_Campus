import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

import javax.imageio.ImageIO;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** In-memory recognizer check. Do not forward image bytes or unattended OCR text. */
final class MoocImageSurvey {
    private static final Pattern MATH = Pattern.compile("[=+±×/√∫→πμλμαΔθℏ^]|[0-9][a-zA-Z]");
    private static final Pattern PRIVATE = Pattern.compile(
            "(?:姓名|学号|账号|老师|班级|手机|邮箱|身份证|学校|分数|得分|正确答案|编号|@|https?|www|\\d{11})");

    private static void require(boolean test) {
        if (!test) throw new IllegalStateException("Image review stopped");
    }

    private static String clean(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("[\\s\\p{Z}]+", "");
    }

    private static void structure(Page page) {
        var result = (Map<?,?>)page.evaluate("""
                () => {
                    const vis = n => n.getClientRects().length && getComputedStyle(n).visibility === 'visible';
                    const nodes = s => Array.from(document.querySelectorAll(s)).filter(vis);
                    const els = nodes('[contenteditable=true]');
                    const roots = els.filter(n=>!n.parentElement.closest('[contenteditable=true]'));
                    const leaf = els.filter(n=>!n.querySelector('[contenteditable=true]'));
                    const check = nodes('input[type=checkbox],[role=checkbox]');
                    const notice = check[0]?.closest('label')?.innerText || check[0]?.parentElement?.innerText || '';
                    const scope = check[0]?.parentElement?.parentElement?.innerText || '';
                    const all=document.body.innerText.replace(/\\s+/g,'');
                    return {items:nodes('.j-richTxt').length, editors:els.length,
                        root:roots.length, leaf:leaf.length, divs:els.filter(n=>n.tagName==='DIV').length,
                        paragraphs:els.filter(n=>n.tagName==='P').length, checks:check.length,
                        checked:check.some(n=>n.checked||n.getAttribute('aria-checked')==='true'),
                        integrityLabel:/诚信|独立完成|学术规范|承诺|保证|抄袭/.test(notice),
                        integrityBlock:/诚信|独立完成|学术规范|承诺|保证|抄袭/.test(scope),
                        personalClaim:/本人|独立|保证|承诺|原创/.test(scope), hasHandwriting:/手写|纸上|扫描件|纸质/.test(all),
                        consentRequired:/请.{0,8}(勾选|同意)|请.{0,8}承诺/.test(all),
                        honorStatement:/独立完成|本人承诺|本人保证|没有抄袭|未经许可|本人独立/.test(all),
                        noMachine:/人工智能|禁止.{0,6}AI|禁用.{0,6}AI/.test(all),
                        lastSaved:/最新一次|覆盖上一次|以最后一次|覆盖原有/.test(all),
                        beforeCutoff:/截止.{0,12}(前|之前).{0,15}(多次|反复|修改|再次)/.test(all),
                        selectionAvailable:els.filter(n=>n.isContentEditable&&n.tabIndex>=0).length,
                        blank:els.every(n=>!n.innerText.trim()&&!n.querySelector('img,object,math,table,video')),
                        editAfter:roots.filter(n=>[...document.querySelectorAll('.j-richTxt')].some(
                            q=>(q.compareDocumentPosition(n)&4)===4)).length};
                }
                """);
        var line = new StringBuilder("EDITOR");
        for (var field : result.entrySet()) {
            require(field.getValue() instanceof Number || field.getValue() instanceof Boolean);
            require(field.getKey().toString().matches("[a-zA-Z]+"));
            line.append(' ').append(field.getKey()).append('=').append(field.getValue());
        }
        System.out.println(line);
    }

    static List<byte[]> images(Page page) {
        require(page.url().startsWith(MoocSession.HOME));
        require(page.locator("body").innerText().replaceAll("\\s+", "").matches("(?s).*第[五5]周(?:单元)?作业.*"));
        require(page.locator("[role=dialog]:visible,dialog:visible,.m-dialog:visible").count() == 0);
        Locator nodes = page.locator(".j-richTxt:visible");
        require(nodes.count() == 3);
        var images = new ArrayList<byte[]>();
        var shot = new Locator.ScreenshotOptions().setTimeout(6000);
        for (int i = 0; i < 3; i++) {
            var block = nodes.nth(i);
            var image = block.locator("img:visible");
            require(image.count() == 1 && image.isVisible());
            require(Boolean.TRUE.equals(image.evaluate("e=>e.complete&&e.naturalWidth>0&&e.naturalHeight>0")));
            require(block.innerText().strip().length() <= 12);
            images.add(image.screenshot(shot));
        }
        return images;
    }

    static boolean inspect(Page page) {
        structure(page);
        List<byte[]> data = new ArrayList<>();
        try {
            data.addAll(images(page));
            for (int i = 0; i < 3; i++) data.add(LocalExerciseOcr.resize(data.get(i), 2));
            var readings = LocalExerciseOcr.recognize(data);
            for (int i = 0; i < 3; i++) {
                String first = clean(readings.get(i)), second = clean(readings.get(i+3));
                System.out.printf("WORK_OCR index=%d chars=%d scaledChars=%d chinese=%d stable=%b math=%b "
                        + "diagram=%b sensitive=%b%n", i+1, first.length(),second.length(),
                        first.codePoints().filter(c -> Character.UnicodeScript.of(c)==Character.UnicodeScript.HAN).count(),
                        first.equals(second)&&!first.isBlank(),MATH.matcher(first+second).find(),
                        (first+second).matches("(?s).*(如图|图中|图所示|见图|下图|附图).*"),PRIVATE.matcher(first+second).find());
            }
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException();
        } catch (Exception stopped) {
            throw new IllegalStateException("Could not read all questions");
        } finally {
            for (var bytes:data) Arrays.fill(bytes,(byte)0);
        }
    }

    public static void main(String[] args) {
        ImageIO.setUseCache(false);
        try {
            require(args.length == 0 && MoocQuizMetadata.withFifthWeekWork(MoocImageSurvey::inspect));
        } catch(Exception failed) {
            System.err.println("OCR_SURVEY_STOPPED type=" + failed.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
