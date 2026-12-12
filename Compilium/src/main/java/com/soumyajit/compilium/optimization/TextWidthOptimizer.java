package com.soumyajit.compilium.optimization;

import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSink;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Eliminates per-call {@code MutableFloat} and capturing-lambda {@code FormattedCharSink} allocations
 * in {@link StringSplitter#stringWidth} via a thread-local reusable {@link WidthSink}.
 */
public final class TextWidthOptimizer {
    private static volatile boolean enabled;
    private static volatile boolean extendedEnabled;
    private static final AtomicLong AVOIDED_ALLOCATIONS = new AtomicLong();
    private static final ThreadLocal<WidthSink> LOCAL_SINK = ThreadLocal.withInitial(WidthSink::new);
    private static final ThreadLocal<TailSink> LOCAL_TAIL_SINK = ThreadLocal.withInitial(TailSink::new);
    private static final ThreadLocal<StyleAtWidthSink> LOCAL_STYLE_SINK = ThreadLocal.withInitial(StyleAtWidthSink::new);

    private TextWidthOptimizer() { }

    public static void setEnabled(boolean value) { enabled = value; }
    public static boolean isEnabled() { return enabled; }

    public static void setExtendedEnabled(boolean value) { extendedEnabled = value; }
    public static boolean isExtendedEnabled() { return extendedEnabled; }

    public static void recordAvoidedAllocation() { AVOIDED_ALLOCATIONS.incrementAndGet(); }
    public static long avoidedAllocations() { return AVOIDED_ALLOCATIONS.get(); }
    public static void resetCounters() { AVOIDED_ALLOCATIONS.set(0L); }

    /**
     * Borrows the current thread's reusable {@link WidthSink} if not already in use.
     * Returns {@code null} on reentrant calls or null provider so callers fall back cleanly to vanilla.
     */
    public static WidthSink borrow(StringSplitter.WidthProvider provider) {
        if (provider == null) {
            return null;
        }
        WidthSink sink = LOCAL_SINK.get();
        return sink.inUse ? null : sink;
    }

    /** Borrows the current thread's reusable {@link TailSink} if not already in use. */
    public static TailSink borrowTail(StringSplitter.WidthProvider provider) {
        if (provider == null) {
            return null;
        }
        TailSink sink = LOCAL_TAIL_SINK.get();
        return sink.inUse ? null : sink;
    }

    /** Borrows the current thread's reusable {@link StyleAtWidthSink} if not already in use. */
    public static StyleAtWidthSink borrowStyle(StringSplitter.WidthProvider provider) {
        if (provider == null) {
            return null;
        }
        StyleAtWidthSink sink = LOCAL_STYLE_SINK.get();
        return sink.inUse ? null : sink;
    }

    /** Reusable, thread-confined {@link FormattedCharSink} accumulating glyph widths without heap allocation. */
    public static final class WidthSink implements FormattedCharSink {
        private StringSplitter.WidthProvider provider;
        private float total;
        private boolean inUse;

        public void begin(StringSplitter.WidthProvider widthProvider) {
            this.inUse = true;
            this.provider = widthProvider;
            this.total = 0.0F;
        }

        @Override
        public boolean accept(int positionInCurrentSequence, Style style, int codePoint) {
            this.total += this.provider.getWidth(codePoint, style);
            return true;
        }

        public float end() {
            float result = this.total;
            this.provider = null;
            this.inUse = false;
            return result;
        }

        public void resetIfInUse() {
            if (this.inUse) {
                this.provider = null;
                this.inUse = false;
                this.total = 0.0F;
            }
        }
    }

    /** Reusable, thread-confined {@link FormattedCharSink} for {@code StringSplitter.plainTailByWidth}. */
    public static final class TailSink implements FormattedCharSink {
        private StringSplitter.WidthProvider provider;
        private float remaining;
        private int tailStart;
        private boolean inUse;

        public void begin(StringSplitter.WidthProvider widthProvider, int maxWidth, int contentLength) {
            this.inUse = true;
            this.provider = widthProvider;
            this.remaining = (float) maxWidth;
            this.tailStart = contentLength;
        }

        @Override
        public boolean accept(int positionInCurrentSequence, Style style, int codePoint) {
            this.remaining -= this.provider.getWidth(codePoint, style);
            if (this.remaining >= 0.0F) {
                this.tailStart = positionInCurrentSequence;
                return true;
            }
            return false;
        }

        public int end() {
            int result = this.tailStart;
            this.provider = null;
            this.inUse = false;
            return result;
        }

        public void resetIfInUse() {
            if (this.inUse) {
                this.provider = null;
                this.inUse = false;
                this.remaining = 0.0F;
                this.tailStart = 0;
            }
        }
    }

    /** Reusable, thread-confined {@link FormattedCharSink} for {@code StringSplitter.componentStyleAtWidth}. */
    public static final class StyleAtWidthSink implements FormattedCharSink {
        private StringSplitter.WidthProvider provider;
        private float remaining;
        private Style resultStyle;
        private boolean inUse;

        public void begin(StringSplitter.WidthProvider widthProvider, int maxWidth) {
            this.inUse = true;
            this.provider = widthProvider;
            this.remaining = (float) maxWidth;
            this.resultStyle = null;
        }

        @Override
        public boolean accept(int positionInCurrentSequence, Style style, int codePoint) {
            this.remaining -= this.provider.getWidth(codePoint, style);
            if (this.remaining >= 0.0F) {
                return true;
            }
            this.resultStyle = style;
            return false;
        }

        public Style end() {
            Style result = this.resultStyle;
            this.provider = null;
            this.resultStyle = null;
            this.inUse = false;
            return result;
        }

        public void resetIfInUse() {
            if (this.inUse) {
                this.provider = null;
                this.resultStyle = null;
                this.inUse = false;
                this.remaining = 0.0F;
            }
        }
    }
}
