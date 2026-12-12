package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.TextWidthOptimizer;
import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringDecomposer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Zero-allocation stringWidth fast paths for {@link StringSplitter}. */
@Mixin(StringSplitter.class)
public abstract class StringSplitterMixin {
    @Accessor("widthProvider")
    public abstract StringSplitter.WidthProvider compilium$getWidthProvider();

    @Inject(method = "stringWidth(Ljava/lang/String;)F", at = @At("HEAD"), cancellable = true)
    private void compilium$fastStringWidth(String text, CallbackInfoReturnable<Float> cir) {
        if (!TextWidthOptimizer.isEnabled()) {
            return;
        }
        if (text == null) {
            cir.setReturnValue(0.0F);
            return;
        }
        TextWidthOptimizer.WidthSink sink = TextWidthOptimizer.borrow(this.compilium$getWidthProvider());
        if (sink == null) {
            return;
        }
        try {
            sink.begin(this.compilium$getWidthProvider());
            StringDecomposer.iterateFormatted(text, Style.EMPTY, sink);
            cir.setReturnValue(sink.end());
        } finally {
            sink.resetIfInUse();
        }
    }

    @Inject(method = "stringWidth(Lnet/minecraft/network/chat/FormattedText;)F", at = @At("HEAD"), cancellable = true)
    private void compilium$fastFormattedTextWidth(FormattedText text, CallbackInfoReturnable<Float> cir) {
        if (!TextWidthOptimizer.isEnabled() || text == null) {
            return;
        }
        TextWidthOptimizer.WidthSink sink = TextWidthOptimizer.borrow(this.compilium$getWidthProvider());
        if (sink == null) {
            return;
        }
        try {
            sink.begin(this.compilium$getWidthProvider());
            StringDecomposer.iterateFormatted(text, Style.EMPTY, sink);
            cir.setReturnValue(sink.end());
        } finally {
            sink.resetIfInUse();
        }
    }

    @Inject(method = "stringWidth(Lnet/minecraft/util/FormattedCharSequence;)F", at = @At("HEAD"), cancellable = true)
    private void compilium$fastFormattedCharSequenceWidth(FormattedCharSequence text, CallbackInfoReturnable<Float> cir) {
        if (!TextWidthOptimizer.isEnabled() || text == null) {
            return;
        }
        TextWidthOptimizer.WidthSink sink = TextWidthOptimizer.borrow(this.compilium$getWidthProvider());
        if (sink == null) {
            return;
        }
        try {
            sink.begin(this.compilium$getWidthProvider());
            text.accept(sink);
            cir.setReturnValue(sink.end());
        } finally {
            sink.resetIfInUse();
        }
    }

    @Inject(method = "plainTailByWidth(Ljava/lang/String;ILnet/minecraft/network/chat/Style;)Ljava/lang/String;", at = @At("HEAD"), cancellable = true)
    private void compilium$fastPlainTailByWidth(String content, int maxWidth, Style style, CallbackInfoReturnable<String> cir) {
        if (!TextWidthOptimizer.isExtendedEnabled() || content == null || style == null) {
            return;
        }
        TextWidthOptimizer.TailSink sink = TextWidthOptimizer.borrowTail(this.compilium$getWidthProvider());
        if (sink == null) {
            return;
        }
        try {
            sink.begin(this.compilium$getWidthProvider(), maxWidth, content.length());
            StringDecomposer.iterateBackwards(content, style, sink);
            cir.setReturnValue(content.substring(sink.end()));
        } finally {
            sink.resetIfInUse();
        }
    }

    @Inject(method = "componentStyleAtWidth(Lnet/minecraft/network/chat/FormattedText;I)Lnet/minecraft/network/chat/Style;", at = @At("HEAD"), cancellable = true)
    private void compilium$fastComponentStyleAtWidthFormatted(FormattedText content, int maxWidth, CallbackInfoReturnable<Style> cir) {
        if (!TextWidthOptimizer.isExtendedEnabled() || content == null) {
            return;
        }
        TextWidthOptimizer.StyleAtWidthSink sink = TextWidthOptimizer.borrowStyle(this.compilium$getWidthProvider());
        if (sink == null) {
            return;
        }
        try {
            sink.begin(this.compilium$getWidthProvider(), maxWidth);
            StringDecomposer.iterateFormatted(content, Style.EMPTY, sink);
            cir.setReturnValue(sink.end());
        } finally {
            sink.resetIfInUse();
        }
    }

    @Inject(method = "componentStyleAtWidth(Lnet/minecraft/util/FormattedCharSequence;I)Lnet/minecraft/network/chat/Style;", at = @At("HEAD"), cancellable = true)
    private void compilium$fastComponentStyleAtWidthSequence(FormattedCharSequence content, int maxWidth, CallbackInfoReturnable<Style> cir) {
        if (!TextWidthOptimizer.isExtendedEnabled() || content == null) {
            return;
        }
        TextWidthOptimizer.StyleAtWidthSink sink = TextWidthOptimizer.borrowStyle(this.compilium$getWidthProvider());
        if (sink == null) {
            return;
        }
        try {
            sink.begin(this.compilium$getWidthProvider(), maxWidth);
            content.accept(sink);
            cir.setReturnValue(sink.end());
        } finally {
            sink.resetIfInUse();
        }
    }
}
