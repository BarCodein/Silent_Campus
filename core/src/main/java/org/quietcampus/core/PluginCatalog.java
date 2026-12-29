package org.quietcampus.core;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.PushInput;

import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;

/** 只加载已信任的类路径。注册不授予写入权限。 */
public final class PluginCatalog {
    private final Map<String, CampusPlugin> plugins;

    public static PluginCatalog discover() {
        return new PluginCatalog(ServiceLoader.load(CampusPlugin.class));
    }

    public PluginCatalog(Iterable<CampusPlugin> providers) {
        var byId = new HashMap<String, CampusPlugin>();
        for (CampusPlugin plugin : providers) {
            String id = plugin.id();
            if (id == null || !id.matches("[a-z][a-z0-9.-]{0,63}") || plugin.origin() == null
                    || plugin.apiMajor() != CampusPlugin.API_MAJOR) {
                throw new IllegalArgumentException("Invalid or incompatible plugin");
            }
            if (!(plugin instanceof PullInput || plugin instanceof PushInput || plugin instanceof ActionOutput)) {
                throw new IllegalArgumentException("Plugin declares no capability");
            }
            if (byId.putIfAbsent(id, plugin) != null) {
                throw new IllegalArgumentException("Duplicate plugin id");
            }
        }
        plugins = Map.copyOf(byId);
    }

    public Set<String> ids() {
        return plugins.keySet();
    }

    PullInput requirePull(String id, CampusPlugin.Origin origin) {
        if (!(plugins.get(id) instanceof PullInput input) || input.origin() != origin) {
            throw new IllegalArgumentException("Pull unavailable for this source and mode");
        }
        return input;
    }
}
