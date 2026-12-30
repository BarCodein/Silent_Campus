package org.quietcampus.app;

import org.quietcampus.api.InputFailure;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.DwsDirectory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Manual direct-message check only. A display name on stdin never becomes a saved enrollment. */
final class DirectTestBinding {
    private DirectTestBinding() {}

    static DwsBinding read() throws Exception {
        var enrolled = PersonalVault.currentUser().load().orElseThrow().bindings().values().iterator().next();
        var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String target = input.readLine();
        if (target == null || target.isBlank() || target.length() > 256) throw new IllegalArgumentException();
        try (var directory = DwsDirectory.open(DwsLocation.executable())) {
            var matches = directory.loadDirectFor(enrolled).stream()
                    .filter(o -> o.kind() == DwsBinding.Kind.DIRECT && o.name().equals(target)).toList();
            System.out.println("PRIVATE_DIRECTORY matches=" + matches.size());
            if (matches.size() != 1) throw new IllegalStateException();
            var option = matches.getFirst();
            var binding = directory.resolve(List.of(option)).get(option.id());
            if (binding.kind() != DwsBinding.Kind.DIRECT
                    || !binding.organizationId().equals(enrolled.organizationId())
                    || !binding.userId().equals(enrolled.userId())) throw new IllegalStateException();
            return binding;
        }
    }

    public static void main(String[] args) {
        try {
            if (args.length != 1 || !args[0].equals("--directory-only")) throw new IllegalArgumentException();
            read();
            System.out.println("DIRECT_BINDING_OK");
        } catch (Exception problem) {
            for (var frame : problem.getStackTrace()) {
                if (frame.getClassName().startsWith("org.quietcampus.dingtalk.")) {
                    System.err.println(frame.getFileName() + " " + frame.getMethodName() + " " + frame.getLineNumber());
                }
            }
            System.err.println("DIRECT_BINDING_STOP " + (problem instanceof InputFailure failure
                    ? failure.reason() : problem.getClass().getSimpleName()));
            System.exit(2);
        }
    }
}
