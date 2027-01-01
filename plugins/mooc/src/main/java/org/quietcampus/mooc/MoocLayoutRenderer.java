package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.quietcampus.api.InputFailure;
import org.quietcampus.mooc.MoocLayoutDocument.Prepared;
import org.quietcampus.mooc.MoocReview.Part;

import java.util.List;

import static org.quietcampus.mooc.MoocConnector.require;

/** Owns only the disposable offline browser session; preparation and checks stay separate. */
final class MoocLayoutRenderer {
    private MoocLayoutRenderer() {}

    static List<Part> render(Playwright driver, Prepared prepared, BrowserType.LaunchOptions launch)
            throws InputFailure, InterruptedException {
        require(driver != null && prepared != null && launch != null);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        try (var browser = driver.chromium().launch(launch);
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                     .setViewportSize(1100, 1700).setDeviceScaleFactor(1.25))) {
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            page.setDefaultTimeout(4500);
            page.setContent(prepared.html());
            MoocLayoutOutput.verify(page, prepared);
            return MoocLayoutOutput.capture(page, prepared);
        }
    }
}
