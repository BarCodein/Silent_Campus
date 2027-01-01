package org.quietcampus.mooc;

import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import org.quietcampus.api.InputFailure;
import org.quietcampus.mooc.MoocReview.Part;
import org.quietcampus.mooc.MoocReview.Question;

import java.util.List;

import static org.quietcampus.mooc.MoocConnector.require;

/** Coordinates pure preparation, the offline browser session and output checks. */
final class MoocQuestionLayout {
    private MoocQuestionLayout() {}

    static String document(List<Question> questions) throws InputFailure {
        return MoocLayoutDocument.prepare(questions).html();
    }

    static List<Part> render(Playwright driver, List<Question> questions)
            throws InputFailure, InterruptedException {
        return renderWithLaunchOptions(driver, questions, new BrowserType.LaunchOptions().setChannel("chrome")
                .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync")));
    }

    /** Offline tests may point the same offline layout at their isolated Chrome executable. */
    static List<Part> renderWithLaunchOptions(Playwright driver, List<Question> questions,
                                               BrowserType.LaunchOptions launch)
            throws InputFailure, InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        require(driver != null && launch != null);
        var prepared = MoocLayoutDocument.prepare(questions);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        return MoocLayoutRenderer.render(driver, prepared, launch);
    }
}
