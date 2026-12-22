package vroidmyth.engine;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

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
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Reads the animation from a Mixamo "FBX Binary" download, with or without skin. */
public final class MixamoFbx {
    private static final double TICKS = 46186158000.0;

    private static final class Rec {
        String name;
        final List<Object> props = new ArrayList<>();
        final List<Rec> kids = new ArrayList<>();

        Rec kid(String n) {
            for (Rec r : kids) if (r.name.equals(n)) return r;
            return null;
        }
    }

    private static final class Curve {
        double[] time;
        float[] value;

        float at(double t) {
            int n = Math.min(time.length, value.length);
            if (t <= time[0]) return value[0];
            if (t >= time[n - 1]) return value[n - 1];
            int lo = 0, hi = n - 1;
            while (hi - lo > 1) {
                int m = (lo + hi) >>> 1;
                if (time[m] <= t) lo = m; else hi = m;
            }
            float f = (float) ((t - time[lo]) / (time[hi] - time[lo]));
            return value[lo] + (value[hi] - value[lo]) * f;
        }
    }

    private static final class Bone {
        String name;
        long parent;
        float[] t = new float[3], r = new float[3], pre = new float[3], post = new float[3];
        int rotationOrder;
        Curve[] tc = new Curve[3], rc = new Curve[3];

        Quaternion local(float x, float y, float z) {
            return euler(pre[0], pre[1], pre[2], 0).mul(euler(x, y, z, rotationOrder)).mul(euler(post[0], post[1], post[2], 0).conjugate());
        }

        Quaternion rest() {
            return local(r[0], r[1], r[2]);
        }

        Quaternion at(double time) {
            return local(rc[0] == null ? r[0] : rc[0].at(time), rc[1] == null ? r[1] : rc[1].at(time), rc[2] == null ? r[2] : rc[2].at(time));
        }
    }

    private final ByteBuffer b;
    private boolean wide;
    private final Map<Long, Bone> bones = new HashMap<>();

    private MixamoFbx(byte[] d) {
        b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
    }

    public static Clip load(File file) throws IOException {
        byte[] d = Files.readAllBytes(file.toPath());
        if (d.length < 27 || !new String(d, 0, 18, StandardCharsets.US_ASCII).equals("Kaydara FBX Binary"))
            throw new IOException("Not a binary FBX. On Mixamo, choose the format \"FBX Binary (.fbx)\"");
        try {
            Clip c = new MixamoFbx(d).read();
            c.name = file.getName().replaceFirst("\\.[^.]*$", "");
            return c;
        } catch (java.nio.BufferUnderflowException | IllegalArgumentException | IndexOutOfBoundsException | ClassCastException e) {
            throw new IOException("The FBX file is damaged", e);
        }
    }

    private static Quaternion euler(float x, float y, float z, int order) {
        Quaternion qx = new Quaternion().setFromAxis(1, 0, 0, x), qy = new Quaternion().setFromAxis(0, 1, 0, y), qz = new Quaternion().setFromAxis(0, 0, 1, z);
        Quaternion[] q;
        switch (order) { // named by which axis applies first
            case 1: q = new Quaternion[]{qy, qz, qx}; break;
            case 2: q = new Quaternion[]{qx, qz, qy}; break;
            case 3: q = new Quaternion[]{qz, qx, qy}; break;
            case 4: q = new Quaternion[]{qy, qx, qz}; break;
            case 5: q = new Quaternion[]{qx, qy, qz}; break;
            default: q = new Quaternion[]{qz, qy, qx};
        }
        return q[0].mul(q[1]).mul(q[2]);
    }

    private Rec rec() throws IOException {
        long end = wide ? b.getLong() : b.getInt() & 0xFFFFFFFFL, count = wide ? b.getLong() : b.getInt() & 0xFFFFFFFFL;
        if (wide) b.getLong(); else b.getInt();
        byte[] name = new byte[b.get() & 0xFF];
        b.get(name);
        if (end == 0) return null;
        if (end > b.capacity() || end < b.position()) throw new IOException("The FBX file is damaged");
        Rec r = new Rec();
        r.name = new String(name, StandardCharsets.UTF_8);
        for (long i = 0; i < count; i++) r.props.add(prop());
        while (b.position() < end) {
            Rec k = rec();
            if (k == null) break;
            r.kids.add(k);
        }
        b.position((int) end);
        return r;
    }

    private Object prop() throws IOException {
        char t = (char) b.get();
        switch (t) {
            case 'Y': return (long) b.getShort();
            case 'C': case 'B': return (long) b.get();
            case 'I': return (long) b.getInt();
            case 'L': return b.getLong();
            case 'F': return (double) b.getFloat();
            case 'D': return b.getDouble();
            case 'S': case 'R': {
                byte[] s = new byte[b.getInt()];
                b.get(s);
                return t == 'S' ? new String(s, StandardCharsets.UTF_8) : s;
            }
            default: {
                int n = b.getInt(), enc = b.getInt(), len = b.getInt(), size = t == 'd' || t == 'l' ? 8 : t == 'b' || t == 'c' ? 1 : 4;
                byte[] raw = new byte[enc == 0 ? n * size : len];
                b.get(raw);
                if (enc != 0) raw = inflate(raw, n * size);
                ByteBuffer v = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
                double[] out = new double[n];
                long[] longs = t == 'l' ? new long[n] : null;
                for (int i = 0; i < n; i++) {
                    if (t == 'l') longs[i] = v.getLong();
                    else out[i] = t == 'd' ? v.getDouble() : t == 'f' ? v.getFloat() : t == 'i' ? v.getInt() : v.get();
                }
                return longs != null ? longs : out;
            }
        }
    }

    private static byte[] inflate(byte[] in, int size) throws IOException {
        Inflater z = new Inflater();
        try {
            z.setInput(in);
            byte[] out = new byte[size];
            int n = 0;
            while (n < size) {
                int k = z.inflate(out, n, size - n);
                if (k == 0) throw new IOException("The FBX file is damaged");
                n += k;
            }
            return out;
        } catch (DataFormatException e) {
            throw new IOException("The FBX file is damaged", e);
        } finally {
            z.end();
        }
    }

    private static float[] vec(Rec props, String name, float[] def) {
        if (props != null) for (Rec p : props.kids)
            if (!p.props.isEmpty() && name.equals(p.props.get(0)) && p.props.size() >= 7)
                return new float[]{num(p, 4), num(p, 5), num(p, 6)};
        return def;
    }

    private static float num(Rec p, int i) {
        return ((Number) p.props.get(i)).floatValue();
    }

    private Clip read() throws IOException {
        b.position(23);
        wide = b.getInt() >= 7500;
        Rec root = new Rec();
        for (Rec r; b.remaining() > 25 && (r = rec()) != null; ) root.kids.add(r);
        Rec objects = root.kid("Objects"), conns = root.kid("Connections");
        if (objects == null || conns == null) throw new IOException("The FBX has no animation");
        Map<Long, Curve> curves = new HashMap<>();
        for (Rec o : objects.kids) {
            if (o.props.isEmpty() || !(o.props.get(0) instanceof Long)) continue;
            long id = (Long) o.props.get(0);
            if (o.name.equals("Model")) {
                Bone m = new Bone();
                String n = (String) o.props.get(1);
                int cut = n.indexOf('\0');
                if (cut >= 0) n = n.substring(0, cut);
                m.name = n.replaceFirst("^(mixamorig\\d*)[:_]?", "").replaceFirst("^.*:", "");
                Rec p = o.kid("Properties70");
                m.t = vec(p, "Lcl Translation", m.t);
                m.r = vec(p, "Lcl Rotation", m.r);
                m.pre = vec(p, "PreRotation", m.pre);
                m.post = vec(p, "PostRotation", m.post);
                if (p != null) for (Rec k : p.kids)
                    if (k.props.size() > 4 && "RotationOrder".equals(k.props.get(0))) m.rotationOrder = (int) num(k, 4);
                bones.put(id, m);
            } else if (o.name.equals("AnimationCurve")) {
                Rec t = o.kid("KeyTime"), v = o.kid("KeyValueFloat");
                if (t == null || v == null || !(t.props.get(0) instanceof long[])) continue;
                Curve c = new Curve();
                long[] ticks = (long[]) t.props.get(0);
                double[] vals = (double[]) v.props.get(0);
                if (ticks.length == 0 || vals.length == 0) continue;
                c.time = new double[ticks.length];
                c.value = new float[vals.length];
                for (int i = 0; i < ticks.length; i++) c.time[i] = ticks[i] / TICKS;
                for (int i = 0; i < vals.length; i++) c.value[i] = (float) vals[i];
                curves.put(id, c);
            }
        }
        // curve node -> layer; a file can hold an empty "Take 001" beside the real take, so use the busiest layer
        Map<Long, Integer> perLayer = new HashMap<>();
        Map<Long, List<Long>> layersOf = new HashMap<>();
        java.util.Set<Long> layers = new java.util.HashSet<>(), curveNodes = new java.util.HashSet<>();
        for (Rec o : objects.kids) {
            if (o.props.isEmpty() || !(o.props.get(0) instanceof Long)) continue;
            if (o.name.equals("AnimationLayer")) layers.add((Long) o.props.get(0));
            if (o.name.equals("AnimationCurveNode")) curveNodes.add((Long) o.props.get(0));
        }
        for (Rec c : conns.kids) {
            long from = (Long) c.props.get(1), to = (Long) c.props.get(2);
            if (bones.containsKey(from) && bones.containsKey(to)) bones.get(from).parent = to;
            if (curveNodes.contains(from) && layers.contains(to)) {
                layersOf.computeIfAbsent(from, k -> new ArrayList<>()).add(to);
                perLayer.merge(to, 1, Integer::sum);
            }
        }
        long best = -1;
        for (Map.Entry<Long, Integer> e : perLayer.entrySet()) if (best == -1 || e.getValue() > perLayer.get(best)) best = e.getKey();
        Map<Long, Curve[]> target = new HashMap<>();
        for (Rec c : conns.kids) {
            if (!"OP".equals(c.props.get(0)) || c.props.size() < 4) continue;
            Bone m = bones.get((Long) c.props.get(2));
            Long node = (Long) c.props.get(1);
            List<Long> in = layersOf.get(node);
            if (m == null || in == null || !in.contains(best)) continue;
            if ("Lcl Rotation".equals(c.props.get(3))) target.put(node, m.rc);
            else if ("Lcl Translation".equals(c.props.get(3))) target.put(node, m.tc);
        }
        double start = Double.MAX_VALUE, end = -Double.MAX_VALUE;
        for (Rec c : conns.kids) {
            if (!"OP".equals(c.props.get(0)) || c.props.size() < 4) continue;
            Curve[] to = target.get((Long) c.props.get(2));
            Curve cv = curves.get((Long) c.props.get(1));
            int axis = "XYZ".indexOf(((String) c.props.get(3)).replace("d|", ""));
            if (to == null || cv == null || axis < 0) continue;
            to[axis] = cv;
            start = Math.min(start, cv.time[0]);
            end = Math.max(end, cv.time[cv.time.length - 1]);
        }
        if (end < start) throw new IOException("The FBX has no animation");
        return bake(start, end);
    }

    private Quaternion restWorld(Bone m) {
        Bone p = bones.get(m.parent);
        return p == null || p == m ? m.rest() : restWorld(p).mul(m.rest());
    }

    private Clip bake(double start, double end) throws IOException {
        Clip clip = new Clip();
        clip.frames = Math.min(30 * 120, (int) Math.round((end - start) * Clip.FPS) + 1);
        for (Bone m : bones.values()) {
            String bone = vrmBone(m.name);
            if (bone == null) continue;
            Bone p = bones.get(m.parent);
            Quaternion parent = p == null ? new Quaternion() : restWorld(p), inv = restWorld(m).conjugate();
            float[] out = new float[clip.frames * 4];
            for (int f = 0; f < clip.frames; f++) {
                Quaternion q = new Quaternion(parent).mul(m.at(start + f / Clip.FPS)).mul(inv);
                out[f * 4] = q.x;
                out[f * 4 + 1] = q.y;
                out[f * 4 + 2] = q.z;
                out[f * 4 + 3] = q.w;
            }
            clip.rotations.put(bone, out);
            if (bone.equals("hips")) hips(clip, m, parent, start);
        }
        if (!clip.rotations.containsKey("hips")) throw new IOException("The FBX does not use Mixamo's skeleton");
        return clip;
    }

    /** Hip movement relative to standing height, without travel: the game moves the figure across the map itself. */
    private void hips(Clip clip, Bone m, Quaternion parent, double start) {
        float[] h = new float[clip.frames * 3];
        float height = Math.abs(new Vector3(m.t[0], m.t[1], m.t[2]).mul(parent).y);
        if (height < 1e-3f) return;
        Vector3 v = new Vector3();
        for (int f = 0; f < clip.frames; f++) {
            double t = start + f / Clip.FPS;
            v.set(m.tc[0] == null ? m.t[0] : m.tc[0].at(t), m.tc[1] == null ? m.t[1] : m.tc[1].at(t), m.tc[2] == null ? m.t[2] : m.tc[2].at(t));
            v.mul(parent).scl(1 / height);
            h[f * 3] = v.x;
            h[f * 3 + 1] = v.y;
            h[f * 3 + 2] = v.z;
        }
        int last = clip.frames - 1;
        for (int axis = 0; axis < 3; axis += 2) {
            float a = h[axis], d = h[last * 3 + axis] - a;
            for (int f = 0; f <= last; f++) h[f * 3 + axis] -= a + (last == 0 ? 0 : d * f / last);
        }
        clip.hips = h;
    }

    private static String vrmBone(String n) {
        switch (n) {
            case "Hips": return "hips";
            case "Spine": return "spine";
            case "Spine1": return "chest";
            case "Spine2": return "upperChest";
            case "Neck": return "neck";
            case "Head": return "head";
            default:
        }
        String side = n.startsWith("Left") ? "left" : n.startsWith("Right") ? "right" : null;
        if (side == null) return null;
        String p = n.substring(side.length());
        switch (p) {
            case "Shoulder": return side + "Shoulder";
            case "Arm": return side + "UpperArm";
            case "ForeArm": return side + "LowerArm";
            case "Hand": return side + "Hand";
            case "UpLeg": return side + "UpperLeg";
            case "Leg": return side + "LowerLeg";
            case "Foot": return side + "Foot";
            case "ToeBase": return side + "Toes";
            default:
        }
        java.util.regex.Matcher f = java.util.regex.Pattern.compile("Hand(Thumb|Index|Middle|Ring|Pinky)([123])").matcher(p);
        if (!f.matches()) return null;
        int i = f.group(2).charAt(0) - '1';
        String finger = f.group(1).equals("Pinky") ? "Little" : f.group(1);
        String[] seg = finger.equals("Thumb") ? new String[]{"Metacarpal", "Proximal", "Distal"} : new String[]{"Proximal", "Intermediate", "Distal"};
        return side + finger + seg[i];
    }
}
