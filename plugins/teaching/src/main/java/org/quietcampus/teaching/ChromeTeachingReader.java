package org.quietcampus.teaching;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.quietcampus.api.InputFailure;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.quietcampus.teaching.TeachingDiagnostics.Outcome;
import static org.quietcampus.teaching.TeachingDiagnostics.Stage;
import static org.quietcampus.teaching.TeachingInput.checkInterrupted;
import static org.quietcampus.teaching.TeachingInput.require;

/** 仅显式启用。专用配置登录由宿主负责，不提供凭据或课堂操作接口。 */
public final class ChromeTeachingReader implements TeachingReader {
    public enum Section { MOOC, SPOC }

    static final String MOOC = "https://www.icourse163.org/";
    static final String RAIN = "https://www.yuketang.cn/web";
    private final Path profile;
    private final Section section;
    private final Set<String> staticHosts;
    private volatile TeachingDiagnostics diagnostics = new TeachingDiagnostics.Trace().result(Outcome.NOT_RUN);

    public ChromeTeachingReader(Path dedicatedProfile) {
        this(dedicatedProfile, Section.MOOC, Set.of());
    }

    /** 雨课堂使用默认 Section.MOOC，占位参数只对 MOOC 平台有效。外部静态域必须逐个审核。 */
    public ChromeTeachingReader(Path dedicatedProfile, Section section, Set<String> staticHosts) {
        profile = dedicatedProfile.toAbsolutePath().normalize();
        this.section = Objects.requireNonNull(section);
        this.staticHosts = TeachingRoutes.staticHosts(staticHosts);
        require(profile.getParent() != null && profile.getParent().getParent() != null
                && !profile.toString().startsWith("\\\\") && !profile.toString().startsWith("//"));
        for (var part : profile) {
            String value = part.toString().strip().toLowerCase(Locale.ROOT);
            require(!value.matches("user data|default|guest profile|system profile|profile [0-9]+"));
        }
    }

    /** 最近结束的读取。读失败时仍可取出阶段和计数。 */
    public TeachingDiagnostics diagnostics() {
        return diagnostics;
    }

    @Override
    public synchronized View read(CourseBinding binding) throws InputFailure, InterruptedException {
        return run(binding, null);
    }

    // 仅供同包合成测试注入离线、拦截全部请求的 Chrome 上下文。
    synchronized View offline(BrowserContext context, CourseBinding binding) throws InputFailure, InterruptedException {
        return run(binding, Objects.requireNonNull(context));
    }

    private View run(CourseBinding binding, BrowserContext offline) throws InputFailure, InterruptedException {
        var trace = new TeachingDiagnostics.Trace();
        Outcome result = Outcome.UNAVAILABLE;
        try {
            trace.at(Stage.PROFILE);
            checkInterrupted();
            require(binding.source().pluginId().equals(MoocInput.ID)
                    || binding.source().pluginId().equals(YuketangInput.ID) && section == Section.MOOC);
            View view;
            if (offline == null) {
                validateDirectory(profile, binding.source().pluginId());
                trace.at(Stage.LAUNCH);
                try (var playwright = driver();
                     var context = playwright.chromium().launchPersistentContext(profile, options())) {
                    view = new TeachingSession(context, binding, section, staticHosts, trace).collect();
                }
            } else {
                view = new TeachingSession(offline, binding, section, staticHosts, trace).collect();
            }
            checkInterrupted();
            trace.at(Stage.COMPLETE);
            result = Outcome.SUCCESS;
            return view;
        } catch (InterruptedException stopped) {
            result = Outcome.INTERRUPTED;
            throw new InterruptedException();
        } catch (InputFailure failure) {
            result = Outcome.valueOf(failure.reason().name());
            throw new InputFailure(failure.reason());
        } catch (IllegalArgumentException invalid) {
            result = Outcome.INVALID_DATA;
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        } catch (RuntimeException | IOException failure) {
            if (Thread.currentThread().isInterrupted()) {
                result = Outcome.INTERRUPTED;
                throw new InterruptedException();
            }
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } finally {
            diagnostics = trace.result(result);
        }
    }

    static void validateDirectory(Path directory, String plugin) throws IOException, InputFailure {
        for (Path part = directory; part != null; part = part.getParent()) {
            if (!Files.exists(part, LinkOption.NOFOLLOW_LINKS)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            var attributes = Files.readAttributes(part, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            require(attributes.isDirectory() && !attributes.isSymbolicLink() && !attributes.isOther());
            if (part.getFileName() != null) {
                var name = part.getFileName().toString().toLowerCase(Locale.ROOT);
                require(!name.equals("mooc-p0") || MoocInput.ID.equals(plugin));
                require(!name.equals("yuketang-p0") || YuketangInput.ID.equals(plugin));
            }
        }
        require(directory.toRealPath().equals(directory.toAbsolutePath().normalize()));
        // 不跟随浏览器常用子目录或配置文件上的重定向。
        for (String name : new String[]{"Default", "Local State"}) {
            var entry = directory.resolve(name);
            if (Files.exists(entry, LinkOption.NOFOLLOW_LINKS)) {
                var attributes = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                require(!attributes.isSymbolicLink() && !attributes.isOther());
            }
        }
    }

    static Playwright driver() {
        return Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
    }

    static BrowserType.LaunchPersistentContextOptions options() {
        return new BrowserType.LaunchPersistentContextOptions().setChannel("chrome").setHeadless(true)
                .setAcceptDownloads(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                .setViewportSize(1440, 960).setLocale("zh-CN").setTimezoneId("Asia/Shanghai").setTimeout(30000);
    }

    static boolean allowed(String url, boolean mooc, boolean navigation) {
        return TeachingRoutes.allowed(url, mooc, navigation, Set.of());
    }

    static View collect(BrowserContext context, CourseBinding binding) throws InputFailure, InterruptedException {
        return new TeachingSession(context, binding, Section.MOOC, Set.of(), new TeachingDiagnostics.Trace()).collect();
    }
}
