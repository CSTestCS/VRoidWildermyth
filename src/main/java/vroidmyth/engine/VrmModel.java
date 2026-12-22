package vroidmyth.engine;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Immutable data read from a .vrm file (VRM 0.x or 1.0). Needs no OpenGL, so it can load on any thread. */
public final class VrmModel {
    public static final class Node {
        public String name;
        public int parent = -1;
        public final Vector3 t = new Vector3(), s = new Vector3(1, 1, 1);
        public final Quaternion r = new Quaternion();
        /** World rotation in the rest pose. */
        public final Quaternion restWorld = new Quaternion();
        public final Vector3 restPos = new Vector3();
    }

    public static final class Skin {
        public int[] joints;
        public Matrix4[] inverseBind;
    }

    public static final class Material {
        public int texture = -1, shadeTexture = -1;
        /** Linear RGB(A). */
        public float[] color = {1, 1, 1, 1}, shade = {1, 1, 1}, outline = {0, 0, 0};
        public float shift, toony = 0.9f, outlineWidth, cutoff = -1;
        public boolean blend, doubleSided, zwrite = true;
        public int order;
    }

    public static final class Primitive {
        public int mesh, node, skin, material, count;
        public float[] pos, nor, uv, weights;
        public int[] joints, indices;
        /** Position offsets by target index; only those an expression uses are kept. */
        public final Map<Integer, float[]> morphs = new HashMap<>();
    }

    public static final class Bind {
        public int mesh, target;
        public float weight;
    }

    public static final class Spring {
        public int[] joints;
        public float[] stiffness, gravity, drag, radius;
        public Vector3[] gravityDir;
        public int[] colliders;

        void allocate(int n) {
            joints = new int[n];
            stiffness = new float[n];
            gravity = new float[n];
            drag = new float[n];
            radius = new float[n];
            gravityDir = new Vector3[n];
        }
    }

    public static final class Collider {
        public int node;
        public final Vector3 a = new Vector3(), b = new Vector3();
        public float radius;
    }

    /** A helper bone that follows another one: newer VRoid exports use these for sleeves and twisting limbs. */
    public static final class Constraint {
        public static final int ROTATION = 0, ROLL = 1, AIM = 2;
        public int node, source, kind;
        public float weight;
        public final Vector3 axis = new Vector3();
    }

    public boolean vrm0;
    public String title = "";
    public Node[] nodes;
    /** Node indices with every parent before its children. */
    public int[] order;
    public Skin[] skins;
    public Material[] materials;
    /** Encoded PNG/JPEG bytes per texture index (null when missing). */
    public byte[][] textures;
    public final List<Primitive> primitives = new ArrayList<>();
    /** Humanoid bone name (VRM 1.0 naming) to node. */
    public final Map<String, Integer> bones = new HashMap<>();
    /** Lower-case VRM 1.0 preset name (happy, angry, sad, relaxed, surprised, blink, aa...) to binds. */
    public final Map<String, List<Bind>> expressions = new HashMap<>();
    public final List<Spring> springs = new ArrayList<>();
    public final List<Collider> colliders = new ArrayList<>();
    public final List<Constraint> constraints = new ArrayList<>();
    public float height = 1.6f;

    private JsonValue json;
    private ByteBuffer bin;

    public static VrmModel load(File file) throws IOException {
        VrmModel m = new VrmModel();
        m.read(Files.readAllBytes(file.toPath()));
        return m;
    }

    private void read(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (data.length < 20 || b.getInt(0) != 0x46546C67) throw new IOException("Not a VRM file");
        int at = 12;
        while (at + 8 <= data.length) {
            int len = b.getInt(at), type = b.getInt(at + 4);
            at += 8;
            if (len < 0 || at + len > data.length) throw new IOException("The VRM file is cut short");
            if (type == 0x4E4F534A) json = new JsonReader().parse(new String(data, at, len, StandardCharsets.UTF_8));
            else if (type == 0x004E4942) bin = ((ByteBuffer) b.duplicate().position(at).limit(at + len)).slice().order(ByteOrder.LITTLE_ENDIAN);
            at += len;
        }
        if (json == null || bin == null) throw new IOException("The VRM file has no model data");
        JsonValue ext = json.get("extensions");
        JsonValue v1 = ext == null ? null : ext.get("VRMC_vrm"), v0 = ext == null ? null : ext.get("VRM");
        if (v1 == null && v0 == null) throw new IOException("This is a glTF model without VRM data");
        vrm0 = v1 == null;
        readNodes();
        if (vrm0) readVrm0(v0); else readVrm1(v1, ext.get("VRMC_springBone"));
        if (!bones.containsKey("hips") || !bones.containsKey("head")) throw new IOException("The VRM has no humanoid skeleton");
        readImages();
        readMaterials(v0);
        readMeshes();
        json = null;
        bin = null;
    }

    private static JsonValue child(JsonValue v, String name) {
        JsonValue c = v == null ? null : v.get(name);
        return c == null ? new JsonValue(JsonValue.ValueType.array) : c;
    }

    private static float[] floats(JsonValue v, String name, float[] def) {
        JsonValue c = v == null ? null : v.get(name);
        return c == null ? def : c.asFloatArray();
    }

    private void readNodes() throws IOException {
        JsonValue list = child(json, "nodes");
        nodes = new Node[list.size];
        for (int i = 0; i < nodes.length; i++) nodes[i] = new Node();
        int i = 0;
        for (JsonValue n = list.child; n != null; n = n.next, i++) {
            Node o = nodes[i];
            o.name = n.getString("name", "node" + i);
            if (n.has("matrix")) {
                Matrix4 m = new Matrix4(n.get("matrix").asFloatArray());
                m.getTranslation(o.t);
                m.getRotation(o.r, true);
                m.getScale(o.s);
            } else {
                float[] t = floats(n, "translation", null), r = floats(n, "rotation", null), s = floats(n, "scale", null);
                if (t != null) o.t.set(t);
                if (r != null) o.r.set(r[0], r[1], r[2], r[3]).nor();
                if (s != null) o.s.set(s);
            }
            for (int c : child(n, "children").asIntArray()) nodes[c].parent = i;
            JsonValue ext = n.get("extensions"), nc = ext == null ? null : ext.get("VRMC_node_constraint");
            JsonValue k = nc == null ? null : child(nc, "constraint").child;
            if (k != null) constraint(i, k);
        }
        order = new int[nodes.length];
        boolean[] done = new boolean[nodes.length];
        int n = 0;
        while (n < order.length) {
            int before = n;
            for (int k = 0; k < nodes.length; k++) {
                if (done[k] || nodes[k].parent >= 0 && !done[nodes[k].parent]) continue;
                done[k] = true;
                order[n++] = k;
            }
            if (n == before) throw new IOException("The model's skeleton loops");
        }
        Matrix4[] w = new Matrix4[nodes.length];
        for (int k : order) {
            Node o = nodes[k];
            w[k] = new Matrix4(o.t, o.r, o.s);
            o.restWorld.set(o.r);
            if (o.parent >= 0) {
                w[k].mulLeft(w[o.parent]);
                o.restWorld.set(nodes[o.parent].restWorld).mul(o.r);
            }
            w[k].getTranslation(o.restPos);
        }
        JsonValue sk = child(json, "skins");
        skins = new Skin[sk.size];
        i = 0;
        for (JsonValue s = sk.child; s != null; s = s.next, i++) {
            Skin o = skins[i] = new Skin();
            o.joints = s.get("joints").asIntArray();
            o.inverseBind = new Matrix4[o.joints.length];
            float[] m = s.has("inverseBindMatrices") ? accessor(s.getInt("inverseBindMatrices")) : null;
            for (int j = 0; j < o.joints.length; j++) {
                o.inverseBind[j] = new Matrix4();
                if (m != null) o.inverseBind[j].set(java.util.Arrays.copyOfRange(m, j * 16, j * 16 + 16));
            }
        }
    }

    private void constraint(int node, JsonValue k) {
        Constraint o = new Constraint();
        o.node = node;
        o.source = k.getInt("source");
        o.weight = k.getFloat("weight", 1);
        o.kind = k.name.equals("aim") ? Constraint.AIM : k.name.equals("roll") ? Constraint.ROLL : Constraint.ROTATION;
        String axis = k.getString("aimAxis", k.getString("rollAxis", "X"));
        float v = axis.startsWith("Negative") ? -1 : 1;
        if (axis.endsWith("X")) o.axis.x = v; else if (axis.endsWith("Y")) o.axis.y = v; else o.axis.z = v;
        constraints.add(o);
    }

    private void readVrm1(JsonValue v, JsonValue spring) {
        title = child(v, "meta").getString("name", "");
        for (JsonValue b = child(v.get("humanoid"), "humanBones").child; b != null; b = b.next) bones.put(b.name, b.getInt("node"));
        for (JsonValue e = child(v.get("expressions"), "preset").child; e != null; e = e.next) {
            List<Bind> binds = new ArrayList<>();
            for (JsonValue m = child(e, "morphTargetBinds").child; m != null; m = m.next) {
                Bind b = new Bind();
                b.mesh = json.get("nodes").get(m.getInt("node")).getInt("mesh", -1);
                b.target = m.getInt("index");
                b.weight = m.getFloat("weight", 1);
                binds.add(b);
            }
            expressions.put(e.name.toLowerCase(java.util.Locale.ROOT), binds);
        }
        if (spring == null) return;
        for (JsonValue c = child(spring, "colliders").child; c != null; c = c.next) {
            JsonValue shape = c.get("shape"), s = shape.has("capsule") ? shape.get("capsule") : shape.get("sphere");
            Collider o = new Collider();
            o.node = c.getInt("node");
            if (s != null) {
                o.a.set(floats(s, "offset", new float[3]));
                o.b.set(floats(s, "tail", new float[]{o.a.x, o.a.y, o.a.z}));
                o.radius = s.getFloat("radius", 0);
            }
            colliders.add(o);
        }
        List<int[]> groups = new ArrayList<>();
        for (JsonValue g = child(spring, "colliderGroups").child; g != null; g = g.next) groups.add(child(g, "colliders").asIntArray());
        for (JsonValue s = child(spring, "springs").child; s != null; s = s.next) {
            JsonValue js = child(s, "joints");
            Spring o = new Spring();
            o.allocate(js.size);
            int i = 0;
            for (JsonValue j = js.child; j != null; j = j.next, i++) {
                o.joints[i] = j.getInt("node");
                o.stiffness[i] = j.getFloat("stiffness", 1);
                o.gravity[i] = j.getFloat("gravityPower", 0);
                o.drag[i] = j.getFloat("dragForce", 0.5f);
                o.radius[i] = j.getFloat("hitRadius", 0);
                o.gravityDir[i] = new Vector3(floats(j, "gravityDir", new float[]{0, -1, 0}));
            }
            o.colliders = merge(groups, child(s, "colliderGroups").asIntArray());
            if (js.size > 1) springs.add(o);
        }
    }

    private static int[] merge(List<int[]> groups, int[] use) {
        int n = 0, k = 0;
        for (int g : use) n += groups.get(g).length;
        int[] out = new int[n];
        for (int g : use) for (int c : groups.get(g)) out[k++] = c;
        return out;
    }

    private static final String[][] VRM0_EXPRESSIONS = {{"joy", "happy"}, {"angry", "angry"}, {"sorrow", "sad"}, {"fun", "relaxed"},
            {"a", "aa"}, {"i", "ih"}, {"u", "ou"}, {"e", "ee"}, {"o", "oh"}, {"blink", "blink"}, {"neutral", "neutral"}};

    private void readVrm0(JsonValue v) {
        title = child(v, "meta").getString("title", "");
        for (JsonValue b = child(v.get("humanoid"), "humanBones").child; b != null; b = b.next) {
            String name = b.getString("bone", "");
            // VRM 1.0 renamed the thumb: proximal became metacarpal, intermediate became proximal.
            if (name.endsWith("ThumbProximal")) name = name.replace("Proximal", "Metacarpal");
            else if (name.endsWith("ThumbIntermediate")) name = name.replace("Intermediate", "Proximal");
            if (b.getInt("node", -1) >= 0) bones.put(name, b.getInt("node"));
        }
        for (JsonValue g = child(v.get("blendShapeMaster"), "blendShapeGroups").child; g != null; g = g.next) {
            String preset = g.getString("presetName", "").toLowerCase(java.util.Locale.ROOT), name = null;
            for (String[] p : VRM0_EXPRESSIONS) if (p[0].equals(preset)) name = p[1];
            if (name == null && g.getString("name", "").equalsIgnoreCase("surprised")) name = "surprised";
            if (name == null) continue;
            List<Bind> binds = new ArrayList<>();
            for (JsonValue m = child(g, "binds").child; m != null; m = m.next) {
                Bind b = new Bind();
                b.mesh = m.getInt("mesh");
                b.target = m.getInt("index");
                b.weight = m.getFloat("weight", 100) / 100f;
                binds.add(b);
            }
            expressions.put(name, binds);
        }
        JsonValue sec = v.get("secondaryAnimation");
        List<int[]> groups = new ArrayList<>();
        for (JsonValue g = child(sec, "colliderGroups").child; g != null; g = g.next) {
            JsonValue cs = child(g, "colliders");
            int[] ids = new int[cs.size];
            int i = 0;
            for (JsonValue c = cs.child; c != null; c = c.next) {
                Collider o = new Collider();
                o.node = g.getInt("node");
                JsonValue p = c.get("offset");
                if (p != null) o.a.set(p.getFloat("x", 0), p.getFloat("y", 0), -p.getFloat("z", 0)); // Unity's left-handed z
                o.b.set(o.a);
                o.radius = c.getFloat("radius", 0);
                ids[i++] = colliders.size();
                colliders.add(o);
            }
            groups.add(ids);
        }
        for (JsonValue g = child(sec, "boneGroups").child; g != null; g = g.next) {
            int[] use = merge(groups, child(g, "colliderGroups").asIntArray());
            JsonValue d = g.get("gravityDir");
            Vector3 dir = d == null ? new Vector3(0, -1, 0) : new Vector3(d.getFloat("x", 0), d.getFloat("y", -1), -d.getFloat("z", 0));
            for (int root : child(g, "bones").asIntArray()) addChains(root, new ArrayList<Integer>(), g, dir, use);
        }
    }

    /** VRM 0.x names only the root of each chain; every branch below it becomes a spring of its own. */
    private void addChains(int node, List<Integer> path, JsonValue g, Vector3 dir, int[] use) {
        path.add(node);
        boolean leaf = true;
        for (int i = 0; i < nodes.length; i++) {
            if (nodes[i].parent != node) continue;
            addChains(i, leaf ? path : new ArrayList<>(java.util.Collections.singletonList(node)), g, dir, use);
            leaf = false;
        }
        if (!leaf || path.size() < 2) return;
        Spring o = new Spring();
        o.allocate(path.size());
        for (int i = 0; i < path.size(); i++) {
            o.joints[i] = path.get(i);
            o.stiffness[i] = g.getFloat("stiffiness", 1); // the format's own spelling
            o.gravity[i] = g.getFloat("gravityPower", 0);
            o.drag[i] = g.getFloat("dragForce", 0.4f);
            o.radius[i] = g.getFloat("hitRadius", 0.02f);
            o.gravityDir[i] = dir;
        }
        o.colliders = use;
        springs.add(o);
    }

    private void readImages() {
        JsonValue tex = child(json, "textures"), images = child(json, "images");
        textures = new byte[tex.size][];
        int i = 0;
        for (JsonValue t = tex.child; t != null; t = t.next, i++) {
            JsonValue img = images.get(t.getInt("source", 0));
            if (img == null || !img.has("bufferView")) continue;
            JsonValue bv = json.get("bufferViews").get(img.getInt("bufferView"));
            byte[] data = new byte[bv.getInt("byteLength")];
            ((ByteBuffer) bin.duplicate().position(bv.getInt("byteOffset", 0))).get(data);
            textures[i] = data;
        }
    }

    private static float linear(float c) {
        return (float) Math.pow(Math.max(0, c), 2.2);
    }

    private void readMaterials(JsonValue v0) {
        JsonValue list = child(json, "materials");
        materials = new Material[Math.max(1, list.size)];
        materials[0] = new Material();
        int i = 0;
        for (JsonValue m = list.child; m != null; m = m.next, i++) {
            Material o = materials[i] = new Material();
            JsonValue pbr = m.get("pbrMetallicRoughness");
            if (pbr != null) {
                o.color = floats(pbr, "baseColorFactor", o.color);
                if (pbr.has("baseColorTexture")) o.texture = pbr.get("baseColorTexture").getInt("index");
            }
            o.shadeTexture = o.texture;
            o.doubleSided = m.getBoolean("doubleSided", false);
            String mode = m.getString("alphaMode", "OPAQUE");
            if (mode.equals("MASK")) o.cutoff = m.getFloat("alphaCutoff", 0.5f);
            o.blend = mode.equals("BLEND");
            JsonValue ext = m.get("extensions"), t = ext == null ? null : ext.get("VRMC_materials_mtoon");
            if (t != null) {
                o.shade = floats(t, "shadeColorFactor", o.shade);
                o.shadeTexture = t.has("shadeMultiplyTexture") ? t.get("shadeMultiplyTexture").getInt("index") : -1;
                o.shift = t.getFloat("shadingShiftFactor", 0);
                o.toony = t.getFloat("shadingToonyFactor", 0.9f);
                if (!t.getString("outlineWidthMode", "none").equals("none")) o.outlineWidth = t.getFloat("outlineWidthFactor", 0);
                o.outline = floats(t, "outlineColorFactor", o.outline);
                o.zwrite = !o.blend || t.getBoolean("transparentWithZWrite", false);
                o.order = t.getInt("renderQueueOffsetNumber", 0);
            } else {
                o.zwrite = !o.blend;
                JsonValue p = v0 == null ? null : child(v0, "materialProperties").get(i);
                if (p != null && p.getString("shader", "").equals("VRM/MToon")) mtoon0(o, p);
            }
        }
    }

    private static void mtoon0(Material o, JsonValue p) {
        JsonValue f = child(p, "floatProperties"), v = child(p, "vectorProperties"), t = child(p, "textureProperties");
        o.color = floats(v, "_Color", o.color).clone();
        o.shade = floats(v, "_ShadeColor", o.shade).clone();
        o.outline = floats(v, "_OutlineColor", o.outline).clone();
        for (int c = 0; c < 3; c++) {
            o.color[c] = linear(o.color[c]);
            o.shade[c] = linear(o.shade[c]);
            o.outline[c] = linear(o.outline[c]);
        }
        o.texture = t.getInt("_MainTex", o.texture);
        o.shadeTexture = t.getInt("_ShadeTexture", -1);
        float shift = f.getFloat("_ShadeShift", 0), toony = f.getFloat("_ShadeToony", 0.9f);
        o.toony = Math.max(0, Math.min(1, toony + (1 - toony) * (0.5f + 0.5f * shift)));
        o.shift = -shift - (1 - o.toony);
        if (f.getFloat("_OutlineWidthMode", 0) > 0) o.outlineWidth = f.getFloat("_OutlineWidth", 0) * 0.01f;
        int mode = Math.round(f.getFloat("_BlendMode", 0));
        o.cutoff = mode == 1 ? f.getFloat("_Cutoff", 0.5f) : -1;
        o.blend = mode >= 2;
        o.zwrite = mode != 2;
        o.doubleSided = f.getFloat("_CullMode", 2) == 0;
        o.order = mode >= 2 ? p.getInt("renderQueue", 3000) - 3000 : 0;
    }

    private void readMeshes() throws IOException {
        Map<Integer, java.util.Set<Integer>> used = new HashMap<>();
        for (List<Bind> l : expressions.values())
            for (Bind b : l) used.computeIfAbsent(b.mesh, k -> new java.util.HashSet<>()).add(b.target);
        int ni = 0;
        float top = 0;
        for (JsonValue n = child(json, "nodes").child; n != null; n = n.next, ni++) {
            int mesh = n.getInt("mesh", -1);
            if (mesh < 0) continue;
            for (JsonValue p = json.get("meshes").get(mesh).get("primitives").child; p != null; p = p.next) {
                if (p.getInt("mode", 4) != 4) continue;
                Primitive o = new Primitive();
                JsonValue at = p.get("attributes");
                o.mesh = mesh;
                o.node = ni;
                o.skin = n.getInt("skin", -1);
                o.material = p.getInt("material", 0);
                o.pos = accessor(at.getInt("POSITION"));
                o.count = o.pos.length / 3;
                o.nor = at.has("NORMAL") ? accessor(at.getInt("NORMAL")) : new float[o.pos.length];
                o.uv = at.has("TEXCOORD_0") ? accessor(at.getInt("TEXCOORD_0")) : new float[o.count * 2];
                if (o.skin >= 0 && at.has("JOINTS_0")) {
                    o.joints = ints(accessor(at.getInt("JOINTS_0")));
                    o.weights = accessor(at.getInt("WEIGHTS_0"));
                } else o.skin = -1;
                if (p.has("indices")) o.indices = ints(accessor(p.getInt("indices")));
                else {
                    o.indices = new int[o.count];
                    for (int i = 0; i < o.count; i++) o.indices[i] = i;
                }
                java.util.Set<Integer> want = used.get(mesh);
                int ti = 0;
                for (JsonValue t = child(p, "targets").child; t != null; t = t.next, ti++)
                    if (want != null && want.contains(ti) && t.has("POSITION")) o.morphs.put(ti, accessor(t.getInt("POSITION")));
                for (int i = 1; i < o.pos.length; i += 3) top = Math.max(top, o.pos[i]);
                primitives.add(o);
            }
        }
        if (primitives.isEmpty()) throw new IOException("The VRM has no meshes");
        // Baked root transforms are rare; when a mesh is not in metres, fall back to the head bone.
        float head = nodes[bones.get("head")].restPos.y;
        height = top > head && top < head * 1.6f ? top : head * 1.18f;
    }

    private static int[] ints(float[] f) {
        int[] o = new int[f.length];
        for (int i = 0; i < f.length; i++) o[i] = (int) f[i];
        return o;
    }

    private float[] accessor(int index) throws IOException {
        JsonValue a = json.get("accessors").get(index);
        String type = a.getString("type");
        int comps = type.equals("SCALAR") ? 1 : type.equals("VEC2") ? 2 : type.equals("VEC3") ? 3 : type.equals("VEC4") ? 4 : 16;
        int n = a.getInt("count"), ct = a.getInt("componentType");
        float[] out = new float[n * comps];
        if (a.has("bufferView")) read(a.getInt("bufferView"), a.getInt("byteOffset", 0), ct, comps, n, a.getBoolean("normalized", false), out);
        JsonValue sp = a.get("sparse");
        if (sp != null) {
            int c = sp.getInt("count");
            JsonValue si = sp.get("indices"), sv = sp.get("values");
            float[] idx = new float[c], val = new float[c * comps];
            read(si.getInt("bufferView"), si.getInt("byteOffset", 0), si.getInt("componentType"), 1, c, false, idx);
            read(sv.getInt("bufferView"), sv.getInt("byteOffset", 0), ct, comps, c, a.getBoolean("normalized", false), val);
            for (int i = 0; i < c; i++) System.arraycopy(val, i * comps, out, (int) idx[i] * comps, comps);
        }
        return out;
    }

    private void read(int view, int offset, int ct, int comps, int n, boolean norm, float[] out) throws IOException {
        JsonValue bv = json.get("bufferViews").get(view);
        int size = ct == 5120 || ct == 5121 ? 1 : ct == 5122 || ct == 5123 ? 2 : 4;
        int stride = bv.getInt("byteStride", size * comps), base = bv.getInt("byteOffset", 0) + offset;
        if (n > 0 && (base < 0 || (long) base + (long) stride * (n - 1) + size * comps > bin.capacity())) throw new IOException("The VRM file is damaged");
        for (int i = 0; i < n; i++) {
            for (int c = 0; c < comps; c++) {
                int at = base + i * stride + c * size;
                float v;
                switch (ct) {
                    case 5120: v = bin.get(at); if (norm) v = Math.max(v / 127f, -1); break;
                    case 5121: v = bin.get(at) & 0xFF; if (norm) v /= 255f; break;
                    case 5122: v = bin.getShort(at); if (norm) v = Math.max(v / 32767f, -1); break;
                    case 5123: v = bin.getShort(at) & 0xFFFF; if (norm) v /= 65535f; break;
                    case 5125: v = bin.getInt(at); break; // exact up to 16.7M, far beyond any avatar
                    default: v = bin.getFloat(at);
                }
                out[i * comps + c] = v;
            }
        }
    }
}
