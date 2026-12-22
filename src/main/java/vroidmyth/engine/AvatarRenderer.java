package vroidmyth.engine;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.GL30;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.BufferUtils;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws avatars into transparent textures. Talks to OpenGL directly and puts back every piece of state it
 * touches, because it runs in the middle of the game's own drawing. GL thread only.
 */
public final class AvatarRenderer {
    /** GL 3.2 guarantees room for 85 bones of three vec4; larger skins are split. */
    private static final int MAX_BONES = 72, STRIDE = 16;

    /** The finished picture, bottom row first. */
    public static final class Target {
        /** Colour premultiplied by alpha. */
        public int texture;
        public int width, height;
        /** The same picture with plain alpha, which is what the game's own images and shaders use. */
        public com.badlogic.gdx.graphics.Texture image;
        private int fbo, depth, imageFbo;
    }

    private static final class Batch {
        VrmModel.Primitive prim;
        VrmModel.Material mat;
        int vbo, ibo, vao, indices;
        int[] palette, source;
        float[] data;
        boolean moved;
    }

    private static final class Mesh {
        final List<Batch> batches = new ArrayList<>();
        int[] textures;
    }

    private final Map<VrmModel, Mesh> meshes = new IdentityHashMap<>();
    private final Map<String, Integer> uniforms = new HashMap<>();
    private int program, white, resolve, triangle, triangleVao, card, cardVbo, cardVao;
    private boolean core;
    private final IntBuffer ints = BufferUtils.newIntBuffer(16);
    private final ByteBuffer bools = BufferUtils.newByteBuffer(16);
    private final FloatBuffer floats = BufferUtils.newFloatBuffer(16);
    private final FloatBuffer bones = BufferUtils.newFloatBuffer(MAX_BONES * 12);
    private final Matrix4 skin = new Matrix4(), view = new Matrix4(), proj = new Matrix4(), tmp = new Matrix4();
    private final Vector3 light = new Vector3();

    /** Divides by alpha, and spreads edge colours one pixel outwards so that smooth scaling shows no dark rim. */
    private void resolve(Target t) {
        gl().glBindFramebuffer(GL20.GL_FRAMEBUFFER, t.imageFbo);
        gl().glDisable(GL20.GL_BLEND);
        gl().glDisable(GL20.GL_DEPTH_TEST);
        gl().glDisable(GL20.GL_CULL_FACE);
        gl().glUseProgram(resolve);
        gl().glUniform1i(gl().glGetUniformLocation(resolve, "u_tex"), 0);
        gl().glUniform2f(gl().glGetUniformLocation(resolve, "u_px"), 1f / t.width, 1f / t.height);
        if (core) Gdx.gl30.glBindVertexArray(triangleVao);
        else for (int i = 1; i < 5; i++) gl().glDisableVertexAttribArray(i);
        gl().glBindBuffer(GL20.GL_ARRAY_BUFFER, triangle);
        gl().glEnableVertexAttribArray(0);
        gl().glVertexAttribPointer(0, 2, GL20.GL_FLOAT, false, 8, 0);
        gl().glDrawArrays(GL20.GL_TRIANGLES, 0, 3);
    }

    private static final String RESOLVE_VERTEX = "ATTR vec2 a_pos;\nVARY vec2 v_uv;\nvoid main() { v_uv = a_pos * 0.5 + 0.5; gl_Position = vec4(a_pos, 0.0, 1.0); }\n";
    private static final String RESOLVE_FRAGMENT = "uniform sampler2D u_tex;\nuniform vec2 u_px;\nVARY vec2 v_uv;\nvoid main() {\n vec4 c = TEX(u_tex, v_uv);\n"
            + " vec4 s = c;\n if (c.a < 0.004) s = TEX(u_tex, v_uv + vec2(u_px.x, 0.0)) + TEX(u_tex, v_uv - vec2(u_px.x, 0.0))\n"
            + "  + TEX(u_tex, v_uv + vec2(0.0, u_px.y)) + TEX(u_tex, v_uv - vec2(0.0, u_px.y));\n"
            + " OUT = vec4(s.rgb / max(s.a, 0.004), c.a);\n}\n";
    private static final String CARD_VERTEX = "uniform mat4 u_viewProj;\nATTR vec3 a_pos;\nATTR vec2 a_uv;\nVARY vec2 v_uv;\nvoid main() { v_uv = a_uv; gl_Position = u_viewProj * vec4(a_pos, 1.0); }\n";
    private static final String CARD_FRAGMENT = "uniform sampler2D u_tex;\nVARY vec2 v_uv;\nvoid main() {\n vec4 c = TEX(u_tex, v_uv);\n if (c.a < 0.1) discard;\n OUT = c;\n}\n";
    private static final String VERTEX = "uniform mat4 u_viewProj;\nuniform vec4 u_bones[" + MAX_BONES * 3 + "];\nuniform float u_outline;\n"
            + "ATTR vec3 a_pos;\nATTR vec3 a_nor;\nATTR vec2 a_uv;\nATTR vec4 a_joints;\nATTR vec4 a_weights;\nVARY vec3 v_nor;\nVARY vec2 v_uv;\n"
            + "void main() {\n vec4 r0 = vec4(0.0), r1 = vec4(0.0), r2 = vec4(0.0);\n for (int i = 0; i < 4; i++) {\n"
            + "  int j = int(a_joints[i] + 0.5) * 3; float w = a_weights[i];\n"
            + "  r0 += u_bones[j] * w; r1 += u_bones[j + 1] * w; r2 += u_bones[j + 2] * w;\n }\n"
            + " vec4 p = vec4(a_pos, 1.0);\n vec3 world = vec3(dot(r0, p), dot(r1, p), dot(r2, p));\n"
            + " v_nor = normalize(vec3(dot(r0.xyz, a_nor), dot(r1.xyz, a_nor), dot(r2.xyz, a_nor)) + vec3(1e-9));\n"
            + " v_uv = a_uv;\n gl_Position = u_viewProj * vec4(world + v_nor * u_outline, 1.0);\n}\n";
    // MToon's two-tone shading: lit and shade colours with a sharp, adjustable border.
    private static final String FRAGMENT = "uniform sampler2D u_tex;\nuniform sampler2D u_shadeTex;\nuniform vec4 u_color;\nuniform vec3 u_shade;\n"
            + "uniform vec3 u_outlineColor;\nuniform vec3 u_light;\nuniform float u_shift;\nuniform float u_toony;\nuniform float u_cutoff;\nuniform float u_isOutline;\n"
            + "VARY vec3 v_nor;\nVARY vec2 v_uv;\nvoid main() {\n vec4 t = TEX(u_tex, v_uv);\n float a = t.a * u_color.a;\n"
            + " if (a < u_cutoff) discard;\n if (u_cutoff == -1.0) a = 1.0; else if (u_cutoff >= 0.0) a = 1.0;\n"
            + " vec3 lit = pow(t.rgb, vec3(2.2)) * u_color.rgb;\n vec3 dark = pow(TEX(u_shadeTex, v_uv).rgb, vec3(2.2)) * u_shade;\n"
            + " vec3 n = normalize(v_nor) * (gl_FrontFacing ? 1.0 : -1.0);\n float s = dot(n, u_light) + u_shift;\n"
            + " s = clamp((s + 1.0 - u_toony) / max(2.0 * (1.0 - u_toony), 1e-4), 0.0, 1.0);\n vec3 c = mix(dark, lit, s);\n"
            + " if (u_isOutline > 0.5) c = u_outlineColor * mix(vec3(1.0), c, 0.5);\n"
            + " OUT = vec4(pow(c, vec3(1.0 / 2.2)), a);\n}\n";

    private static GL20 gl() {
        return Gdx.gl20;
    }

    private int program(String vertex, String fragment, String... attrs) {
        String head = core ? "#version 150\n" : "#version 120\n";
        String vs = head + (core ? "#define ATTR in\n#define VARY out\n" : "#define ATTR attribute\n#define VARY varying\n") + vertex;
        String fs = head + (core ? "#define VARY in\n#define TEX texture\nout vec4 o_color;\n#define OUT o_color\n"
                : "#define VARY varying\n#define TEX texture2D\n#define OUT gl_FragColor\n") + fragment;
        int p = gl().glCreateProgram(), v = shader(GL20.GL_VERTEX_SHADER, vs), f = shader(GL20.GL_FRAGMENT_SHADER, fs);
        gl().glAttachShader(p, v);
        gl().glAttachShader(p, f);
        for (int i = 0; i < attrs.length; i++) gl().glBindAttribLocation(p, i, attrs[i]);
        gl().glLinkProgram(p);
        ints.clear();
        gl().glGetProgramiv(p, GL20.GL_LINK_STATUS, ints);
        if (ints.get(0) == 0) throw new IllegalStateException("Avatar shader: " + gl().glGetProgramInfoLog(p));
        gl().glDeleteShader(v);
        gl().glDeleteShader(f);
        return p;
    }

    private void init() {
        if (program != 0) return;
        String version = String.valueOf(gl().glGetString(GL20.GL_VERSION));
        core = Gdx.gl30 != null && !version.startsWith("2.") && !version.startsWith("1.");
        program = program(VERTEX, FRAGMENT, "a_pos", "a_nor", "a_uv", "a_joints", "a_weights");
        resolve = program(RESOLVE_VERTEX, RESOLVE_FRAGMENT, "a_pos");
        FloatBuffer corners = BufferUtils.newFloatBuffer(6);
        corners.put(new float[]{-1, -1, 3, -1, -1, 3});
        ((java.nio.Buffer) corners).flip();
        triangle = gl().glGenBuffer();
        gl().glBindBuffer(GL20.GL_ARRAY_BUFFER, triangle);
        gl().glBufferData(GL20.GL_ARRAY_BUFFER, 24, corners, GL20.GL_STATIC_DRAW);
        card = program(CARD_VERTEX, CARD_FRAGMENT, "a_pos", "a_uv");
        cardVbo = gl().glGenBuffer();
        if (core) {
            ints.clear();
            Gdx.gl30.glGenVertexArrays(1, ints);
            triangleVao = ints.get(0);
            ints.clear();
            Gdx.gl30.glGenVertexArrays(1, ints);
            cardVao = ints.get(0);
        }
        Pixmap w = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        w.setColor(1, 1, 1, 1);
        w.fill();
        white = texture(w);
        w.dispose();
    }

    private int shader(int type, String src) {
        int s = gl().glCreateShader(type);
        gl().glShaderSource(s, src);
        gl().glCompileShader(s);
        ints.clear();
        gl().glGetShaderiv(s, GL20.GL_COMPILE_STATUS, ints);
        if (ints.get(0) == 0) throw new IllegalStateException("Avatar shader: " + gl().glGetShaderInfoLog(s));
        return s;
    }

    private int uniform(String name) {
        Integer u = uniforms.get(name);
        if (u == null) uniforms.put(name, u = gl().glGetUniformLocation(program, name));
        return u;
    }

    private static int texture(Pixmap p) {
        if (p.getFormat() != Pixmap.Format.RGBA8888 && p.getFormat() != Pixmap.Format.RGB888) { // greyscale is gone from modern OpenGL
            Pixmap c = new Pixmap(p.getWidth(), p.getHeight(), Pixmap.Format.RGBA8888);
            c.setBlending(Pixmap.Blending.None);
            c.drawPixmap(p, 0, 0);
            int t = texture(c);
            c.dispose();
            return t;
        }
        int t = gl().glGenTexture();
        gl().glBindTexture(GL20.GL_TEXTURE_2D, t);
        gl().glPixelStorei(GL20.GL_UNPACK_ALIGNMENT, 1);
        gl().glTexImage2D(GL20.GL_TEXTURE_2D, 0, p.getGLInternalFormat(), p.getWidth(), p.getHeight(), 0, p.getGLFormat(), p.getGLType(), p.getPixels());
        gl().glGenerateMipmap(GL20.GL_TEXTURE_2D);
        filter(GL20.GL_LINEAR_MIPMAP_LINEAR, GL20.GL_REPEAT);
        return t;
    }

    private static void filter(int min, int wrap) {
        gl().glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MIN_FILTER, min);
        gl().glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_MAG_FILTER, GL20.GL_LINEAR);
        gl().glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_S, wrap);
        gl().glTexParameteri(GL20.GL_TEXTURE_2D, GL20.GL_TEXTURE_WRAP_T, wrap);
    }

    private Mesh mesh(VrmModel model) {
        Mesh m = meshes.get(model);
        if (m != null) return m;
        m = new Mesh();
        m.textures = new int[model.textures.length];
        boolean[] need = new boolean[m.textures.length];
        for (VrmModel.Material mat : model.materials) {
            if (mat.texture >= 0) need[mat.texture] = true;
            if (mat.shadeTexture >= 0) need[mat.shadeTexture] = true;
        }
        Map<byte[], Integer> shared = new IdentityHashMap<>();
        for (int i = 0; i < m.textures.length; i++) {
            m.textures[i] = white;
            byte[] d = model.textures[i];
            if (d == null || !need[i]) continue;
            if (!shared.containsKey(d)) {
                Pixmap p = new Pixmap(d, 0, d.length), rgba = p;
                if (p.getFormat() != Pixmap.Format.RGBA8888) {
                    rgba = new Pixmap(p.getWidth(), p.getHeight(), Pixmap.Format.RGBA8888);
                    rgba.setBlending(Pixmap.Blending.None);
                    rgba.drawPixmap(p, 0, 0);
                    p.dispose();
                }
                shared.put(d, texture(rgba));
                rgba.dispose();
            }
            m.textures[i] = shared.get(d);
        }
        java.util.Arrays.fill(model.textures, null); // on the graphics card now
        for (VrmModel.Primitive p : model.primitives) split(p, model, m);
        m.batches.sort((a, b) -> a.mat.blend != b.mat.blend ? (a.mat.blend ? 1 : -1) : Integer.compare(a.mat.order, b.mat.order));
        meshes.put(model, m);
        return m;
    }

    /** Cuts a primitive into batches whose triangles use at most MAX_BONES joints. */
    private void split(VrmModel.Primitive p, VrmModel model, Mesh out) {
        int at = 0;
        while (at < p.indices.length) {
            Map<Integer, Integer> palette = new HashMap<>(), verts = new HashMap<>();
            List<Integer> idx = new ArrayList<>(), src = new ArrayList<>();
            for (; at + 2 < p.indices.length; at += 3) {
                java.util.Set<Integer> add = new java.util.HashSet<>();
                for (int k = 0; k < 3; k++) for (int w = 0; w < 4; w++) {
                    int j = p.skin < 0 ? 0 : p.joints[p.indices[at + k] * 4 + w];
                    if ((p.skin < 0 || p.weights[p.indices[at + k] * 4 + w] > 0) && !palette.containsKey(j)) add.add(j);
                }
                if (palette.size() + add.size() > MAX_BONES) break;
                for (int j : add) palette.put(j, palette.size());
                for (int k = 0; k < 3; k++) {
                    int vi = p.indices[at + k];
                    Integer n = verts.get(vi);
                    if (n == null) {
                        verts.put(vi, n = src.size());
                        src.add(vi);
                    }
                    idx.add(n);
                }
            }
            if (idx.isEmpty()) return;
            Batch b = new Batch();
            b.prim = p;
            b.mat = model.materials[p.material];
            b.palette = new int[palette.size()];
            for (Map.Entry<Integer, Integer> e : palette.entrySet()) b.palette[e.getValue()] = e.getKey();
            b.source = new int[src.size()];
            b.data = new float[src.size() * STRIDE];
            for (int i = 0; i < b.source.length; i++) {
                int vi = b.source[i] = src.get(i), o = i * STRIDE;
                System.arraycopy(p.pos, vi * 3, b.data, o, 3);
                System.arraycopy(p.nor, vi * 3, b.data, o + 3, 3);
                System.arraycopy(p.uv, vi * 2, b.data, o + 6, 2);
                if (p.skin < 0) {
                    b.data[o + 12] = 1;
                    continue;
                }
                float sum = 0;
                for (int w = 0; w < 4; w++) sum += p.weights[vi * 4 + w];
                for (int w = 0; w < 4; w++) {
                    float weight = p.weights[vi * 4 + w];
                    if (weight <= 0) continue;
                    b.data[o + 8 + w] = palette.get(p.joints[vi * 4 + w]);
                    b.data[o + 12 + w] = weight / sum;
                }
            }
            b.indices = idx.size();
            if (core) {
                ints.clear();
                Gdx.gl30.glGenVertexArrays(1, ints);
                b.vao = ints.get(0);
                Gdx.gl30.glBindVertexArray(b.vao);
            }
            b.vbo = gl().glGenBuffer();
            upload(b);
            b.ibo = gl().glGenBuffer();
            IntBuffer ib = BufferUtils.newIntBuffer(b.indices);
            for (int i : idx) ib.put(i);
            ((java.nio.Buffer) ib).flip();
            gl().glBindBuffer(GL20.GL_ELEMENT_ARRAY_BUFFER, b.ibo);
            gl().glBufferData(GL20.GL_ELEMENT_ARRAY_BUFFER, b.indices * 4, ib, GL20.GL_STATIC_DRAW);
            if (core) attributes(b);
            out.batches.add(b);
        }
    }

    private static void upload(Batch b) {
        FloatBuffer fb = BufferUtils.newFloatBuffer(b.data.length);
        fb.put(b.data);
        ((java.nio.Buffer) fb).flip();
        gl().glBindBuffer(GL20.GL_ARRAY_BUFFER, b.vbo);
        gl().glBufferData(GL20.GL_ARRAY_BUFFER, b.data.length * 4, fb, b.prim.morphs.isEmpty() ? GL20.GL_STATIC_DRAW : GL20.GL_DYNAMIC_DRAW);
    }

    private static void attributes(Batch b) {
        int[] size = {3, 3, 2, 4, 4};
        gl().glBindBuffer(GL20.GL_ARRAY_BUFFER, b.vbo);
        for (int i = 0, off = 0; i < size.length; off += size[i++] * 4) {
            gl().glEnableVertexAttribArray(i);
            gl().glVertexAttribPointer(i, size[i], GL20.GL_FLOAT, false, STRIDE * 4, off);
        }
    }

    /** Applies the avatar's facial expression. Rewritten per draw, since heroes can share a model. */
    private void morph(Batch b, Avatar a) {
        VrmModel.Primitive p = b.prim;
        if (p.morphs.isEmpty()) return;
        Map<Integer, Float> weights = new HashMap<>();
        for (Map.Entry<String, java.util.List<VrmModel.Bind>> e : a.model.expressions.entrySet()) {
            Float w = a.face.get(e.getKey());
            if (w == null || w == 0) continue;
            for (VrmModel.Bind bind : e.getValue())
                if (bind.mesh == p.mesh && p.morphs.containsKey(bind.target)) weights.merge(bind.target, w * bind.weight, Float::sum);
        }
        if (weights.isEmpty() && !b.moved) return;
        for (int i = 0; i < b.source.length; i++) System.arraycopy(p.pos, b.source[i] * 3, b.data, i * STRIDE, 3);
        for (Map.Entry<Integer, Float> e : weights.entrySet()) {
            float[] d = p.morphs.get(e.getKey());
            float w = e.getValue();
            for (int i = 0; i < b.source.length; i++) for (int c = 0; c < 3; c++) b.data[i * STRIDE + c] += d[b.source[i] * 3 + c] * w;
        }
        b.moved = !weights.isEmpty();
        upload(b);
    }

    private void prepare(Target t, int w, int h) {
        if (t.fbo != 0 && t.width == w && t.height == h) {
            gl().glBindFramebuffer(GL20.GL_FRAMEBUFFER, t.fbo);
            return;
        }
        dispose(t);
        t.width = w;
        t.height = h;
        t.image = new com.badlogic.gdx.graphics.Texture(new com.badlogic.gdx.graphics.glutils.GLOnlyTextureData(w, h, 0,
                core ? GL30.GL_RGBA8 : GL20.GL_RGBA, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE));
        gl().glBindTexture(GL20.GL_TEXTURE_2D, t.image.getTextureObjectHandle());
        filter(GL20.GL_LINEAR, GL20.GL_CLAMP_TO_EDGE);
        t.imageFbo = gl().glGenFramebuffer();
        gl().glBindFramebuffer(GL20.GL_FRAMEBUFFER, t.imageFbo);
        gl().glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_COLOR_ATTACHMENT0, GL20.GL_TEXTURE_2D, t.image.getTextureObjectHandle(), 0);
        t.texture = gl().glGenTexture();
        gl().glBindTexture(GL20.GL_TEXTURE_2D, t.texture);
        gl().glTexImage2D(GL20.GL_TEXTURE_2D, 0, core ? GL30.GL_RGBA8 : GL20.GL_RGBA, w, h, 0, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, null);
        filter(GL20.GL_LINEAR_MIPMAP_LINEAR, GL20.GL_CLAMP_TO_EDGE);
        t.depth = gl().glGenRenderbuffer();
        gl().glBindRenderbuffer(GL20.GL_RENDERBUFFER, t.depth);
        gl().glRenderbufferStorage(GL20.GL_RENDERBUFFER, core ? GL30.GL_DEPTH_COMPONENT24 : GL20.GL_DEPTH_COMPONENT16, w, h);
        t.fbo = gl().glGenFramebuffer();
        gl().glBindFramebuffer(GL20.GL_FRAMEBUFFER, t.fbo);
        gl().glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_COLOR_ATTACHMENT0, GL20.GL_TEXTURE_2D, t.texture, 0);
        gl().glFramebufferRenderbuffer(GL20.GL_FRAMEBUFFER, GL20.GL_DEPTH_ATTACHMENT, GL20.GL_RENDERBUFFER, t.depth);
        int status = gl().glCheckFramebufferStatus(GL20.GL_FRAMEBUFFER);
        if (status != GL20.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("Avatar framebuffer: " + status);
    }

    public void dispose(Target t) {
        if (t.fbo != 0) gl().glDeleteFramebuffer(t.fbo);
        if (t.depth != 0) gl().glDeleteRenderbuffer(t.depth);
        if (t.imageFbo != 0) gl().glDeleteFramebuffer(t.imageFbo);
        if (t.texture != 0) gl().glDeleteTexture(t.texture);
        if (t.image != null) t.image.dispose();
        t.image = null;
        t.fbo = t.depth = t.texture = t.imageFbo = 0;
    }

    /**
     * Draws the avatar. The picture shows the region of the model from bottom to top (in metres, 0 is the
     * ground), centred on the avatar; yaw 0 faces the viewer and positive turns it to the viewer's right.
     */
    public void render(Avatar a, Target t, int width, int height, float bottom, float top, float yaw) {
        int active = getInt(GL20.GL_ACTIVE_TEXTURE);
        gl().glActiveTexture(GL20.GL_TEXTURE1);
        int tex1 = getInt(GL20.GL_TEXTURE_BINDING_2D);
        gl().glActiveTexture(GL20.GL_TEXTURE0);
        int tex0 = getInt(GL20.GL_TEXTURE_BINDING_2D);
        int fbo = getInt(GL20.GL_FRAMEBUFFER_BINDING), rbo = getInt(GL20.GL_RENDERBUFFER_BINDING), prog = getInt(GL20.GL_CURRENT_PROGRAM);
        int vbo = getInt(GL20.GL_ARRAY_BUFFER_BINDING), depthFunc = getInt(GL20.GL_DEPTH_FUNC), cullMode = getInt(GL20.GL_CULL_FACE_MODE), front = getInt(GL20.GL_FRONT_FACE);
        int unpack = getInt(GL20.GL_UNPACK_ALIGNMENT);
        int sRgb = getInt(GL20.GL_BLEND_SRC_RGB), dRgb = getInt(GL20.GL_BLEND_DST_RGB), sA = getInt(GL20.GL_BLEND_SRC_ALPHA), dA = getInt(GL20.GL_BLEND_DST_ALPHA);
        int eqRgb = getInt(GL20.GL_BLEND_EQUATION_RGB), eqA = getInt(GL20.GL_BLEND_EQUATION_ALPHA);
        ints.clear();
        gl().glGetIntegerv(GL20.GL_VIEWPORT, ints);
        int vx = ints.get(0), vy = ints.get(1), vw = ints.get(2), vh = ints.get(3);
        // Reset first: a VAO that is bound records the element buffer, so read ours only after unbinding the game's.
        int vao = 0;
        if (core) {
            vao = getInt(GL30.GL_VERTEX_ARRAY_BINDING);
            Gdx.gl30.glBindVertexArray(0);
        }
        int ibo = getInt(GL20.GL_ELEMENT_ARRAY_BUFFER_BINDING);
        int[] caps = {GL20.GL_BLEND, GL20.GL_DEPTH_TEST, GL20.GL_CULL_FACE, GL20.GL_SCISSOR_TEST, GL20.GL_STENCIL_TEST};
        boolean[] on = new boolean[caps.length];
        for (int i = 0; i < caps.length; i++) on[i] = gl().glIsEnabled(caps[i]);
        ((java.nio.Buffer) bools).clear();
        gl().glGetBooleanv(GL20.GL_DEPTH_WRITEMASK, bools);
        boolean depthMask = bools.get(0) != 0;
        ((java.nio.Buffer) bools).clear();
        gl().glGetBooleanv(GL20.GL_COLOR_WRITEMASK, bools);
        boolean mr = bools.get(0) != 0, mg = bools.get(1) != 0, mb = bools.get(2) != 0, ma = bools.get(3) != 0;
        ((java.nio.Buffer) floats).clear();
        gl().glGetFloatv(GL20.GL_COLOR_CLEAR_VALUE, floats);
        float cr = floats.get(0), cg = floats.get(1), cb = floats.get(2), ca = floats.get(3);
        try {
            init();
            Mesh m = mesh(a.model);
            prepare(t, width, height);
            draw(a, m, t, bottom, top, yaw);
            resolve(t);
        } finally {
            if (core) Gdx.gl30.glBindVertexArray(vao);
            else {
                for (int i = 0; i < 5; i++) gl().glDisableVertexAttribArray(i);
                gl().glBindBuffer(GL20.GL_ELEMENT_ARRAY_BUFFER, ibo);
            }
            gl().glBindBuffer(GL20.GL_ARRAY_BUFFER, vbo);
            gl().glUseProgram(prog);
            gl().glBindFramebuffer(GL20.GL_FRAMEBUFFER, fbo);
            gl().glBindRenderbuffer(GL20.GL_RENDERBUFFER, rbo);
            gl().glViewport(vx, vy, vw, vh);
            gl().glActiveTexture(GL20.GL_TEXTURE1);
            gl().glBindTexture(GL20.GL_TEXTURE_2D, tex1);
            gl().glActiveTexture(GL20.GL_TEXTURE0);
            gl().glBindTexture(GL20.GL_TEXTURE_2D, tex0);
            gl().glActiveTexture(active);
            gl().glPixelStorei(GL20.GL_UNPACK_ALIGNMENT, unpack);
            for (int i = 0; i < caps.length; i++) if (on[i]) gl().glEnable(caps[i]); else gl().glDisable(caps[i]);
            gl().glBlendFuncSeparate(sRgb, dRgb, sA, dA);
            gl().glBlendEquationSeparate(eqRgb, eqA);
            gl().glDepthFunc(depthFunc);
            gl().glDepthMask(depthMask);
            gl().glCullFace(cullMode);
            gl().glFrontFace(front);
            gl().glColorMask(mr, mg, mb, ma);
            gl().glClearColor(cr, cg, cb, ca);
        }
    }

    private int getInt(int name) {
        ((java.nio.Buffer) ints).clear();
        gl().glGetIntegerv(name, ints);
        return ints.get(0);
    }

    private void draw(Avatar a, Mesh m, Target t, float bottom, float top, float yaw) {
        gl().glViewport(0, 0, t.width, t.height);
        gl().glDisable(GL20.GL_SCISSOR_TEST);
        gl().glDisable(GL20.GL_STENCIL_TEST);
        gl().glColorMask(true, true, true, true);
        gl().glDepthMask(true);
        gl().glClearColor(0, 0, 0, 0);
        gl().glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
        gl().glEnable(GL20.GL_DEPTH_TEST);
        gl().glDepthFunc(GL20.GL_LEQUAL);
        gl().glFrontFace(GL20.GL_CCW);
        gl().glEnable(GL20.GL_BLEND);
        gl().glBlendEquationSeparate(GL20.GL_FUNC_ADD, GL20.GL_FUNC_ADD);
        gl().glBlendFuncSeparate(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, GL20.GL_ONE, GL20.GL_ONE_MINUS_SRC_ALPHA);
        gl().glUseProgram(program);
        float half = (top - bottom) / 2, wide = half * t.width / t.height, angle = yaw + (a.model.vrm0 ? 180 : 0);
        view.idt().translate(0, 0, -5).rotate(1, 0, 0, 6).translate(0, -(top + bottom) / 2, 0).rotate(0, 1, 0, angle);
        proj.setToOrtho(-wide, wide, -half, half, 0.1f, 10);
        tmp.set(proj).mul(view);
        gl().glUniformMatrix4fv(uniform("u_viewProj"), 1, false, tmp.val, 0);
        light.set(-0.35f, 0.55f, 0.9f).nor().rotate(Vector3.Y, -angle); // stays put while the avatar turns
        gl().glUniform3f(uniform("u_light"), light.x, light.y, light.z);
        gl().glUniform1i(uniform("u_tex"), 0);
        gl().glUniform1i(uniform("u_shadeTex"), 1);
        for (Batch b : m.batches) morph(b, a);
        for (Batch b : m.batches) if (!b.mat.blend) draw(a, m, b, false);
        for (Batch b : m.batches) if (!b.mat.blend && b.mat.outlineWidth > 0) draw(a, m, b, true);
        if (a.right != null) held(a, a.right, false, tmp);
        if (a.left != null) held(a, a.left, true, tmp);
        gl().glUseProgram(program);
        for (Batch b : m.batches) if (b.mat.blend) draw(a, m, b, false);
        gl().glActiveTexture(GL20.GL_TEXTURE0);
        gl().glBindTexture(GL20.GL_TEXTURE_2D, t.texture);
        gl().glGenerateMipmap(GL20.GL_TEXTURE_2D);
    }

    private final Prop.Place at = new Prop.Place();
    private final Vector3 eye = new Vector3(), side = new Vector3();
    private final FloatBuffer corners = BufferUtils.newFloatBuffer(20);

    /** Draws an item's picture at the hand, turned about its own length to show its flat side. */
    private void held(Avatar a, Prop p, boolean left, Matrix4 viewProj) {
        if (p.texture == 0) {
            p.texture = texture(p.image);
            filter(GL20.GL_LINEAR_MIPMAP_LINEAR, GL20.GL_CLAMP_TO_EDGE);
            p.image.dispose();
            p.image = null;
        }
        eye.set(view.val[Matrix4.M20], view.val[Matrix4.M21], view.val[Matrix4.M22]).nor();
        a.place(left, eye, at);
        side.set(at.up).crs(eye).nor();
        // The edge of an axe faces away from the fist.
        boolean flip = p.hold != Prop.Hold.SHIELD && p.hold != Prop.Hold.PALM && side.dot(at.edge) > 0 != p.edgeRight;
        float h = p.height * a.model.height, w = p.width * a.model.height * (flip ? -1 : 1);
        ((java.nio.Buffer) corners).clear();
        for (int i = 0; i < 4; i++) {
            float x = i & 1, y = i >> 1, sx = (x - p.gripX) * w, sy = (y - p.gripY) * h;
            corners.put(at.grip.x + side.x * sx + at.up.x * sy).put(at.grip.y + side.y * sx + at.up.y * sy).put(at.grip.z + side.z * sx + at.up.z * sy).put(x).put(1 - y);
        }
        ((java.nio.Buffer) corners).flip();
        gl().glUseProgram(card);
        gl().glUniformMatrix4fv(gl().glGetUniformLocation(card, "u_viewProj"), 1, false, viewProj.val, 0);
        gl().glUniform1i(gl().glGetUniformLocation(card, "u_tex"), 0);
        gl().glActiveTexture(GL20.GL_TEXTURE0);
        gl().glBindTexture(GL20.GL_TEXTURE_2D, p.texture);
        if (core) Gdx.gl30.glBindVertexArray(cardVao);
        else for (int i = 2; i < 5; i++) gl().glDisableVertexAttribArray(i);
        gl().glBindBuffer(GL20.GL_ARRAY_BUFFER, cardVbo);
        gl().glBufferData(GL20.GL_ARRAY_BUFFER, 80, corners, GL20.GL_DYNAMIC_DRAW);
        gl().glEnableVertexAttribArray(0);
        gl().glVertexAttribPointer(0, 3, GL20.GL_FLOAT, false, 20, 0);
        gl().glEnableVertexAttribArray(1);
        gl().glVertexAttribPointer(1, 2, GL20.GL_FLOAT, false, 20, 12);
        gl().glDisable(GL20.GL_CULL_FACE);
        gl().glDepthMask(true);
        gl().glBlendFuncSeparate(GL20.GL_ONE, GL20.GL_ONE_MINUS_SRC_ALPHA, GL20.GL_ONE, GL20.GL_ONE_MINUS_SRC_ALPHA);
        gl().glDrawArrays(GL20.GL_TRIANGLE_STRIP, 0, 4);
        gl().glBlendFuncSeparate(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, GL20.GL_ONE, GL20.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void draw(Avatar a, Mesh m, Batch b, boolean outline) {
        VrmModel.Material mat = b.mat;
        if (core) Gdx.gl30.glBindVertexArray(b.vao);
        else {
            attributes(b);
            gl().glBindBuffer(GL20.GL_ELEMENT_ARRAY_BUFFER, b.ibo);
        }
        ((java.nio.Buffer) bones).clear();
        for (int j : b.palette) {
            if (b.prim.skin < 0) skin.set(a.world[b.prim.node]);
            else {
                VrmModel.Skin s = a.model.skins[b.prim.skin];
                skin.set(a.world[s.joints[j]]).mul(s.inverseBind[j]);
            }
            float[] v = skin.val;
            for (int r = 0; r < 3; r++) bones.put(v[r]).put(v[r + 4]).put(v[r + 8]).put(v[r + 12]);
        }
        ((java.nio.Buffer) bones).flip();
        gl().glUniform4fv(uniform("u_bones[0]"), b.palette.length * 3, bones);
        gl().glActiveTexture(GL20.GL_TEXTURE1);
        gl().glBindTexture(GL20.GL_TEXTURE_2D, mat.shadeTexture < 0 ? white : m.textures[mat.shadeTexture]);
        gl().glActiveTexture(GL20.GL_TEXTURE0);
        gl().glBindTexture(GL20.GL_TEXTURE_2D, mat.texture < 0 ? white : m.textures[mat.texture]);
        gl().glUniform4f(uniform("u_color"), mat.color[0], mat.color[1], mat.color[2], mat.color[3]);
        gl().glUniform3f(uniform("u_shade"), mat.shade[0], mat.shade[1], mat.shade[2]);
        gl().glUniform3f(uniform("u_outlineColor"), mat.outline[0], mat.outline[1], mat.outline[2]);
        gl().glUniform1f(uniform("u_shift"), mat.shift);
        gl().glUniform1f(uniform("u_toony"), mat.toony);
        gl().glUniform1f(uniform("u_cutoff"), mat.blend ? -2 : mat.cutoff);
        gl().glUniform1f(uniform("u_outline"), outline ? mat.outlineWidth : 0);
        gl().glUniform1f(uniform("u_isOutline"), outline ? 1 : 0);
        gl().glDepthMask(mat.zwrite);
        if (outline || !mat.doubleSided) {
            gl().glEnable(GL20.GL_CULL_FACE);
            gl().glCullFace(outline ? GL20.GL_FRONT : GL20.GL_BACK);
        } else gl().glDisable(GL20.GL_CULL_FACE);
        gl().glDrawElements(GL20.GL_TRIANGLES, b.indices, GL20.GL_UNSIGNED_INT, 0);
    }
}
