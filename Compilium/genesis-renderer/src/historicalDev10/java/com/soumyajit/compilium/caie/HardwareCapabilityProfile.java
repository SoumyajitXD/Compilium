package com.soumyajit.compilium.caie;

import java.util.Locale;

/**
 * Non-identifying hardware capability snapshot for CAIE 3.0.
 * Captures CPU concurrency, JVM heap bounds/utilization, GPU vendor class
 * (parsed safely without synchronous GL calls), and shader pipeline state.
 */
public final class HardwareCapabilityProfile {
    public static final long LOW_MEMORY_THRESHOLD_BYTES = 2L * 1024L * 1024L * 1024L;

    private final int logicalProcessors;
    private final long maxHeapBytes;
    private final long usedHeapBytes;
    private final String gpuVendorHint;
    private final boolean oculusShadersActive;

    public HardwareCapabilityProfile(
            int logicalProcessors,
            long maxHeapBytes,
            long usedHeapBytes,
            String gpuVendorHint,
            boolean oculusShadersActive
    ) {
        this.logicalProcessors = Math.max(1, logicalProcessors);
        this.maxHeapBytes = Math.max(0L, maxHeapBytes);
        this.usedHeapBytes = Math.max(0L, Math.min(this.maxHeapBytes > 0L ? this.maxHeapBytes : Long.MAX_VALUE, usedHeapBytes));
        this.gpuVendorHint = normalizeVendorHint(gpuVendorHint);
        this.oculusShadersActive = oculusShadersActive;
    }

    /**
     * Captures the current JVM hardware capability profile without performing any GL calls.
     */
    public static HardwareCapabilityProfile capture(String rawGpuString, boolean oculusShadersActive) {
        Runtime rt = Runtime.getRuntime();
        int cpus = Math.max(1, rt.availableProcessors());
        long maxHeap = Math.max(0L, rt.maxMemory());
        long totalHeap = Math.max(0L, rt.totalMemory());
        long freeHeap = Math.max(0L, rt.freeMemory());
        long usedHeap = Math.max(0L, totalHeap - freeHeap);
        return new HardwareCapabilityProfile(
                cpus,
                maxHeap,
                usedHeap,
                classifyGpuHint(rawGpuString),
                oculusShadersActive
        );
    }

    /**
     * Safely classifies a GPU renderer/vendor string into {@code "integrated"}, {@code "dedicated"},
     * or {@code "unknown"} without performing any GL calls.
     */
    public static String classifyGpuHint(String rawGpuString) {
        if (rawGpuString == null || rawGpuString.isBlank()) {
            return "unknown";
        }
        String lower = rawGpuString.toLowerCase(Locale.ROOT);
        if (lower.equals("integrated") || lower.equals("dedicated") || lower.equals("unknown")) {
            return lower;
        }
        if (lower.contains("nvidia") || lower.contains("geforce") || lower.contains("rtx")
                || lower.contains("gtx") || lower.contains("quadro") || lower.contains("radeon rx")
                || lower.contains("radeon pro") || lower.contains("intel arc")) {
            return "dedicated";
        }
        if (lower.contains("intel") || lower.contains("uhd") || lower.contains("iris")
                || lower.contains("hd graphics") || lower.contains("vega")
                || lower.contains("radeon graphics") || lower.contains("apple")
                || lower.contains("mali") || lower.contains("adreno") || lower.contains("llvmpipe")) {
            return "integrated";
        }
        return "unknown";
    }

    private static String normalizeVendorHint(String hint) {
        String classified = classifyGpuHint(hint);
        return classified;
    }

    public int logicalProcessors() {
        return logicalProcessors;
    }

    public long maxHeapBytes() {
        return maxHeapBytes;
    }

    public long usedHeapBytes() {
        return usedHeapBytes;
    }

    public double heapUtilization() {
        if (maxHeapBytes <= 0L) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, (double) usedHeapBytes / (double) maxHeapBytes));
    }

    public boolean isLowMemory() {
        return maxHeapBytes > 0L && maxHeapBytes <= LOW_MEMORY_THRESHOLD_BYTES;
    }

    public String gpuVendorHint() {
        return gpuVendorHint;
    }

    public boolean isIntegratedGpu() {
        return "integrated".equals(gpuVendorHint);
    }

    public boolean oculusShadersActive() {
        return oculusShadersActive;
    }

    /**
     * Produces a safe, non-identifying capability bucket string for {@link LearningStore} fingerprints.
     */
    public String toFingerprintBucket() {
        String cpuBucket = logicalProcessors <= 4 ? "c4" : (logicalProcessors <= 8 ? "c8" : "c16");
        String memBucket = isLowMemory() ? "lowmem" : "stdmem";
        String shaderBucket = oculusShadersActive ? "shaders" : "vanilla";
        return cpuBucket + "_" + memBucket + "_" + gpuVendorHint + "_" + shaderBucket;
    }
}
