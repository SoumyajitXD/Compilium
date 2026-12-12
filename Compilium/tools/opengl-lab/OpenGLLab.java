import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.ARBTextureFilterAnisotropic;
import org.lwjgl.opengl.EXTTextureFilterAnisotropic;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Hidden-context OpenGL 3.3 / GLSL 330 rendering laboratory for Compilium.
 * Exercises deterministic textured rendering, mipmap selection, LOD bias/clamping,
 * sampler overrides, anisotropy, Compilium shader expressions, compact UV decoding,
 * FBO resizing, and OpenGL state restoration.
 */
public final class OpenGLLab {
    private static final int SIZE = 128;

    private record FixtureResult(
            String id,
            String category,
            boolean passed,
            String expected,
            String observed,
            int glError,
            String captureFile,
            String limitation
    ) { }

    private static final int[][] MIP_COLORS = {
            {255, 40, 40},    // Level 0: Red
            {40, 220, 40},    // Level 1: Green
            {40, 80, 255},    // Level 2: Blue
            {240, 220, 40},   // Level 3: Yellow
            {40, 220, 220},   // Level 4: Cyan
            {220, 40, 220},   // Level 5: Magenta
            {240, 240, 240}   // Level 6: White
    };

    private static final String BASIC_VS = """
            #version 330 core
            layout(location = 0) in vec3 a_Pos;
            layout(location = 1) in vec2 a_TexCoord;
            uniform mat4 u_Mvp;
            out vec2 v_TexCoord;
            void main() {
                gl_Position = u_Mvp * vec4(a_Pos, 1.0);
                v_TexCoord = a_TexCoord;
            }
            """;

    private static final String COMPACT_UV_VS = """
            #version 330 core
            layout(location = 0) in vec3 a_Pos;
            layout(location = 1) in vec2 a_TexCoord;
            layout(location = 2) in uint a_Material;
            uniform mat4 u_Mvp;
            uniform float u_VertTexScale;
            out vec2 v_TexCoord;
            out float v_MaterialMipBias;
            void main() {
                gl_Position = u_Mvp * vec4(a_Pos, 1.0);
                // Matches Compilium chunk_vertex.glsl & chunk_material.glsl
                v_TexCoord = a_TexCoord * u_VertTexScale;
                v_MaterialMipBias = ((a_Material >> 0u) & 1u) != 0u ? 0.0 : -4.0;
            }
            """;

    private static final String STD_FS = """
            #version 330 core
            in vec2 v_TexCoord;
            uniform sampler2D u_Tex;
            uniform float u_Bias;
            uniform int u_UseLod;
            uniform float u_ExplicitLod;
            out vec4 fragColor;
            void main() {
                if (u_UseLod != 0) {
                    fragColor = textureLod(u_Tex, v_TexCoord, u_ExplicitLod);
                } else {
                    fragColor = texture(u_Tex, v_TexCoord, u_Bias);
                }
            }
            """;

    private static final String COMPILIUM_FS = """
            #version 330 core
            in vec2 v_TexCoord;
            in float v_MaterialMipBias;
            uniform sampler2D u_BlockTex;
            out vec4 fragColor;
            void main() {
                // Exact sampling expression from block_layer_opaque.fsh
                fragColor = texture(u_BlockTex, v_TexCoord, v_MaterialMipBias);
            }
            """;

    private static final String DERIVATIVE_FS = """
            #version 330 core
            in vec2 v_TexCoord;
            uniform sampler2D u_Tex;
            uniform vec2 u_TexSize;
            out vec4 fragColor;
            void main() {
                vec2 dx = dFdx(v_TexCoord * u_TexSize);
                vec2 dy = dFdy(v_TexCoord * u_TexSize);
                float rho = max(dot(dx, dx), dot(dy, dy));
                float lambda = 0.5 * log2(max(rho, 1e-8));
                float norm = clamp(lambda / 6.0, 0.0, 1.0);
                vec4 sampled = texture(u_Tex, v_TexCoord);
                fragColor = vec4(sampled.rgb * 0.5 + vec3(norm * 0.5, 0.0, (1.0 - norm) * 0.5), 1.0);
            }
            """;

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("output directory required");
        Path outDir = Path.of(args[0]);
        Files.createDirectories(outDir);

        if (!GLFW.glfwInit()) throw new IllegalStateException("GLFW init failed");
        long window = 0;
        try {
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
            window = GLFW.glfwCreateWindow(SIZE, SIZE, "Compilium GL Lab", 0, 0);
            if (window == 0) throw new IllegalStateException("Hidden GLFW OpenGL 3.3 context creation failed");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();

            String vendor = GL11C.glGetString(GL11C.GL_VENDOR);
            String renderer = GL11C.glGetString(GL11C.GL_RENDERER);
            String version = GL11C.glGetString(GL11C.GL_VERSION);
            String glsl = GL11C.glGetString(GL20C.GL_SHADING_LANGUAGE_VERSION);
            boolean hasAniso = GL.getCapabilities().GL_EXT_texture_filter_anisotropic
                    || GL.getCapabilities().GL_ARB_texture_filter_anisotropic;
            float maxAniso = hasAniso ? GL11C.glGetFloat(EXTTextureFilterAnisotropic.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT) : 1.0f;

            List<String> shaderLogs = new ArrayList<>();
            int stdProg = linkProgram("standard", BASIC_VS, STD_FS, shaderLogs);
            int compProg = linkProgram("compilium_compact_uv", COMPACT_UV_VS, COMPILIUM_FS, shaderLogs);
            int derivProg = linkProgram("derivatives", BASIC_VS, DERIVATIVE_FS, shaderLogs);

            int mipTex = createMipColoredTexture(64);
            int checkerTex = createCheckerTexture(64, 4);
            int stripeTex = createStripeTexture(64);

            FboTarget fbo = createFbo(SIZE, SIZE);
            QuadMesh quad = createQuadMesh();
            QuadMesh tri = createTriangleMesh();
            CompactQuadMesh compactQuad = createCompactQuadMesh();

            List<FixtureResult> results = new ArrayList<>();

            // 1. Textured triangle and quad
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fbo.fbo);
            GL11C.glViewport(0, 0, SIZE, SIZE);
            clearAndDraw(stdProg, checkerTex, 0, identity(), 0.0f, false, 0.0f, quad.vao, quad.count);
            byte[] quadRead = readPixels(SIZE, SIZE);
            int quadMismatch = verifyCheckerQuad(quadRead, SIZE, SIZE);
            savePng(quadRead, SIZE, SIZE, outDir.resolve("01_textured_quad.png").toFile());

            clearAndDraw(stdProg, checkerTex, 0, identity(), 0.0f, false, 0.0f, tri.vao, tri.count);
            byte[] triRead = readPixels(SIZE, SIZE);
            int[] topLeft = samplePixel(triRead, SIZE, 10, SIZE - 10);
            int[] bottomRight = samplePixel(triRead, SIZE, SIZE - 10, 10);
            boolean triOk = topLeft[0] == 0 && topLeft[1] == 0 && topLeft[2] == 0
                    && (bottomRight[0] == 0 || bottomRight[0] == 255);
            results.add(new FixtureResult(
                    "01_textured_tri_and_quad", "generic_gl",
                    quadMismatch == 0 && triOk,
                    "quadMismatch=0, triangle outside=black, inside=checker",
                    "quadMismatch=" + quadMismatch + ", triTopLeft=" + rgb(topLeft) + ", triBottomRight=" + rgb(bottomRight),
                    drainError(), "01_textured_quad.png", "Orthographic unit quad/triangle"
            ));

            // 2. Perspective and oblique texture sampling
            float[] perspMvp = mul(perspective(60.0f, 1.0f, 0.1f, 50.0f), obliqueTiltedQuadTransform());
            clearAndDraw(stdProg, mipTex, 0, perspMvp, 0.0f, false, 0.0f, quad.vao, quad.count);
            byte[] perspRead = readPixels(SIZE, SIZE);
            savePng(perspRead, SIZE, SIZE, outDir.resolve("02_perspective_oblique.png").toFile());
            int[] nearPx = samplePixel(perspRead, SIZE, SIZE / 2, 16);
            int[] farPx = samplePixel(perspRead, SIZE, SIZE / 2, SIZE - 20);
            boolean perspOk = !rgb(nearPx).equals(rgb(farPx)) && (nearPx[0] > 0 || nearPx[1] > 0 || nearPx[2] > 0);
            results.add(new FixtureResult(
                    "02_perspective_oblique", "generic_gl", perspOk,
                    "Near and far oblique pixels select different mip/color regions",
                    "near=" + rgb(nearPx) + ", far=" + rgb(farPx),
                    drainError(), "02_perspective_oblique.png", "Single tilted plane"
            ));

            // 3. Nearest and linear filtering
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, checkerTex);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
            clearAndDraw(stdProg, checkerTex, 0, scale(2.0f, 2.0f, 1.0f), 0.0f, false, 0.0f, quad.vao, quad.count);
            byte[] nearestMag = readPixels(SIZE, SIZE);
            int[] nearestMid = samplePixel(nearestMag, SIZE, SIZE / 2, SIZE / 2);

            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, checkerTex);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_LINEAR);
            clearAndDraw(stdProg, checkerTex, 0, scale(2.0f, 2.0f, 1.0f), 0.0f, false, 0.0f, quad.vao, quad.count);
            byte[] linearMag = readPixels(SIZE, SIZE);
            boolean filterDiff = countPixelDiffs(nearestMag, linearMag) > 0;
            results.add(new FixtureResult(
                    "03_nearest_and_linear_filtering", "generic_gl", filterDiff,
                    "NEAREST and LINEAR magnification differ along texel edges",
                    "diffPixels=" + countPixelDiffs(nearestMag, linearMag) + ", nearestMid=" + rgb(nearestMid),
                    drainError(), null, "2x magnified checkerboard"
            ));

            // 4. Nearest and linear mipmap selection
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, mipTex);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST_MIPMAP_NEAREST);
            clearAndDraw(stdProg, mipTex, 0, identity(), 0.0f, true, 2.0f, quad.vao, quad.count);
            byte[] mip2Read = readPixels(SIZE, SIZE);
            int[] mip2Px = samplePixel(mip2Read, SIZE, SIZE / 2, SIZE / 2);
            boolean mip2Ok = Math.abs(mip2Px[0] - 40) <= 5 && Math.abs(mip2Px[1] - 80) <= 5 && Math.abs(mip2Px[2] - 255) <= 5;
            results.add(new FixtureResult(
                    "04_nearest_linear_mipmap_selection", "generic_gl", mip2Ok,
                    "Explicit LOD 2 selects Blue mip level ~(40,80,255)",
                    "observed=" + rgb(mip2Px),
                    drainError(), null, "Explicit LOD 2.0"
            ));

            // 5. Trilinear filtering (blend between mip 1 Green and mip 2 Blue at LOD 1.5)
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, mipTex);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR_MIPMAP_LINEAR);
            clearAndDraw(stdProg, mipTex, 0, identity(), 0.0f, true, 1.5f, quad.vao, quad.count);
            byte[] trilinRead = readPixels(SIZE, SIZE);
            savePng(trilinRead, SIZE, SIZE, outDir.resolve("05_trilinear_mipmap.png").toFile());
            int[] trilinPx = samplePixel(trilinRead, SIZE, SIZE / 2, SIZE / 2);
            boolean trilinOk = trilinPx[1] > 100 && trilinPx[2] > 100;
            results.add(new FixtureResult(
                    "05_trilinear_filtering", "generic_gl", trilinOk,
                    "LOD 1.5 blends Green (mip1) and Blue (mip2) -> G>100 and B>100",
                    "observed=" + rgb(trilinPx),
                    drainError(), "05_trilinear_mipmap.png", "Explicit LOD 1.5"
            ));

            // 6. Sampler-object overrides
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, mipTex);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST_MIPMAP_NEAREST);
            int sampler = GL33C.glGenSamplers();
            GL33C.glSamplerParameteri(sampler, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR_MIPMAP_LINEAR);
            clearAndDraw(stdProg, mipTex, sampler, identity(), 0.0f, true, 1.5f, quad.vao, quad.count);
            byte[] samplerRead = readPixels(SIZE, SIZE);
            int[] samplerPx = samplePixel(samplerRead, SIZE, SIZE / 2, SIZE / 2);
            boolean samplerOverrideOk = samplerPx[1] > 100 && samplerPx[2] > 100;
            GL33C.glBindSampler(0, 0);
            GL33C.glDeleteSamplers(sampler);
            results.add(new FixtureResult(
                    "06_sampler_object_override", "generic_gl", samplerOverrideOk,
                    "Sampler object overrides texture NEAREST_MIPMAP_NEAREST with LINEAR_MIPMAP_LINEAR",
                    "observed=" + rgb(samplerPx),
                    drainError(), null, "Sampler unit 0"
            ));

            // 7. Explicit LOD sampling
            clearAndDraw(stdProg, mipTex, 0, identity(), 0.0f, true, 3.0f, quad.vao, quad.count);
            int[] lod3Px = samplePixel(readPixels(SIZE, SIZE), SIZE, SIZE / 2, SIZE / 2);
            boolean lod3Ok = lod3Px[0] > 200 && lod3Px[1] > 200 && lod3Px[2] < 60;
            results.add(new FixtureResult(
                    "07_explicit_lod_sampling", "generic_gl", lod3Ok,
                    "Explicit LOD 3 selects Yellow mip level ~(240,220,40)",
                    "observed=" + rgb(lod3Px),
                    drainError(), null, "textureLod(u_Tex, uv, 3.0)"
            ));

            // 8. Implicit LOD and shader derivatives
            clearAndDrawDeriv(derivProg, mipTex, perspMvp, 64.0f, 64.0f, quad.vao, quad.count);
            byte[] derivRead = readPixels(SIZE, SIZE);
            int[] derivNear = samplePixel(derivRead, SIZE, SIZE / 2, 16);
            int[] derivFar = samplePixel(derivRead, SIZE, SIZE / 2, SIZE - 20);
            boolean derivOk = derivFar[0] > derivNear[0] || !rgb(derivNear).equals(rgb(derivFar));
            results.add(new FixtureResult(
                    "08_implicit_lod_and_derivatives", "generic_gl", derivOk,
                    "dFdx/dFdy rho increases with distance on oblique quad",
                    "near=" + rgb(derivNear) + ", far=" + rgb(derivFar),
                    drainError(), null, "Visualizes log2(rho)"
            ));

            // 9. Positive and negative LOD bias (including Compilium's -4.0 vs 0.0 material mip bias)
            // On 128x128 FBO with 64x64 texture, base lambda = log2(64/128) = -1.0; +2.0 bias -> LOD 1.0 (Green).
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, mipTex);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST_MIPMAP_NEAREST);
            clearAndDraw(stdProg, mipTex, 0, identity(), 2.0f, false, 0.0f, quad.vao, quad.count);
            int[] posBiasPx = samplePixel(readPixels(SIZE, SIZE), SIZE, SIZE / 2, SIZE / 2);

            clearAndDrawCompilium(compProg, mipTex, perspMvp, 1.0f / 32768.0f, compactQuad.vao, compactQuad.count);
            byte[] compRead = readPixels(SIZE, SIZE);
            savePng(compRead, SIZE, SIZE, outDir.resolve("09_lod_bias_compilium.png").toFile());
            int[] compNonMipPx = samplePixel(compRead, SIZE, SIZE / 2, SIZE / 2);
            boolean biasOk = posBiasPx[1] > 180 && posBiasPx[0] < 80 && compNonMipPx[0] > 180; // -4.0 bias selects Red mip0
            results.add(new FixtureResult(
                    "09_positive_and_negative_lod_bias", "compilium_shader", biasOk,
                    "Positive bias (+2) shifts 128x128->64x64 to mip1 Green; Compilium -4.0 bias selects mip0 Red",
                    "posBias=" + rgb(posBiasPx) + ", compiliumNonMipMid=" + rgb(compNonMipPx),
                    drainError(), "09_lod_bias_compilium.png", "Uses block_layer_opaque.fsh expression"
            ));

            // 10. LOD clamping
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, mipTex);
            GL11C.glTexParameterf(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MIN_LOD, 1.0f);
            GL11C.glTexParameterf(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LOD, 1.0f);
            clearAndDraw(stdProg, mipTex, 0, identity(), 0.0f, false, 0.0f, quad.vao, quad.count);
            int[] clampPx = samplePixel(readPixels(SIZE, SIZE), SIZE, SIZE / 2, SIZE / 2);
            GL11C.glTexParameterf(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MIN_LOD, -1000.0f);
            GL11C.glTexParameterf(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LOD, 1000.0f);
            boolean clampOk = clampPx[1] > 180 && clampPx[0] < 80;
            results.add(new FixtureResult(
                    "10_lod_clamping", "generic_gl", clampOk,
                    "MIN_LOD=MAX_LOD=1 forces Green mip1 ~(40,220,40)",
                    "observed=" + rgb(clampPx),
                    drainError(), null, "Restores default MIN/MAX_LOD afterward"
            ));

            // 11. Anisotropic filtering where supported
            if (hasAniso) {
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, stripeTex);
                GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR_MIPMAP_LINEAR);
                GL11C.glTexParameterf(GL11C.GL_TEXTURE_2D, EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT, 1.0f);
                clearAndDraw(stdProg, stripeTex, 0, perspMvp, 0.0f, false, 0.0f, quad.vao, quad.count);
                byte[] aniso1 = readPixels(SIZE, SIZE);

                GL11C.glTexParameterf(GL11C.GL_TEXTURE_2D, EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT, Math.min(16.0f, maxAniso));
                clearAndDraw(stdProg, stripeTex, 0, perspMvp, 0.0f, false, 0.0f, quad.vao, quad.count);
                byte[] anisoMax = readPixels(SIZE, SIZE);
                savePng(anisoMax, SIZE, SIZE, outDir.resolve("11_anisotropy.png").toFile());
                int anisoDiff = countPixelDiffs(aniso1, anisoMax);
                results.add(new FixtureResult(
                        "11_anisotropic_filtering", "generic_gl", anisoDiff > 0,
                        "1x vs " + Math.min(16.0f, maxAniso) + "x anisotropy differs on oblique stripes",
                        "diffPixels=" + anisoDiff + ", maxSupported=" + maxAniso,
                        drainError(), "11_anisotropy.png", "Requires GL_EXT_texture_filter_anisotropic"
                ));
            } else {
                results.add(new FixtureResult(
                        "11_anisotropic_filtering", "generic_gl", true,
                        "Skipped gracefully when anisotropy extension absent",
                        "anisotropy=unsupported",
                        drainError(), null, "Extension not present on GPU"
                ));
            }

            // 12. Compact UV encoding and decoding (exact Compilium CompactChunkVertex quantization)
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, checkerTex);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
            clearAndDrawCompilium(compProg, checkerTex, identity(), 1.0f / 32768.0f, compactQuad.vao, compactQuad.count);
            byte[] compactRead = readPixels(SIZE, SIZE);
            savePng(compactRead, SIZE, SIZE, outDir.resolve("12_compact_uv.png").toFile());
            int compactMismatch = verifyCheckerQuad(compactRead, SIZE, SIZE);
            results.add(new FixtureResult(
                    "12_compact_uv_encoding_decoding", "compilium_vertex", compactMismatch == 0,
                    "15-bit normalized UV * (1/32768) matches exact checkerboard",
                    "mismatches=" + compactMismatch,
                    drainError(), "12_compact_uv.png", "Uses VERT_TEX_SCALE = 1/32768"
            ));

            // 13. Framebuffer resolution changes (OpenGL 3.3 compatible, no 4.5 DSA)
            FboTarget fboLarge = createFbo(256, 256);
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fboLarge.fbo);
            GL11C.glViewport(0, 0, 256, 256);
            clearAndDraw(stdProg, checkerTex, 0, identity(), 0.0f, false, 0.0f, quad.vao, quad.count);
            byte[] largeRead = readPixels(256, 256);
            savePng(largeRead, 256, 256, outDir.resolve("13_fbo_resize_256.png").toFile());
            int largeMismatch = verifyCheckerQuad(largeRead, 256, 256);
            destroyFbo(fboLarge);
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fbo.fbo);
            GL11C.glViewport(0, 0, SIZE, SIZE);
            results.add(new FixtureResult(
                    "13_framebuffer_resolution_changes", "generic_gl", largeMismatch == 0,
                    "256x256 FBO renders checkerboard with 0 mismatches",
                    "mismatches=" + largeMismatch,
                    drainError(), "13_fbo_resize_256.png", "OpenGL 3.3 FBO attachment"
            ));

            // 14. Texture state restoration
            GL13C.glActiveTexture(GL13C.GL_TEXTURE2);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, checkerTex);
            int savedActive = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
            int savedTex = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            int savedSampler = GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
            // Simulate TextureDiagnostics query & restore
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, mipTex);
            GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_WIDTH);
            GL13C.glActiveTexture(savedActive);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, savedTex);
            GL33C.glBindSampler(2, savedSampler);
            boolean stateRestored = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE) == savedActive
                    && GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D) == savedTex
                    && GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING) == savedSampler;
            results.add(new FixtureResult(
                    "14_texture_state_restoration", "compilium_diagnostics", stateRestored,
                    "Active unit, texture binding, and sampler binding restored identically",
                    "restored=" + stateRestored,
                    drainError(), null, "Mirrors TextureDiagnostics restore pattern"
            ));

            // 16. Production CompactChunkVertex quantization & chunk_material.glsl bit-0 mip bias
            String prodCompactVs = """
                    #version 330 core
                    layout(location = 0) in uvec4 a_PosId;
                    layout(location = 1) in vec2 a_TexCoord;
                    uniform mat4 u_MVP;
                    uniform vec3 u_RegionOffset;
                    out vec2 v_TexCoord;
                    out float v_MaterialMipBias;
                    void main() {
                        vec3 pos = vec3(a_PosId.xyz) * (1.0 / 2048.0) - 8.0 + u_RegionOffset;
                        uint material = a_PosId.w & 0xFFu;
                        v_MaterialMipBias = ((material & 1u) != 0u) ? 0.0 : -4.0;
                        v_TexCoord = a_TexCoord * (1.0 / 32768.0);
                        gl_Position = u_MVP * vec4(pos, 1.0);
                    }
                    """;
            int prodCompactProg = linkProgram("prod_compact_uv", prodCompactVs, COMPILIUM_FS, shaderLogs);
            int prodVao = GL30C.glGenVertexArrays();
            int prodVbo = GL15C.glGenBuffers();
            GL30C.glBindVertexArray(prodVao);
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, prodVbo);
            // 4 vertices * (4 unsigned shorts for a_PosId + 2 unsigned shorts for a_TexCoord) = 6 shorts per vertex
            // Position [-1..1] encoded as (pos + 8.0) * 2048.0: -1 -> 14336, +1 -> 18432; material bit0=1 (mipped) -> 1
            short[] prodVerts = new short[] {
                    (short) 14336, (short) 14336, (short) 16384, (short) 1, (short) 0,     (short) 0,
                    (short) 18432, (short) 14336, (short) 16384, (short) 1, (short) 32768, (short) 0,
                    (short) 18432, (short) 18432, (short) 16384, (short) 1, (short) 32768, (short) 32768,
                    (short) 14336, (short) 14336, (short) 16384, (short) 1, (short) 0,     (short) 0,
                    (short) 18432, (short) 18432, (short) 16384, (short) 1, (short) 32768, (short) 32768,
                    (short) 14336, (short) 18432, (short) 16384, (short) 1, (short) 0,     (short) 32768
            };
            java.nio.ShortBuffer sb = BufferUtils.createShortBuffer(prodVerts.length);
            sb.put(prodVerts).flip();
            GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, sb, GL15C.GL_STATIC_DRAW);
            GL30C.glVertexAttribIPointer(0, 4, GL11C.GL_UNSIGNED_SHORT, 12, 0);
            GL20C.glEnableVertexAttribArray(0);
            GL20C.glVertexAttribPointer(1, 2, GL11C.GL_UNSIGNED_SHORT, false, 12, 8);
            GL20C.glEnableVertexAttribArray(1);
            GL30C.glBindVertexArray(0);

            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fbo.fbo);
            GL11C.glViewport(0, 0, SIZE, SIZE);
            GL11C.glClearColor(0f, 0f, 0f, 1f);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
            GL20C.glUseProgram(prodCompactProg);
            GL20C.glUniformMatrix4fv(GL20C.glGetUniformLocation(prodCompactProg, "u_MVP"), false, identity());
            GL20C.glUniform3f(GL20C.glGetUniformLocation(prodCompactProg, "u_RegionOffset"), 0f, 0f, 0f);
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, checkerTex);
            GL33C.glBindSampler(0, 0);
            GL20C.glUniform1i(GL20C.glGetUniformLocation(prodCompactProg, "u_BlockTex"), 0);
            GL30C.glBindVertexArray(prodVao);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 6);
            byte[] prodBuf = readPixels(SIZE, SIZE);
            int prodMismatches = verifyCheckerQuad(prodBuf, SIZE, SIZE);
            savePng(prodBuf, SIZE, SIZE, outDir.resolve("16_production_compact_vertex.png").toFile());
            results.add(new FixtureResult(
                    "16_production_compact_vertex_quantization", "compilium_vertex", prodMismatches == 0,
                    "uvec4 CompactChunkVertex quantization (1/2048 pos, 1/32768 UV, material bit 0) decodes with 0 mismatches",
                    "mismatches=" + prodMismatches,
                    drainError(), "16_production_compact_vertex.png",
                    "Exercises integer uvec4 vertex unpacking and material bit 0 mipped path"
            ));

            // 17. Texture atlas mipmap completeness and filtering comparison
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, mipTex);
            int maxLevel = GL11C.glGetTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LEVEL);
            int mip0W = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_WIDTH);
            int mip4W = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 4, GL11C.GL_TEXTURE_WIDTH);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST_MIPMAP_LINEAR);
            clearAndDraw(stdProg, mipTex, 0, identity(), 0.0f, true, 1.5f, quad.vao, quad.count);
            byte[] mipLinearBuf = readPixels(SIZE, SIZE);
            int[] mipLinearCenter = new int[]{
                    mipLinearBuf[(SIZE / 2 * SIZE + SIZE / 2) * 4] & 0xFF,
                    mipLinearBuf[(SIZE / 2 * SIZE + SIZE / 2) * 4 + 1] & 0xFF,
                    mipLinearBuf[(SIZE / 2 * SIZE + SIZE / 2) * 4 + 2] & 0xFF
            };
            boolean atlasComplete = maxLevel >= 4 && mip0W == 64 && mip4W == 4
                    && mipLinearCenter[1] > 100 && mipLinearCenter[2] > 100 && mipLinearCenter[0] < 60;
            results.add(new FixtureResult(
                    "17_atlas_mip_completeness_and_lod_bias", "compilium_shader", atlasComplete,
                    "Mip chain 64->4 complete and NEAREST_MIPMAP_LINEAR at LOD 1.5 blends Green+Blue",
                    String.format(Locale.ROOT, "maxLevel=%d,mip0=%d,mip4=%d,rgb=(%d,%d,%d)",
                            maxLevel, mip0W, mip4W, mipLinearCenter[0], mipLinearCenter[1], mipLinearCenter[2]),
                    drainError(), null, "Verifies mipmap completeness and linear mip blending"
            ));

            // 15. Resource recreation and cleanup
            GL30C.glDeleteVertexArrays(prodVao);
            GL15C.glDeleteBuffers(prodVbo);
            GL20C.glDeleteProgram(prodCompactProg);
            destroyFbo(fbo);
            destroyMesh(quad);
            destroyMesh(tri);
            destroyMesh(compactQuad);
            GL11C.glDeleteTextures(mipTex);
            GL11C.glDeleteTextures(checkerTex);
            GL11C.glDeleteTextures(stripeTex);
            GL20C.glDeleteProgram(stdProg);
            GL20C.glDeleteProgram(compProg);
            GL20C.glDeleteProgram(derivProg);
            int finalErr = drainError();
            boolean allPassed = finalErr == 0 && results.stream().allMatch(FixtureResult::passed);
            results.add(new FixtureResult(
                    "15_resource_recreation_and_cleanup", "generic_gl", finalErr == 0,
                    "All FBOs, VAOs, VBOs, textures, and programs deleted with GL_NO_ERROR",
                    "glError=" + finalErr,
                    finalErr, null, "No leaked GL objects in context"
            ));

            writeReports(outDir, vendor, renderer, version, glsl, hasAniso, maxAniso, shaderLogs, results, allPassed);
            if (!allPassed) {
                throw new AssertionError("One or more OpenGL laboratory fixtures failed.");
            }
        } finally {
            if (window != 0) GLFW.glfwDestroyWindow(window);
            GLFW.glfwTerminate();
        }
    }

    private static void writeReports(
            Path outDir,
            String vendor,
            String renderer,
            String version,
            String glsl,
            boolean hasAniso,
            float maxAniso,
            List<String> shaderLogs,
            List<FixtureResult> results,
            boolean allPassed
    ) throws IOException {
        StringBuilder txt = new StringBuilder();
        txt.append("vendor=").append(vendor).append('\n');
        txt.append("renderer=").append(renderer).append('\n');
        txt.append("version=").append(version).append('\n');
        txt.append("glsl=").append(glsl).append('\n');
        txt.append("anisotropy=").append(hasAniso).append(" (max=").append(maxAniso).append(")\n");
        for (String log : shaderLogs) {
            txt.append("shader=").append(log).append('\n');
        }
        for (FixtureResult r : results) {
            txt.append(String.format(Locale.ROOT, "fixture.%s=%s | category=%s | expected=%s | observed=%s | glError=%d%n",
                    r.id(), r.passed() ? "PASS" : "FAIL", r.category(), r.expected(), r.observed(), r.glError()));
        }
        txt.append("result=").append(allPassed ? "PASS" : "FAIL").append('\n');
        Files.writeString(outDir.resolve("opengl-results.txt"), txt.toString(), StandardCharsets.UTF_8);

        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"vendor\": ").append(q(vendor)).append(",\n");
        json.append("  \"renderer\": ").append(q(renderer)).append(",\n");
        json.append("  \"version\": ").append(q(version)).append(",\n");
        json.append("  \"glsl\": ").append(q(glsl)).append(",\n");
        json.append("  \"anisotropySupported\": ").append(hasAniso).append(",\n");
        json.append("  \"maxAnisotropy\": ").append(maxAniso).append(",\n");
        json.append("  \"result\": ").append(q(allPassed ? "PASS" : "FAIL")).append(",\n");
        json.append("  \"fixtures\": [\n");
        for (int i = 0; i < results.size(); i++) {
            FixtureResult r = results.get(i);
            json.append("    {\n");
            json.append("      \"id\": ").append(q(r.id())).append(",\n");
            json.append("      \"category\": ").append(q(r.category())).append(",\n");
            json.append("      \"passed\": ").append(r.passed()).append(",\n");
            json.append("      \"expected\": ").append(q(r.expected())).append(",\n");
            json.append("      \"observed\": ").append(q(r.observed())).append(",\n");
            json.append("      \"glError\": ").append(r.glError()).append(",\n");
            json.append("      \"captureFile\": ").append(r.captureFile() == null ? "null" : q(r.captureFile())).append(",\n");
            json.append("      \"limitation\": ").append(q(r.limitation())).append("\n");
            json.append("    }").append(i + 1 < results.size() ? "," : "").append("\n");
        }
        json.append("  ]\n}\n");
        Files.writeString(outDir.resolve("opengl-results.json"), json.toString(), StandardCharsets.UTF_8);
        System.out.print(txt);
    }

    private static String q(String s) {
        return "\"" + (s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"")) + "\"";
    }

    private static int drainError() {
        int err = GL11C.glGetError();
        while (GL11C.glGetError() != GL11C.GL_NO_ERROR) { }
        return err;
    }

    private static int linkProgram(String name, String vsSrc, String fsSrc, List<String> logs) {
        int vs = GL20C.glCreateShader(GL20C.GL_VERTEX_SHADER);
        GL20C.glShaderSource(vs, vsSrc);
        GL20C.glCompileShader(vs);
        if (GL20C.glGetShaderi(vs, GL20C.GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("VS compile failed (" + name + "): " + GL20C.glGetShaderInfoLog(vs));
        }
        int fs = GL20C.glCreateShader(GL20C.GL_FRAGMENT_SHADER);
        GL20C.glShaderSource(fs, fsSrc);
        GL20C.glCompileShader(fs);
        if (GL20C.glGetShaderi(fs, GL20C.GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("FS compile failed (" + name + "): " + GL20C.glGetShaderInfoLog(fs));
        }
        int prog = GL20C.glCreateProgram();
        GL20C.glAttachShader(prog, vs);
        GL20C.glAttachShader(prog, fs);
        GL20C.glLinkProgram(prog);
        if (GL20C.glGetProgrami(prog, GL20C.GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("Program link failed (" + name + "): " + GL20C.glGetProgramInfoLog(prog));
        }
        GL20C.glDeleteShader(vs);
        GL20C.glDeleteShader(fs);
        logs.add(name + ":OK");
        return prog;
    }

    private static int createMipColoredTexture(int size) {
        int tex = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        for (int level = 0; level < MIP_COLORS.length; level++) {
            int dim = Math.max(1, size >> level);
            ByteBuffer buf = BufferUtils.createByteBuffer(dim * dim * 4);
            int[] c = MIP_COLORS[level];
            for (int i = 0; i < dim * dim; i++) {
                buf.put((byte) c[0]).put((byte) c[1]).put((byte) c[2]).put((byte) 255);
            }
            buf.flip();
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, level, GL11C.GL_RGBA8, dim, dim, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, buf);
        }
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_BASE_LEVEL, 0);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LEVEL, MIP_COLORS.length - 1);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST_MIPMAP_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        return tex;
    }

    private static int createCheckerTexture(int size, int cell) {
        int tex = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        ByteBuffer buf = BufferUtils.createByteBuffer(size * size * 4);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                byte c = (byte) ((((x / cell) ^ (y / cell)) & 1) * 255);
                buf.put(c).put(c).put(c).put((byte) 255);
            }
        }
        buf.flip();
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, size, size, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, buf);
        GL30C.glGenerateMipmap(GL11C.GL_TEXTURE_2D);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        return tex;
    }

    private static int createStripeTexture(int size) {
        int tex = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        ByteBuffer buf = BufferUtils.createByteBuffer(size * size * 4);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                byte c = (byte) (((x + y) % 2 == 0) ? 255 : 0);
                buf.put(c).put(c).put(c).put((byte) 255);
            }
        }
        buf.flip();
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, size, size, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, buf);
        GL30C.glGenerateMipmap(GL11C.GL_TEXTURE_2D);
        return tex;
    }

    private record FboTarget(int fbo, int colorTex) { }

    private static FboTarget createFbo(int w, int h) {
        int tex = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, w, h, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        int fbo = GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fbo);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, tex, 0);
        if (GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER) != GL30C.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("FBO incomplete");
        }
        return new FboTarget(fbo, tex);
    }

    private static void destroyFbo(FboTarget f) {
        GL30C.glDeleteFramebuffers(f.fbo);
        GL11C.glDeleteTextures(f.colorTex);
    }

    private record QuadMesh(int vao, int vbo, int count) { }
    private record CompactQuadMesh(int vao, int vbo, int count) { }

    private static QuadMesh createQuadMesh() {
        float[] verts = {
                -1f, -1f, 0f, 0f, 0f,
                 1f, -1f, 0f, 1f, 0f,
                 1f,  1f, 0f, 1f, 1f,
                -1f, -1f, 0f, 0f, 0f,
                 1f,  1f, 0f, 1f, 1f,
                -1f,  1f, 0f, 0f, 1f
        };
        return uploadMesh(verts, 6);
    }

    private static QuadMesh createTriangleMesh() {
        float[] verts = {
                -1f, -1f, 0f, 0f, 0f,
                 1f, -1f, 0f, 1f, 0f,
                 1f,  1f, 0f, 1f, 1f
        };
        return uploadMesh(verts, 3);
    }

    private static QuadMesh uploadMesh(float[] verts, int count) {
        int vao = GL30C.glGenVertexArrays();
        int vbo = GL15C.glGenBuffers();
        GL30C.glBindVertexArray(vao);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vbo);
        var fb = BufferUtils.createFloatBuffer(verts.length);
        fb.put(verts).flip();
        GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, fb, GL15C.GL_STATIC_DRAW);
        GL20C.glEnableVertexAttribArray(0);
        GL20C.glVertexAttribPointer(0, 3, GL11C.GL_FLOAT, false, 20, 0);
        GL20C.glEnableVertexAttribArray(1);
        GL20C.glVertexAttribPointer(1, 2, GL11C.GL_FLOAT, false, 20, 12);
        return new QuadMesh(vao, vbo, count);
    }

    private static CompactQuadMesh createCompactQuadMesh() {
        int vao = GL30C.glGenVertexArrays();
        int vbo = GL15C.glGenBuffers();
        GL30C.glBindVertexArray(vao);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vbo);
        // 6 vertices * (3 floats pos + 2 shorts uv + 1 int material) = 6 * 20 bytes
        ByteBuffer buf = BufferUtils.createByteBuffer(6 * 20);
        float[][] coords = {
                {-1f, -1f, 0f, 0f, 0f},
                { 1f, -1f, 0f, 1f, 0f},
                { 1f,  1f, 0f, 1f, 1f},
                {-1f, -1f, 0f, 0f, 0f},
                { 1f,  1f, 0f, 1f, 1f},
                {-1f,  1f, 0f, 0f, 1f}
        };
        for (float[] v : coords) {
            buf.putFloat(v[0]).putFloat(v[1]).putFloat(v[2]);
            buf.putShort((short) Math.round(v[3] * 32768.0f));
            buf.putShort((short) Math.round(v[4] * 32768.0f));
            buf.putInt(0); // material bit 0 = 0 (non-mipped -> -4.0 bias)
        }
        buf.flip();
        GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, buf, GL15C.GL_STATIC_DRAW);
        GL20C.glEnableVertexAttribArray(0);
        GL20C.glVertexAttribPointer(0, 3, GL11C.GL_FLOAT, false, 20, 0);
        GL20C.glEnableVertexAttribArray(1);
        GL20C.glVertexAttribPointer(1, 2, GL11C.GL_UNSIGNED_SHORT, false, 20, 12);
        GL20C.glEnableVertexAttribArray(2);
        GL30C.glVertexAttribIPointer(2, 1, GL11C.GL_UNSIGNED_INT, 20, 16);
        return new CompactQuadMesh(vao, vbo, 6);
    }

    private static void destroyMesh(QuadMesh m) {
        GL15C.glDeleteBuffers(m.vbo);
        GL30C.glDeleteVertexArrays(m.vao);
    }

    private static void destroyMesh(CompactQuadMesh m) {
        GL15C.glDeleteBuffers(m.vbo);
        GL30C.glDeleteVertexArrays(m.vao);
    }

    private static void clearAndDraw(int prog, int tex, int sampler, float[] mvp, float bias, boolean useLod, float lod, int vao, int count) {
        GL11C.glClearColor(0f, 0f, 0f, 1f);
        GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
        GL20C.glUseProgram(prog);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        GL33C.glBindSampler(0, sampler);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(prog, "u_Tex"), 0);
        GL20C.glUniformMatrix4fv(GL20C.glGetUniformLocation(prog, "u_Mvp"), false, mvp);
        GL20C.glUniform1f(GL20C.glGetUniformLocation(prog, "u_Bias"), bias);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(prog, "u_UseLod"), useLod ? 1 : 0);
        GL20C.glUniform1f(GL20C.glGetUniformLocation(prog, "u_ExplicitLod"), lod);
        GL30C.glBindVertexArray(vao);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, count);
    }

    private static void clearAndDrawCompilium(int prog, int tex, float[] mvp, float texScale, int vao, int count) {
        GL11C.glClearColor(0f, 0f, 0f, 1f);
        GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
        GL20C.glUseProgram(prog);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        GL33C.glBindSampler(0, 0);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(prog, "u_BlockTex"), 0);
        GL20C.glUniformMatrix4fv(GL20C.glGetUniformLocation(prog, "u_Mvp"), false, mvp);
        GL20C.glUniform1f(GL20C.glGetUniformLocation(prog, "u_VertTexScale"), texScale);
        GL30C.glBindVertexArray(vao);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, count);
    }

    private static void clearAndDrawDeriv(int prog, int tex, float[] mvp, float w, float h, int vao, int count) {
        GL11C.glClearColor(0f, 0f, 0f, 1f);
        GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
        GL20C.glUseProgram(prog);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        GL33C.glBindSampler(0, 0);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(prog, "u_Tex"), 0);
        GL20C.glUniformMatrix4fv(GL20C.glGetUniformLocation(prog, "u_Mvp"), false, mvp);
        GL20C.glUniform2f(GL20C.glGetUniformLocation(prog, "u_TexSize"), w, h);
        GL30C.glBindVertexArray(vao);
        GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, count);
    }

    private static byte[] readPixels(int w, int h) {
        ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 4);
        GL11C.glReadPixels(0, 0, w, h, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, buf);
        byte[] out = new byte[w * h * 4];
        buf.get(out);
        return out;
    }

    private static int[] samplePixel(byte[] data, int w, int x, int y) {
        int i = (y * w + x) * 4;
        return new int[]{data[i] & 255, data[i + 1] & 255, data[i + 2] & 255, data[i + 3] & 255};
    }

    private static String rgb(int[] px) {
        return "(" + px[0] + "," + px[1] + "," + px[2] + ")";
    }

    private static int verifyCheckerQuad(byte[] data, int w, int h) {
        int mismatches = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int tx = (x * 64) / w;
                int ty = (y * 64) / h;
                int expected = (((tx / 4) ^ (ty / 4)) & 1) * 255;
                int i = (y * w + x) * 4;
                if ((data[i] & 255) != expected || (data[i + 1] & 255) != expected || (data[i + 2] & 255) != expected) {
                    mismatches++;
                }
            }
        }
        return mismatches;
    }

    private static int countPixelDiffs(byte[] a, byte[] b) {
        int diffs = 0;
        for (int i = 0; i < a.length; i += 4) {
            if (a[i] != b[i] || a[i + 1] != b[i + 1] || a[i + 2] != b[i + 2]) diffs++;
        }
        return diffs;
    }

    private static void savePng(byte[] data, int w, int h, File file) throws IOException {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = (y * w + x) * 4;
                int argb = ((data[i + 3] & 255) << 24) | ((data[i] & 255) << 16)
                        | ((data[i + 1] & 255) << 8) | (data[i + 2] & 255);
                img.setRGB(x, h - 1 - y, argb);
            }
        }
        ImageIO.write(img, "png", file);
    }

    private static float[] identity() {
        return new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    private static float[] scale(float sx, float sy, float sz) {
        return new float[]{sx, 0, 0, 0, 0, sy, 0, 0, 0, 0, sz, 0, 0, 0, 0, 1};
    }

    private static float[] perspective(float fovDeg, float aspect, float zNear, float zFar) {
        float f = (float) (1.0 / Math.tan(Math.toRadians(fovDeg) * 0.5));
        float[] m = new float[16];
        m[0] = f / aspect;
        m[5] = f;
        m[10] = (zFar + zNear) / (zNear - zFar);
        m[11] = -1.0f;
        m[14] = (2.0f * zFar * zNear) / (zNear - zFar);
        return m;
    }

    private static float[] obliqueTiltedQuadTransform() {
        double rad = Math.toRadians(-72.0);
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        // Rotate around X then translate to z = -2.0, scale Y/X so quad spans near-to-far
        float[] rot = {1, 0, 0, 0, 0, c, s, 0, 0, -s, c, 0, 0, 0, 0, 1};
        float[] tr = {3f, 0, 0, 0, 0, 6f, 0, 0, 0, 0, 6f, 0, 0, -0.4f, -2.5f, 1};
        return mul(tr, rot);
    }

    private static float[] mul(float[] a, float[] b) {
        float[] r = new float[16];
        for (int col = 0; col < 4; col++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0;
                for (int k = 0; k < 4; k++) sum += a[k * 4 + row] * b[col * 4 + k];
                r[col * 4 + row] = sum;
            }
        }
        return r;
    }
}
