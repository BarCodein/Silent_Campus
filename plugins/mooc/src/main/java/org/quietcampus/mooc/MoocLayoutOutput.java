package org.quietcampus.mooc;

import com.microsoft.playwright.Page;
import org.quietcampus.api.InputFailure;
import org.quietcampus.mooc.MoocLayoutDocument.Prepared;
import org.quietcampus.mooc.MoocReview.Part;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.quietcampus.mooc.MoocConnector.require;

/** Browser-side layout invariants and PNG output checks, separate from page lifecycle. */
final class MoocLayoutOutput {
    private MoocLayoutOutput() {}

    private static final double MAX_SECTION_HEIGHT_CSS = 12_000;
    private static final int MAX_TOTAL_BYTES = 35 * 1024 * 1024;

    private static final String CHECK_LAYOUT = """
            async data => {
                await document.fonts.ready;
                await Promise.all([...document.images].map(img => img.decode()));
                const sections = [...document.querySelectorAll('section')];
                if (document.images.length !== data.count || sections.length !== data.rows) return false;
                if (document.querySelector('input,button,select,textarea,form,script,iframe,object,embed')) return false;
                return sections.every((section, i) => {
                    const sectionBox = section.getBoundingClientRect();
                    const labels = [...section.querySelectorAll('li .label')];
                    const number = section.querySelector('.qno');
                    const kind = section.querySelector('.kind');
                    return sectionBox.width > 0 && sectionBox.height > 0 && sectionBox.height <= data.maxHeight &&
                        section.scrollWidth <= section.clientWidth + 1 &&
                        section.querySelector('.prompt') !== null &&
                        number !== null && number.textContent === 'Q' + (i + 1) + '.' &&
                        kind !== null && kind.textContent === data.kinds[i] &&
                        labels.length === data.choices[i] &&
                        labels.every((label, j) => label.textContent === String.fromCharCode(65 + j) + '.') &&
                        [...section.querySelectorAll('img')].every(img => {
                            const imageBox = img.getBoundingClientRect();
                            return img.naturalWidth > 0 && img.naturalHeight > 0 &&
                                imageBox.width > 0 && imageBox.height > 0 &&
                                imageBox.left >= sectionBox.left && imageBox.top >= sectionBox.top &&
                                imageBox.right <= sectionBox.right + 1 &&
                                imageBox.bottom <= sectionBox.bottom + 1;
                        });
                });
            }
            """;

    static void verify(Page page, Prepared prepared) throws InputFailure {
        require(page != null && prepared != null);
        require(Boolean.TRUE.equals(page.evaluate(CHECK_LAYOUT, Map.of(
                "count", prepared.images(), "rows", prepared.choices().size(),
                "kinds", prepared.kinds(), "choices", prepared.choices(),
                "maxHeight", MAX_SECTION_HEIGHT_CSS))));
    }

    static List<Part> capture(Page page, Prepared prepared) throws InputFailure, InterruptedException {
        require(page != null && prepared != null);
        var result = new ArrayList<Part>(prepared.choices().size());
        int bytes = 0;
        for (int i = 0; i < prepared.choices().size(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            byte[] png = page.locator("section").nth(i).screenshot();
            require(png != null && png.length > 0);
            bytes += png.length;
            require(bytes <= MAX_TOTAL_BYTES);
            result.add(new Part("", png));
        }
        return List.copyOf(result);
    }
}
