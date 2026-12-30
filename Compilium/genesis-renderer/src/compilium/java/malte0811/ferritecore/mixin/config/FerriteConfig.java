/*
 * Derived from FerriteCore 6.0.1 (MIT), Copyright (c) 2020 malte0811.
 * Upstream commit: e123616aefd912a8ab8a59493d1f9248db79f8dc.
 * Adapted for Compilium 1.1.0-dev.2: delegates to UpstreamMixinPlugin / UpstreamFeaturePolicy.
 */
package malte0811.ferritecore.mixin.config;

import com.soumyajit.compilium.mixin.UpstreamMixinPlugin;

/** Minimal runtime bridge mapping FerriteCore 6.0.1 config flags to Compilium's unified policy. */
public enum FerriteConfig {
    NEIGHBOR_LOOKUP("ferritecore.fastmap", true),
    PROPERTY_MAP("ferritecore.replace_property_map", true),
    COMPACT_FAST_MAP("ferritecore.compact_fastmap", false),
    POPULATE_NEIGHBOR_TABLE("ferritecore.populate_neighbor_table", false);

    private final String key;
    private final boolean defaultValue;

    FerriteConfig(String key, boolean defaultValue) {
        this.key = key;
        this.defaultValue = defaultValue;
    }

    public boolean isEnabled() {
        return UpstreamMixinPlugin.isFeatureEnabled(key, defaultValue);
    }
}
