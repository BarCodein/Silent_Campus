package org.quietcampus.app;

import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

/** Receives the locally verified identifiers via a pipe, never credentials or command-line targets. */
public final class PersonalSetup {
    private PersonalSetup() {}

    public static void main(String[] args) {
        if (args.length != 0 || System.console() != null) {
            throw new IllegalArgumentException("Run the local DingTalk connection assistant.");
        }
        try (var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            var vault = PersonalVault.currentUser();
            var targets = readBindings(in);
            vault.enroll(Clock.systemUTC().instant(), targets);
            var loaded = vault.load().orElseThrow();
            if (!loaded.bindings().equals(targets)) throw new IOException("Profile verification failed");
            try (var db = PrivateWorkspace.openExisting(vault.dataFile(), loaded.key())) {
                for (var source : targets.keySet()) db.inbox().state(source);
            }
            System.out.println("PERSONAL_ENROLLED sources=" + targets.size());
        } catch (Exception error) {
            System.err.println("Enrollment stopped (" + error.getClass().getSimpleName()
                    + "). Existing profiles are not replaced.");
            System.exit(2);
        }
    }

    static Map<SourceKey, DwsBinding> readBindings(BufferedReader input) throws IOException {
        String org = line(input);
        String account = line(input);
        Map<SourceKey, DwsBinding> targets = new LinkedHashMap<>();
        String alias;
        while ((alias = input.readLine()) != null) {
            if (targets.size() == 64 || !alias.matches("[a-z][a-z0-9-]{0,42}")) {
                throw new IOException("Invalid source alias");
            }
            var source = new SourceKey(DingTalkInput.ID, "school", alias);
            var kind = DwsBinding.Kind.valueOf(line(input));
            var binding = new DwsBinding(org, account, kind, line(input), line(input));
            if (targets.put(source, binding) != null) throw new IOException("Duplicate alias");
        }
        if (targets.isEmpty()) throw new IOException("No selected sources");
        return Map.copyOf(targets);
    }

    private static String line(BufferedReader input) throws IOException {
        String text = input.readLine();
        if (text == null || text.isBlank() || text.length() > 1024) throw new IOException("Invalid enrollment");
        return text;
    }
}
