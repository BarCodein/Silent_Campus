import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.JSHandle;
import com.microsoft.playwright.Page;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Three text answers on an already authorized, independently verified fifth-week work page.
 * No navigation, login, submission, confirmation, retries, file access or model calls.
 */
final class MoocWorkEditor implements AutoCloseable {
    private static final Set<Page> ATTEMPTED = Collections.newSetFromMap(new WeakHashMap<>());
    // Keep page identity, image sources, and actual node references inside the browser.
    // This function only observes the page. The sole write operation is Playwright fill().
    private static final String INSPECT = """
            () => {
              if (location.href !== 'about:blank' && location.origin !== 'https://www.icourse163.org') return null;
              const visible = el => el.isConnected && el.getClientRects().length > 0
                  && getComputedStyle(el).visibility === 'visible' && !el.closest('[hidden],[aria-hidden=true],[inert]');
              const shown = selector => [...document.querySelectorAll(selector)].filter(visible);
              const exposed = el => {
                const box = el.getBoundingClientRect();
                if (!visible(el) || box.width <= 0 || box.height <= 0 || box.right <= 0
                    || box.left >= document.documentElement.clientWidth || box.bottom + scrollY <= 0) return false;
                for (let node=el; node; node=node.parentElement) {
                  if (getComputedStyle(node).opacity === '0') return false;
                }
                return true;
              };
              const allowed = el => visible(el) && el.isContentEditable
                  && !el.closest('[aria-disabled=true],[aria-readonly=true],[readonly],[disabled],[contenteditable=false]')
                  && getComputedStyle(el).pointerEvents !== 'none' && exposed(el);
              const pasteBuffer = el => {
                const rect = el.getBoundingClientRect();
                return el.tagName === 'DIV' && /paste|clip|copy/i.test(el.className+' '+el.parentElement.className)
                    && getComputedStyle(el).position === 'absolute' && (rect.x < 0 || rect.y < 0)
                    && rect.width === 0 && rect.height === 1 && !el.textContent.trim()
                    && !el.querySelector(':not(br)');
              };
              const inspect = () => {
                const text = document.body.innerText.replace(/\\s+/g,'');
                const titles = text.match(/第[一二三四五六七八九十百0-9]+周(?:单元)?作业/g) || [];
                if (!titles.length || titles.some(t => !/^第[五5]周(?:单元)?作业$/.test(t))
                    || /进入即|已提交|提交成功|已交卷|已保存|保存于|登录已失效|请重新登录|自动.{0,6}(保存|交卷|提交)|(?:定时|实时)保存|限时|倒计时|剩余时间/.test(text)
                    || shown('dialog,[role=dialog],[role=alertdialog],[aria-modal=true],.m-dialog,.modal,textarea,iframe').length
                    || [...document.querySelectorAll('input[type=file]')].some(i => i.files.length)) return null;
                const prompts = shown('.j-richTxt');
                const all = shown('[contenteditable=true]');
                const buffers = all.filter(pasteBuffer);
                const editable = all.filter(el => !buffers.includes(el));
                if (prompts.length !== 3 || editable.some(el => !allowed(el))
                    || shown('[contenteditable]').some(el => el.isContentEditable && !all.includes(el))
                    || (location.href !== 'about:blank' && buffers.length !== 3)
                    || (buffers.length && (buffers.length !== 3 || editable.length !== 3))) return null;
                const roots = editable.filter(el => !editable.some(other => other !== el && other.contains(el)));
                if (roots.length !== 3) return null;
                const rows = [];
                for (const prompt of prompts) {
                  const pictures = [...prompt.querySelectorAll('img')].filter(visible);
                  const pic = pictures[0];
                  if (pictures.length !== 1 || !exposed(pic) || !pic.complete || !pic.naturalWidth
                      || (pic.naturalWidth <= 250 && pic.naturalHeight <= 100)) return null;
                  let block = prompt.parentElement;
                  while (block && !roots.some(el => block.contains(el))) block = block.parentElement;
                  if (!block || block === document.body || prompts.filter(el => block.contains(el)).length !== 1) return null;
                  const group = roots.filter(el => block.contains(el));
                  if (group.length !== 1 || group[0] !== roots[rows.length] || prompt.contains(group[0])
                      || !(prompt.compareDocumentPosition(group[0]) & Node.DOCUMENT_POSITION_FOLLOWING)) return null;
                  const root = group[0];
                  let buffer = null;
                  if (buffers.length) {
                    const inBlock = buffers.filter(el => block.contains(el));
                    const rect = root.getBoundingClientRect();
                    if (inBlock.length !== 1 || root.tagName !== 'DIV' || !/edit/i.test(root.className)
                        || root.parentElement !== inBlock[0].parentElement || getComputedStyle(root).position === 'absolute'
                        || rect.width < 250 || rect.height < 100
                        || !(root.compareDocumentPosition(inBlock[0]) & Node.DOCUMENT_POSITION_FOLLOWING)) return null;
                    buffer = inBlock[0];
                  }
                  const members = editable.filter(el => root.contains(el));
                  if (members.length > 2 || root.querySelector('img,svg,canvas,math,video,audio,object,iframe,a,table,button,input,textarea,[contenteditable=false]')) return null;
                  const leaf = members.at(-1);
                  if (leaf !== root && root.textContent.trim() !== leaf.textContent.trim()) return null;
                  const identity = [block,prompt,pic,root,leaf].map(el =>
                      ['id','data-id','data-question-id','data-item-id','name','aria-label'].map(k=>el.getAttribute(k)));
                  rows.push({block,prompt,pic,source:pic.currentSrc,statement:prompt.innerText,root,leaf,
                      buffer,bufferValue:buffer?.innerHTML,identity:JSON.stringify(identity)});
                }
                if (new Set(rows.map(row => row.source)).size !== 3) return null;
                const boxes = [...document.querySelectorAll('input[type=checkbox],[role=checkbox]')];
                const states = boxes.map(el => [el.checked,el.indeterminate,el.getAttribute('aria-checked')].join('|'));
                return {rows,boxes,states,titles};
              };
              const first = inspect(), url = location.href, body = document.body;
              if (!first) return null;
              const same = (a,b) => a.length === b.length && a.every((value,i) => value === b[i]);
              const plain = s => s.replace(/\\r\\n?/g,'\\n').replace(/\\u00a0/g,' ');
              const matches = (field,value) => {
                if (plain(field.textContent).replaceAll('\\n','') !== plain(value).replaceAll('\\n','')) return false;
                // Chrome renders two line breaks between adjacent paragraphs for one typed newline.
                const lines = [...field.childNodes];
                if (lines.length > 1 && lines.every(p => p.nodeName === 'P' && visible(p)
                    && (p.childElementCount === 0 || (p.innerHTML === '<br>' && !p.textContent)))) {
                  return plain(lines.map(p => p.textContent).join('\\n')) === plain(value);
                }
                return plain(field.innerText) === plain(value);
              };
              return {
                fields: first.rows.map(row => row.leaf),
                verify: expected => {
                  if (document.body !== body || location.href !== url) return false;
                  const current = inspect();
                  if (!current || !same(first.boxes,current.boxes) || !same(first.states,current.states)
                      || !same(first.titles,current.titles)) return false;
                  return first.rows.every((row,i) => {
                    const after = current.rows[i];
                    if (!Object.keys(row).every(key => row[key] === after[key])) return false;
                    const field = row.leaf;
                    if (i >= expected.length || expected[i] === '') return !field.textContent.trim() && !field.innerText.trim();
                    return matches(field,expected[i]);
                  });
                }
              };
            }
            """;

    private final Page page;
    private final List<Page> tabs;
    private final JSHandle state;
    private int confirmed;
    private boolean completed;
    private boolean closed;

    private MoocWorkEditor(Page page, JSHandle state) {
        this.page = page;
        this.tabs = List.copyOf(page.context().pages());
        this.state = state;
    }

    static void requirePrivateDriver() {
        String debug = System.getenv("DEBUG");
        String inspector = System.getenv("PWDEBUG");
        if ((debug != null && (debug.contains("pw:") || debug.contains("*")))
                || (inspector != null && !inspector.isBlank() && !inspector.equals("0"))) {
            throw stopped(0);
        }
    }

    static MoocWorkEditor prepare(Page page) {
        JSHandle handle = null;
        try {
            requirePrivateDriver();
            if (Thread.currentThread().isInterrupted() || page.video() != null) throw stopped(0);
            String initial = page.url();
            if (!initial.equals("about:blank")) {
                URI address = URI.create(initial);
                if (!"https".equals(address.getScheme()) || !"www.icourse163.org".equals(address.getRawAuthority())) {
                    throw stopped(0);
                }
            }
            handle = page.evaluateHandle(INSPECT);
            if (!initial.equals(page.url())) throw stopped(0);
            var editor = new MoocWorkEditor(page, handle);
            editor.check(List.of());
            return editor;
        } catch (RuntimeException unverified) {
            release(handle);
            throw stopped(0);
        }
    }

    static void fill(Page verified, List<String> answers) {
        try (var editor = prepare(verified)) {
            editor.fill(answers);
        }
    }

    private void check(List<String> expected) {
        if (closed || Thread.currentThread().isInterrupted() || page.isClosed()
                || !tabs.equals(page.context().pages())
                || !Boolean.TRUE.equals(state.evaluate("(s,values) => !!s && s.verify(values)", expected))) {
            throw stopped(confirmed);
        }
    }

    void fill(List<String> answers) {
        try {
            var values = List.copyOf(answers);
            if (values.size() != 3 || values.stream().allMatch(String::isEmpty)
                    || values.stream().filter(s -> !s.isEmpty()).anyMatch(s -> s.codePoints().allMatch(
                    c -> Character.isSpaceChar(c) || Character.isWhitespace(c) || Character.getType(c) == Character.FORMAT)
                    || !StandardCharsets.UTF_8.newEncoder().canEncode(s)
                    || s.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'))) {
                throw stopped(confirmed);
            }
            check(List.of());
            synchronized (ATTEMPTED) {
                if (!ATTEMPTED.add(page)) throw stopped(confirmed);
            }
            for (int i = 0; i < values.size(); i++) {
                if (values.get(i).isEmpty()) continue;
                JSHandle node = state.evaluateHandle("(s,i) => s.fields[i]", i);
                try {
                    ElementHandle field = node.asElement();
                    if (field == null || !field.isVisible() || !field.isEnabled() || !field.isEditable()) {
                        throw stopped(confirmed);
                    }
                    check(values.subList(0, i));
                    field.focus();
                    check(values.subList(0, i));
                    field.fill(values.get(i), new ElementHandle.FillOptions().setTimeout(4000));
                    check(values.subList(0, i + 1));
                    page.waitForTimeout(150);
                    check(values.subList(0, i + 1));
                    confirmed++;
                } finally {
                    release(node);
                }
            }
            page.waitForTimeout(600);
            check(values);
            completed = true;
        } catch (RuntimeException failure) {
            // Do not expose Playwright call logs, the page address or input strings.
            throw stopped(confirmed);
        }
    }

    void verify(List<String> answers) {
        try {
            if (!completed || answers.size() != 3 || answers.stream().filter(s -> !s.isEmpty()).count() != confirmed) {
                throw stopped(confirmed);
            }
            check(List.copyOf(answers));
        } catch (RuntimeException failure) {
            throw stopped(confirmed);
        }
    }

    private static IllegalStateException stopped(int confirmed) {
        return new IllegalStateException("Work editor stopped, confirmed=" + confirmed);
    }

    private static void release(JSHandle handle) {
        try {
            if (handle != null) handle.dispose();
        } catch (RuntimeException detached) {
            // A closed page has already disposed its handles.
        }
    }

    @Override public void close() {
        if (!closed) release(state);
        closed = true;
    }
}
