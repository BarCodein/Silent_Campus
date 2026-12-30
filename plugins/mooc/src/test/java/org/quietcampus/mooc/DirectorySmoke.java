package org.quietcampus.mooc;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.*;
import java.util.*;

import static org.quietcampus.api.CourseConnector.*;

public final class DirectorySmoke {
    private DirectorySmoke() {}

    public static void main(String[] args) {
        if (args.length == 0) {
            var query = selection(Path.of(".").toAbsolutePath().normalize(), Samples.CLOCK);
            var card = new MoocConnector.Card("合成近代物理", "第1期", false, "");
            var directory = new MoocConnector.Directory("合成账号", "mooc", List.of(card));
            try {
                var hit = directory.unique(query, false);
                query.checked(new Match(directory.account(), hit.name(), hit.group()));
                System.out.println("SYNTHETIC_OK");
            } catch (InputFailure failure) {
                throw new IllegalStateException(failure.reason().name());
            }
            return;
        }
        if (!Arrays.equals(args, new String[]{"--directory-only"})) throw new IllegalArgumentException();
        try {
            var profile = Path.of(System.getenv("LOCALAPPDATA"), "QuietCampus", "MOOC-P0", "Chrome");
            checkProfile(profile);
            var factory = MoocConnector.withDiagnostics((key, value) -> System.out.println(key + "=" + value));
            run(args, factory, profile, Clock.system(ZoneId.of("Asia/Shanghai")));
            System.out.println("MATCH_REQUIRES_LOCAL_CONFIRMATION");
        } catch (InputFailure failure) {
            System.out.println(failure.reason().name());
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            System.out.println("INTERRUPTED");
        } catch (NoSuchFileException missing) {
            System.out.println("LOGIN_REQUIRED");
        } catch (IOException | RuntimeException | LinkageError failure) {
            System.out.println("UNAVAILABLE");
        }
    }

    private static void checkProfile(Path profile) throws IOException, InputFailure {
        MoocConnector.require(profile.isAbsolute() && profile.equals(profile.normalize()));
        var current = profile.getRoot();
        for (var part : profile) {
            current = current.resolve(part);
            var attrs = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            MoocConnector.require(attrs.isDirectory() && !attrs.isSymbolicLink() && !attrs.isOther());
        }
        MoocConnector.require(profile.equals(profile.toRealPath()));
    }

    private static Selection selection(Path profile, Clock clock) {
        return new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                clock, Duration.ofSeconds(35));
    }

    static void run(String[] args, CourseConnector factory, Path profile, Clock clock)
            throws InputFailure, InterruptedException {
        if (!Arrays.equals(args, new String[]{"--directory-only"}) || !factory.id().equals("mooc")) {
            throw new IllegalArgumentException();
        }
        var query = selection(profile, clock);
        query.checked(factory.match(query));
    }
}
