package org.quietcampus.app.extensions;

import org.quietcampus.core.ActionJournal;

import javax.crypto.KeyGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;

/** 仅供人工指定刚由 examples/campus-extension/build.ps1 构建并审核过的样例。 */
public final class ExtensionDemoCheck {
    private ExtensionDemoCheck() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected one reviewed sample JAR");
        var sample = Path.of(args[0]);
        var selection = ExtensionDemo.inspect(sample);
        var directory = Files.createTempDirectory("示例 扩展");
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        var key = generator.generateKey();
        var clock = Clock.systemUTC();
        ExtensionDemo.Snapshot last;
        try (var host = ExtensionDemo.openConfirmed(selection, directory, key, clock)) {
            var first = host.sync();
            require(first.providers().size() == 3 && first.equals(host.sync()));
            for (var provider : first.providers()) {
                require(provider.items() == (provider.input() ? 1 : 0));
                if (!provider.output()) continue;
                var request = host.prepare(provider.id());
                require(request.target().equals("material-1") && request.action().equals("offline.archive"));
                var after = host.executeConfirmed(request);
                var result = after.providers().stream().filter(row -> provider.id().equals(row.id()))
                        .findFirst().orElseThrow();
                require(result.operationId().equals(Optional.of(request.operationId())));
                require(result.status().equals(Optional.of(ActionJournal.Status.CONFIRMED)));
                require(host.reconcile(provider.id()).equals(after));
            }
            last = host.snapshot();
        }
        try (var reopened = ExtensionDemo.openConfirmed(ExtensionDemo.inspect(sample), directory, key, clock)) {
            require(reopened.snapshot().equals(last));
            for (var row : last.providers()) {
                if (!row.output()) continue;
                try {
                    reopened.prepare(row.id());
                    throw new AssertionError("Duplicate allowed");
                } catch (IllegalStateException blocked) {
                    require(reopened.reconcile(row.id()).equals(last));
                }
            }
        }
        System.out.println("PASS ExtensionDemo | replay | 2 verified receipts | reopen | duplicate protection");
    }

    private static void require(boolean ok) {
        if (!ok) throw new AssertionError("Extension demo check failed");
    }
}
