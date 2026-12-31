package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.mooc.MoocRehearsal.Field;
import org.quietcampus.mooc.MoocRehearsal.State;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;

/** Only generated static controls. No external document, script, form or submit handler. */
final class OfflineForm implements MoocRehearsal.Copy, AutoCloseable {
    private final BrowserContext context;
    private final Page page;
    private final QuizInput.Sheet fresh;
    private final Map<Field, Locator> controls = new LinkedHashMap<>();
    private final String structure;
    private int requests;
    int scans;
    int writes;

    OfflineForm(Browser browser, QuizInput.Sheet fresh) {
        this.fresh = fresh;
        context = browser.newContext(new Browser.NewContextOptions().setOffline(true).setJavaScriptEnabled(false)
                .setAcceptDownloads(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK));
        context.onRequest(request -> requests++);
        context.route("**/*", route -> route.abort());
        page = context.newPage();
        page.setDefaultTimeout(3000);
        var html = new StringBuilder("""
                <!doctype html><meta http-equiv="Content-Security-Policy"
                content="default-src 'none'; style-src 'unsafe-inline'; form-action 'none'; base-uri 'none'">
                <style>.paste {position:absolute;left:-9999px;width:0;height:1px}
                .editor {width:500px;height:80px;border:1px solid}</style>
                <body><input id="pledge" type="checkbox" checked>
                """);
        int group = 0;
        for (var q : fresh.questions()) {
            html.append("<section data-id='").append(escape(q.id())).append("'><p>")
                    .append(escape(q.prompt())).append("</p>");
            for (var option : q.choices()) {
                html.append("<label><input type='").append(q.kind() == QuizInput.Kind.MULTIPLE ? "checkbox" : "radio")
                        .append("' name='g").append(group).append("' data-id='").append(escape(option.id()))
                        .append("'>").append(escape(option.text())).append("</label>");
            }
            if (q.kind() == QuizInput.Kind.FILL) html.append("<input type='text'>");
            if (q.kind() == QuizInput.Kind.OPEN) {
                html.append("<div contenteditable='true' class='paste'></div>")
                        .append("<div contenteditable='true' class='editor'></div>");
            }
            html.append("</section>");
            group++;
        }
        page.setContent(html.toString());
        for (var q : fresh.questions()) {
            var section = page.locator("section").all().stream()
                    .filter(s -> q.id().equals(s.getAttribute("data-id"))).findFirst().orElseThrow();
            if (q.choices().isEmpty()) {
                controls.put(new Field(q.id(), ""), section.locator("input[type=text], .editor"));
            } else {
                for (var node : section.locator("input").all()) {
                    controls.put(new Field(q.id(), node.getAttribute("data-id")), node);
                }
            }
        }
        structure = structure();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;");
    }

    // Driver inspection only. Strip literal answer text from the clone, never the active page.
    private String structure() {
        return (String) page.evaluate("""
                () => {
                    const clone = document.documentElement.cloneNode(true);
                    clone.querySelectorAll('.editor').forEach(e => e.replaceChildren());
                    return clone.outerHTML;
                }
                """);
    }

    @Override public State scan() throws InputFailure {
        scans++;
        if (!"about:blank".equals(page.url()) || context.pages().size() != 1 || requests != 0
                || !structure.equals(structure()) || !page.locator("#pledge").isChecked()) {
            throw new InputFailure(INVALID_DATA);
        }
        var values = new LinkedHashMap<Field, String>();
        for (var entry : controls.entrySet()) {
            var node = entry.getValue();
            if (!node.isVisible() || !node.isEnabled()) throw new InputFailure(INVALID_DATA);
            String value;
            if (!entry.getKey().option().isEmpty()) {
                value = node.isChecked() ? "1" : "";
            } else {
                if (!node.isEditable()) throw new InputFailure(INVALID_DATA);
                value = node.getAttribute("contenteditable") == null ? node.inputValue() : node.innerText();
            }
            values.put(entry.getKey(), value);
        }
        return new State(fresh, values);
    }

    @Override public void change(Field field, String value) {
        writes++;
        var node = controls.get(field);
        if (field.option().isEmpty()) node.fill(value);
        else node.check();
    }

    List<String> editors() { return page.locator(".editor").allTextContents(); }
    List<String> buffers() { return page.locator(".paste").allTextContents(); }
    int selected() { return page.locator("section input:checked").count(); }
    void seedAnswer() { page.locator("section input").first().check(); }
    void hideEditor() { page.locator(".editor").first().evaluate("e => e.hidden = true"); }

    // The copy has no submit/save controls and no executable page code. Watch
    // the driver boundary too so an accidental action cannot pass unnoticed.
    void observeActions() {
        page.evaluate("""
                () => {
                    window.observed = {save:0, submit:0};
                    document.addEventListener('submit', e => {e.preventDefault(); observed.submit++}, true);
                    document.addEventListener('click', e => {
                        if (e.target.closest('[data-action=save]')) observed.save++;
                        if (e.target.closest('[type=submit],[data-action=submit]')) observed.submit++;
                    }, true);
                }
                """);
    }

    record Effects(int requests, int saves, int submits) {}

    Effects effects() {
        var counts = (List<?>) page.evaluate("[window.observed.save,window.observed.submit]");
        return new Effects(requests, ((Number) counts.getFirst()).intValue(), ((Number) counts.getLast()).intValue());
    }

    void revisePrompt() { page.locator("section p").first().evaluate("p => p.textContent += '（改版）'"); }
    void reorderOptions() { page.locator("section").first().evaluate("s => s.append(s.querySelector('label'))"); }

    @Override public void close() {
        try {
            assertEquals(0, page.locator("form, button, input[type=submit], script, a").count());
            assertEquals(0, requests);
            assertEquals("about:blank", page.url());
            assertEquals(true, page.locator("#pledge").isChecked());
        } finally {
            context.close();
        }
    }
}
