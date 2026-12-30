package com.soumyajit.compilium.integration.embeddium;

import com.soumyajit.compilium.Compilium;
import org.embeddedt.embeddium.api.render.chunk.RenderSectionDistanceFilter;
import org.embeddedt.embeddium.api.render.chunk.RenderSectionDistanceFilterEvent;
import org.embeddedt.embeddium.api.render.clouds.ModifyCloudRenderingEvent;

/**
 * Scoped integration with Embeddium 0.3.31+ public APIs.
 * Uses only supported event buses; never touches internal implementation classes or MixinTaintDetector.
 */
public final class EmbeddiumIntegration {
    public record Capabilities(
            boolean cloudDistanceApi,
            boolean sectionDistanceFilterApi,
            boolean blockEntityFilterApi
    ) { }

    private static volatile boolean initialized;
    private static volatile boolean cloudApiAvailable;
    private static volatile boolean sectionFilterApiAvailable;
    private static volatile int temporaryCloudDistance = -1;
    private static volatile int manualCloudDistance = -1;
    private static volatile float sectionDistanceScale = 1.0F;

    private EmbeddiumIntegration() { }

    public static void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            ModifyCloudRenderingEvent.BUS.addListener(EmbeddiumIntegration::onModifyCloudRendering);
            cloudApiAvailable = true;
        } catch (Throwable t) {
            cloudApiAvailable = false;
            Compilium.LOGGER.warn("Embeddium ModifyCloudRenderingEvent unavailable: {}", t.toString());
        }
        try {
            RenderSectionDistanceFilterEvent.BUS.addListener(EmbeddiumIntegration::onSectionDistanceFilter);
            sectionFilterApiAvailable = true;
        } catch (Throwable t) {
            sectionFilterApiAvailable = false;
            Compilium.LOGGER.warn("Embeddium RenderSectionDistanceFilterEvent unavailable: {}", t.toString());
        }
        Compilium.LOGGER.info(
                "Embeddium API integration initialized (cloudApi={}, sectionDistanceFilterApi={}, blockEntityFilterApi=false [enforced via Compilium BlockEntityRendererDistanceMixin fallback]).",
                cloudApiAvailable, sectionFilterApiAvailable
        );
    }

    public static Capabilities capabilities() {
        return new Capabilities(cloudApiAvailable, sectionFilterApiAvailable, false);
    }

    public static void setTemporaryCloudDistance(int chunks) {
        temporaryCloudDistance = Math.max(1, Math.min(64, chunks));
    }

    public static void clearTemporaryCloudDistance() {
        temporaryCloudDistance = -1;
    }

    public static void setManualCloudDistance(int chunks) {
        manualCloudDistance = chunks > 0 ? Math.max(1, Math.min(64, chunks)) : -1;
    }

    public static int activeCloudDistanceOverride() {
        return temporaryCloudDistance;
    }

    public static void setTemporarySectionDistanceScale(float scale) {
        sectionDistanceScale = Math.max(0.5F, Math.min(1.0F, scale));
    }

    public static void clearTemporarySectionDistanceScale() {
        sectionDistanceScale = 1.0F;
    }

    public static float activeSectionDistanceScale() {
        return sectionDistanceScale;
    }

    private static void onModifyCloudRendering(ModifyCloudRenderingEvent event) {
        int temp = temporaryCloudDistance;
        int manual = manualCloudDistance;
        int override = temp > 0 && manual > 0 ? Math.min(temp, manual) : Math.max(temp, manual);
        if (override > 0 && override < event.getCloudRenderDistance()) {
            event.setCloudRenderDistance(override);
        }
    }

    private static void onSectionDistanceFilter(RenderSectionDistanceFilterEvent event) {
        final RenderSectionDistanceFilter upstream = event.getFilter();
        event.setFilter((dx, dy, dz, maxDistance) -> {
            float scale = sectionDistanceScale;
            if (scale >= 0.999F) {
                return upstream == null || upstream.isWithinDistance(dx, dy, dz, maxDistance);
            }
            float effectiveMax = maxDistance * scale;
            if (!RenderSectionDistanceFilter.DEFAULT.isWithinDistance(dx, dy, dz, effectiveMax)) {
                return false;
            }
            return upstream == null || upstream.isWithinDistance(dx, dy, dz, maxDistance);
        });
    }
}
