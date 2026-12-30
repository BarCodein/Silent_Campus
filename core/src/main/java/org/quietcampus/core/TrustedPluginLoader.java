package org.quietcampus.core;

import org.quietcampus.api.CampusPlugin;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.jar.Attributes;
import java.util.jar.JarFile;

/**
 * 只加载宿主明确审核并指定的本地 JAR，不扫描目录。插件构造器在加载时就会执行。
 * 独立类加载器用于依赖和资源生命周期隔离，不是安全沙箱。切勿加载不可信文件。
 * 关闭前宿主应先停止调度并等待插件调用退出。
 */
public final class TrustedPluginLoader implements AutoCloseable {
    public enum Reason {
        INVALID_PATH, UNREADABLE_JAR, INDIRECT_DEPENDENCY, DUPLICATE_JAR, NO_PROVIDER,
        PROVIDER_FAILED, INCOMPATIBLE, DUPLICATE_ID, RELEASE_FAILED
    }

    /** 只使用调用者列表中的零基下标定位错误，不传递路径或第三方异常文本。 */
    public record Problem(int jarIndex, Reason reason) {}

    private final List<Problem> problems = new ArrayList<>();
    private final List<AutoCloseable> resources = new ArrayList<>();
    private final PluginCatalog catalog;
    private boolean closed;

    public static TrustedPluginLoader open(List<Path> trustedJars) {
        return new TrustedPluginLoader(List.copyOf(trustedJars));
    }

    private TrustedPluginLoader(List<Path> trustedJars) {
        var entries = new LinkedHashMap<String, PluginCatalog.Entry>();
        var seen = new ArrayList<Path>();
        for (int i = 0; i < trustedJars.size(); i++) {
            load(trustedJars.get(i), i, seen, entries);
        }
        catalog = new PluginCatalog(entries);
    }

    public synchronized PluginCatalog catalog() {
        if (closed) throw new IllegalStateException("Extension loader closed");
        return catalog;
    }

    public List<Problem> problems() {
        return List.copyOf(problems);
    }

    private void load(Path supplied, int index, List<Path> seen, Map<String, PluginCatalog.Entry> entries) {
        try {
            if (!localJar(supplied)) {
                problems.add(new Problem(index, Reason.INVALID_PATH));
                return;
            }
            var path = supplied.toRealPath();
            if (!localJar(path) || !Files.isRegularFile(path)) {
                problems.add(new Problem(index, Reason.INVALID_PATH));
                return;
            }
            for (var previous : seen) {
                if (previous.equals(path) || Files.isSameFile(previous, path)) {
                    problems.add(new Problem(index, Reason.DUPLICATE_JAR));
                    return;
                }
            }
            seen.add(path);
            try (var jar = new JarFile(path.toFile())) {
                var manifest = jar.getManifest();
                if (manifest != null && manifest.getMainAttributes().containsKey(Attributes.Name.CLASS_PATH)
                        || jar.getEntry("META-INF/INDEX.LIST") != null) {
                    problems.add(new Problem(index, Reason.INDIRECT_DEPENDENCY));
                    return;
                }
                if (jar.getEntry("META-INF/services/" + CampusPlugin.class.getName()) == null) {
                    problems.add(new Problem(index, Reason.NO_PROVIDER));
                    return;
                }
            }
            var loader = new ExtensionClasses(path.toUri().toURL());
            resources.add(loader);
            int before = entries.size();
            int previousIssues = problems.size();
            providers(loader, index, entries);
            if (entries.size() == before) {
                if (problems.size() == previousIssues) problems.add(new Problem(index, Reason.NO_PROVIDER));
                resources.removeLast();
                release(loader, index);
            }
        } catch (IOException | RuntimeException failure) {
            problems.add(new Problem(index, Reason.UNREADABLE_JAR));
        }
    }

    private static boolean localJar(Path path) {
        return path.getFileSystem().equals(java.nio.file.FileSystems.getDefault())
                && !path.toString().startsWith("\\\\") && !path.toString().startsWith("//")
                && path.getFileName() != null && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    private void providers(ExtensionClasses loader, int index, Map<String, PluginCatalog.Entry> entries) {
        var iterator = ServiceLoader.load(CampusPlugin.class, loader).iterator();
        while (true) {
            try {
                if (!iterator.hasNext()) return;
            } catch (RuntimeException | ServiceConfigurationError | LinkageError failure) {
                problems.add(new Problem(index, Reason.PROVIDER_FAILED));
                return;
            }
            CampusPlugin plugin;
            try {
                plugin = iterator.next();
            } catch (RuntimeException | ServiceConfigurationError | LinkageError failure) {
                problems.add(new Problem(index, Reason.PROVIDER_FAILED));
                continue;
            }
            boolean accepted = false;
            try {
                var entry = PluginCatalog.inspect(plugin);
                if (entries.putIfAbsent(entry.id(), entry) != null) {
                    problems.add(new Problem(index, Reason.DUPLICATE_ID));
                } else {
                    accepted = true;
                }
            } catch (IllegalArgumentException incompatible) {
                problems.add(new Problem(index, Reason.INCOMPATIBLE));
            } catch (RuntimeException | ServiceConfigurationError | LinkageError failure) {
                problems.add(new Problem(index, Reason.PROVIDER_FAILED));
            }
            if (plugin instanceof AutoCloseable closeable) {
                if (accepted) resources.add(closeable);
                else release(closeable, index);
            }
        }
    }

    private void release(AutoCloseable resource, int index) {
        try {
            resource.close();
        } catch (Exception | LinkageError | ServiceConfigurationError failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            problems.add(new Problem(index, Reason.RELEASE_FAILED));
        }
    }

    /** 禁用全部插件，再依次释放扩展和其所属的 JAR。单次清理失败不妨碍其他资源释放。 */
    @Override
    public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        boolean failed = false;
        resources.add(catalog);
        for (var resource : resources.reversed()) {
            try {
                resource.close();
            } catch (Exception | LinkageError | ServiceConfigurationError failure) {
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                failed = true;
            }
        }
        resources.clear();
        if (failed) throw new IllegalStateException("Extension cleanup failed");
    }

    /** 共享平台类和 API 1 的类型，阻止宿主类路径上的服务声明混入显式加载结果。 */
    private static final class ExtensionClasses extends URLClassLoader {
        ExtensionClasses(URL jar) {
            super(new URL[]{jar}, ClassLoader.getPlatformClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Objects.requireNonNull(name);
            if (name.startsWith("org.quietcampus.api.") || name.startsWith("org.quietcampus.domain.")) {
                return CampusPlugin.class.getClassLoader().loadClass(name);
            }
            return super.loadClass(name, resolve);
        }
    }
}
