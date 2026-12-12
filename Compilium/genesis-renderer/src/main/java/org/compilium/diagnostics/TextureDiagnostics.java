package org.compilium.diagnostics;

import com.mojang.blaze3d.systems.RenderSystem;
import me.jellysquid.mods.sodium.client.util.TextureUtil;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.IntBuffer;



/** Opt-in observation at the terrain multi-draw checkpoint; no GL calls while disabled. */
public final class TextureDiagnostics {
    private static final Logger LOGGER = LoggerFactory.getLogger("Compilium-TextureDiagnostics");
    private static final boolean ENABLED = Boolean.getBoolean("compilium.textureDiagnostics");
    private static final CaptureRequests REQUESTS = new CaptureRequests(ENABLED);
    private static final int TEXTURE_MAX_ANISOTROPY = 0x84FE;

    static { if (ENABLED) LOGGER.info("Texture diagnostics enabled; awaiting terrain multi-draw checkpoint for generation 0"); }

    private TextureDiagnostics() { }

    /** May be called from a resource reload completion thread. */
    public static void requestAfterReload() {
        if (ENABLED) {
            boolean missed = REQUESTS.reload();
            int generation = REQUESTS.generation();
            if (missed) LOGGER.warn("Reload generation {} began without a terrain draw snapshot for the previous generation", generation);
            LOGGER.info("Reload generation {}; awaiting terrain multi-draw checkpoint", generation);
        }
    }

    /** May be called at client shutdown; reports any pending capture that never reached a terrain draw. */
    public static void reportMissingOnShutdown() {
        if (ENABLED && REQUESTS.hasPending()) {
            LOGGER.warn("Shutdown reached with uncaptured terrain diagnostics pending for generation {}; "
                    + "either no terrain draw occurred or an external shader path bypassed DefaultChunkRenderer",
                    REQUESTS.generation());
        }
    }

    /** Called immediately before a terrain multi-draw, after pipeline and shader setup. */
    public static void captureIfRequested() {
        if (!ENABLED || !REQUESTS.take()) return;
        int originalUnit = 0;
        boolean haveUnit = false;
        try {
            RenderSystem.assertOnRenderThread();
            originalUnit = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
            haveUnit = true;
            int program = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
            int atlas = TextureUtil.getBlockTextureId();
            int requested = Minecraft.getInstance().options.mipmapLevels().get();
            int maxUnits = GL11C.glGetInteger(GL20C.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS);
            int framebuffer = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer viewport = stack.mallocInt(4);
                GL11C.glGetIntegerv(GL11C.GL_VIEWPORT, viewport);
                LOGGER.info("Terrain multi-draw snapshot: generation={}, program={}, blockAtlas={}, requestedMipLevels={}, drawFramebuffer={}, viewport={},{},{}x{}, vendor={}, renderer={}, version={}",
                        REQUESTS.generation(), program, atlas, requested, framebuffer,
                        viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3),
                        GL11C.glGetString(GL11C.GL_VENDOR), GL11C.glGetString(GL11C.GL_RENDERER), GL11C.glGetString(GL11C.GL_VERSION));
                logFramebufferAttachment(framebuffer);
                if (program == 0) {
                    LOGGER.warn("No active shader program at terrain checkpoint; sampler bindings cannot be identified");
                    return;
                }
                int count = GL20C.glGetProgrami(program, GL20C.GL_ACTIVE_UNIFORMS);
                IntBuffer size = stack.mallocInt(1), type = stack.mallocInt(1);
                boolean foundAtlas = false;
                for (int i = 0; i < count; i++) {
                    String name = GL20C.glGetActiveUniform(program, i, size, type);
                    if (type.get(0) != GL20C.GL_SAMPLER_2D) continue;
                    int elements = size.get(0);
                    for (int element = 0; element < elements; element++) {
                        int arrayMarker = name.indexOf("[0]");
                        String elementName = elements == 1 ? name : arrayMarker >= 0
                                ? name.substring(0, arrayMarker) + "[" + element + "]" + name.substring(arrayMarker + 3)
                                : name + "[" + element + "]";
                        int location = GL20C.glGetUniformLocation(program, elementName);
                        if (location < 0) continue;
                        int unit = GL20C.glGetUniformi(program, location);
                        if (unit < 0 || unit >= maxUnits) {
                            LOGGER.warn("Sampler {} references invalid texture unit {}", elementName, unit);
                            continue;
                        }
                        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
                        int texture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
                        boolean samplerSupported = GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_sampler_objects;
                        int sampler = samplerSupported ? GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING) : 0;
                        LOGGER.info("Terrain sampler uniform={} unit={} texture={} sampler={} atlasMatch={}", elementName, unit, texture, sampler, texture == atlas);
                        if (texture == atlas && texture != 0) {
                            foundAtlas = true;
                            logAtlas(requested, sampler);
                        }
                    }
                }
                if (!foundAtlas) LOGGER.warn("Block atlas was not found in an active sampler2D uniform at this terrain checkpoint; another sampler type or rendering path may require an external graphics capture");
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Texture diagnostics snapshot failed; rendering will continue", ex);
        } finally {
            if (haveUnit) GL13C.glActiveTexture(originalUnit);
        }
    }

    /** Read attachment dimensions without changing texture or framebuffer bindings. */
    private static void logFramebufferAttachment(int framebuffer) {
        if (framebuffer == 0) {
            LOGGER.info("Default framebuffer bound; attachment dimensions unavailable through FBO queries");
            return;
        }
        int target = GL30C.GL_DRAW_FRAMEBUFFER;
        int attachment = GL30C.GL_COLOR_ATTACHMENT0;
        int type = GL30C.glGetFramebufferAttachmentParameteri(target, attachment, GL30C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
        if (type == GL11C.GL_NONE) {
            LOGGER.info("Draw framebuffer has no color attachment 0");
        } else if (type == GL11C.GL_TEXTURE) {
            int texture = GL30C.glGetFramebufferAttachmentParameteri(target, attachment, GL30C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
            int level = GL30C.glGetFramebufferAttachmentParameteri(target, attachment, GL30C.GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_LEVEL);
            if (GL.getCapabilities().OpenGL45) {
                LOGGER.info("Draw framebuffer color0 texture={} level={} dimensions={}x{}", texture, level,
                        GL45C.glGetTextureLevelParameteri(texture, level, GL11C.GL_TEXTURE_WIDTH),
                        GL45C.glGetTextureLevelParameteri(texture, level, GL11C.GL_TEXTURE_HEIGHT));
            } else {
                int previousTex = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
                try {
                    GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
                    LOGGER.info("Draw framebuffer color0 texture={} level={} dimensions={}x{} (GL3.3 query)", texture, level,
                            GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, level, GL11C.GL_TEXTURE_WIDTH),
                            GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, level, GL11C.GL_TEXTURE_HEIGHT));
                } finally {
                    GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, previousTex);
                }
            }
        } else if (type == GL30C.GL_RENDERBUFFER) {
            int renderbuffer = GL30C.glGetFramebufferAttachmentParameteri(target, attachment, GL30C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
            int previous = GL11C.glGetInteger(GL30C.GL_RENDERBUFFER_BINDING);
            try {
                GL30C.glBindRenderbuffer(GL30C.GL_RENDERBUFFER, renderbuffer);
                LOGGER.info("Draw framebuffer color0 renderbuffer={} dimensions={}x{}", renderbuffer,
                        GL30C.glGetRenderbufferParameteri(GL30C.GL_RENDERBUFFER, GL30C.GL_RENDERBUFFER_WIDTH),
                        GL30C.glGetRenderbufferParameteri(GL30C.GL_RENDERBUFFER, GL30C.GL_RENDERBUFFER_HEIGHT));
            } finally {
                GL30C.glBindRenderbuffer(GL30C.GL_RENDERBUFFER, previous);
            }
        } else LOGGER.info("Draw framebuffer color0 attachment type=0x{} is not handled", Integer.toHexString(type));
    }
    private static void logAtlas(int requested, int sampler) {
        LOGGER.info("Atlas texture: min=0x{}, mag=0x{}, base={}, max={}, lodBias={}, minLod={}, maxLod={}",
                Integer.toHexString(GL11C.glGetTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER)),
                Integer.toHexString(GL11C.glGetTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER)),
                GL11C.glGetTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_BASE_LEVEL),
                GL11C.glGetTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LEVEL),
                GL11C.glGetTexParameterf(GL11C.GL_TEXTURE_2D, GL14C.GL_TEXTURE_LOD_BIAS),
                GL11C.glGetTexParameterf(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MIN_LOD),
                GL11C.glGetTexParameterf(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LOD));
        for (int level = 0; level <= requested; level++) {
            LOGGER.info("Atlas mip {}: {}x{}", level,
                    GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, level, GL11C.GL_TEXTURE_WIDTH),
                    GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, level, GL11C.GL_TEXTURE_HEIGHT));
        }
        if (sampler != 0) LOGGER.info("Sampler override: min=0x{}, mag=0x{}, lodBias={}, minLod={}, maxLod={}",
                Integer.toHexString(GL33C.glGetSamplerParameteri(sampler, GL11C.GL_TEXTURE_MIN_FILTER)),
                Integer.toHexString(GL33C.glGetSamplerParameteri(sampler, GL11C.GL_TEXTURE_MAG_FILTER)),
                GL33C.glGetSamplerParameterf(sampler, GL14C.GL_TEXTURE_LOD_BIAS),
                GL33C.glGetSamplerParameterf(sampler, GL12C.GL_TEXTURE_MIN_LOD),
                GL33C.glGetSamplerParameterf(sampler, GL12C.GL_TEXTURE_MAX_LOD));
        if (GL.getCapabilities().GL_EXT_texture_filter_anisotropic || GL.getCapabilities().GL_ARB_texture_filter_anisotropic)
            LOGGER.info("Anisotropy: texture={}, sampler={}", GL11C.glGetTexParameterf(GL11C.GL_TEXTURE_2D, TEXTURE_MAX_ANISOTROPY),
                    sampler == 0 ? "none" : Float.toString(GL33C.glGetSamplerParameterf(sampler, TEXTURE_MAX_ANISOTROPY)));
    }
}
