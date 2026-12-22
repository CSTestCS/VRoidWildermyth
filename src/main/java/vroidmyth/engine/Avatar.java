package vroidmyth.engine;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** One hero's live copy of a model: its pose, face and hair movement. */
public final class Avatar {
    private static final float FADE = 0.25f;
    public final VrmModel model;
    /** Posed world matrix per node, in the model's own space. */
    public final Matrix4[] world;
    /** Current weight per expression. */
    public final Map<String, Float> face = new HashMap<>();

    private final Quaternion[] local, raw;
    private final Vector3 hips = new Vector3(0, 1, 0), v = new Vector3(), v2 = new Vector3(), v3 = new Vector3();
    private final Quaternion q = new Quaternion(), q2 = new Quaternion();
    private final Matrix4 m = new Matrix4();
    private final Random random = new Random();
    private Clip clip, previous;
    private float time, previousTime, fade = 1, clock, nextBlink = 2, rate = 1, previousRate = 1;
    /** Size of the head; 1 is the model's own. */
    public float headScale = 1;
    private boolean loop, previousLoop;
    private final Map<String, Float> mood = new HashMap<>();
    private final Strand[] strands;
    /** What the hands hold; null for an empty hand. */
    public Prop right, left;
    private float rightArm, leftArm;

    private static final class Strand {
        VrmModel.Spring s;
        Vector3[] tail, prev, axis;
        float[] length;
        boolean ready;
    }

    public Avatar(VrmModel model) {
        this.model = model;
        world = new Matrix4[model.nodes.length];
        local = new Quaternion[world.length];
        raw = new Quaternion[world.length];
        for (int i = 0; i < world.length; i++) {
            world[i] = new Matrix4();
            local[i] = new Quaternion();
            raw[i] = new Quaternion();
        }
        strands = new Strand[model.springs.size()];
        for (int i = 0; i < strands.length; i++) {
            Strand s = strands[i] = new Strand();
            s.s = model.springs.get(i);
            int n = s.s.joints.length - 1;
            s.tail = new Vector3[n];
            s.prev = new Vector3[n];
            s.axis = new Vector3[n];
            s.length = new float[n];
            for (int j = 0; j < n; j++) {
                s.tail[j] = new Vector3();
                s.prev[j] = new Vector3();
                s.axis[j] = new Vector3(model.nodes[s.s.joints[j + 1]].t).nor();
            }
        }
        update(0);
    }

    /** Starts a clip with a short crossfade; null plays the built-in idle. A clip already playing is left alone. */
    public void play(Clip next, boolean loop) {
        play(next, loop, 1);
    }

    public void play(Clip next, boolean loop, float rate) {
        if (next == clip && loop && this.loop) return;
        previousRate = this.rate;
        this.rate = rate;
        previous = clip;
        previousTime = time;
        previousLoop = this.loop;
        clip = next;
        this.loop = loop;
        time = 0;
        fade = 0;
    }

    public Clip playing() {
        return clip;
    }

    /** True once a clip that does not loop has reached its end. */
    public boolean finished() {
        return clip != null && !loop && time >= clip.duration();
    }

    /** VRM 1.0 presets with their strengths: "happy", 1f, "aa", 0.5f. Nothing means neutral. */
    public void express(Object... face) {
        mood.clear();
        for (int i = 0; i + 1 < face.length; i += 2) mood.put((String) face[i], (Float) face[i + 1]);
    }

    public void update(float dt) {
        dt = Math.min(dt, 0.1f);
        clock += dt;
        time += dt * rate;
        previousTime += dt * previousRate;
        fade = Math.min(1, fade + dt / FADE);
        float step = clock <= dt ? 1 : Math.min(1, dt * 6);
        rightArm += ((right == null ? 0 : 1) - rightArm) * step;
        leftArm += ((left == null ? 0 : 1) - leftArm) * step;
        pose();
        matrices();
        if (!model.constraints.isEmpty()) {
            for (VrmModel.Constraint c : model.constraints) constrain(c);
            matrices();
        }
        springs(dt);
        face(dt);
    }

    private static float wrap(Clip c, float t, boolean loop) {
        return loop ? t % c.duration() : Math.min(t, c.duration());
    }

    private void sample(Clip c, float t, boolean loop, String bone, Quaternion out) {
        if (c == null) idle(bone, out);
        else if (!c.rotation(bone, wrap(c, t, loop), out)) out.idt();
    }

    private void pose() {
        for (int i = 0; i < local.length; i++) local[i].set(model.nodes[i].r);
        float blend = fade * fade * (3 - 2 * fade);
        for (Map.Entry<String, Integer> b : model.bones.entrySet()) {
            int i = b.getValue();
            sample(clip, time, loop, b.getKey(), q);
            if (fade < 1) {
                sample(previous, previousTime, previousLoop, b.getKey(), q2);
                q2.slerp(q, blend);
                q.set(q2);
            }
            fist(b.getKey(), q);
            if (model.vrm0) q.set(-q.x, q.y, -q.z, q.w); // VRM 0.x avatars face the other way
            // From a change in model axes to this bone's own axes.
            Quaternion parent = raw[i];
            if (model.nodes[i].parent >= 0) parent.set(model.nodes[model.nodes[i].parent].restWorld); else parent.idt();
            q2.set(parent).conjugate().mul(q).mul(parent).mul(model.nodes[i].r);
            local[i].set(q2);
        }
        if (clip == null) idleHips(hips); else clip.hips(wrap(clip, time, loop), hips);
        if (fade < 1) {
            if (previous == null) idleHips(v); else previous.hips(wrap(previous, previousTime, previousLoop), v);
            hips.lerp(v, 1 - blend);
        }
        if (model.vrm0) {
            hips.x = -hips.x;
            hips.z = -hips.z;
        }
    }

    /** Without Mixamo files avatars still stand naturally: arms down, breathing, slight sway. */
    private void idle(String bone, Quaternion out) {
        float breath = (float) Math.sin(clock * 1.7f), sway = (float) Math.sin(clock * 0.6f);
        switch (bone) {
            // An arm that holds something is bent, so that the item is up in front.
            case "leftUpperArm": out.setFromAxis(0, 0, 1, -70 + breath); break;
            case "rightUpperArm": out.setFromAxis(0, 0, 1, 70 - breath); break;
            case "leftLowerArm": out.setFromAxis(0, 1, 0, -12 - 63 * leftArm); break;
            case "rightLowerArm": out.setFromAxis(0, 1, 0, 12 + 63 * rightArm); break;
            case "spine": out.setFromAxis(1, 0, 0, breath * 0.6f); break;
            case "chest": out.setFromAxis(1, 0, 0, breath * 0.8f); break;
            case "neck": out.setFromAxis(0, 0, 1, sway); break;
            case "head": out.setFromAxis(0, 1, 0, sway * 3); break;
            default: out.idt();
        }
    }

    /** Closes the fingers around what the hand holds, whatever the animation does with them. */
    private void fist(String bone, Quaternion q) {
        boolean l = bone.startsWith("left");
        Prop p = l ? left : bone.startsWith("right") ? right : null;
        if (p == null) return;
        float side = l ? 1 : -1;
        if (bone.contains("Thumb")) {
            if (!bone.contains("Metacarpal")) q.setFromAxis(0, 1, 0, side * (p.hold == Prop.Hold.PALM ? 10 : 35));
        } else if (bone.contains("Index") || bone.contains("Middle") || bone.contains("Ring") || bone.contains("Little"))
            q.setFromAxis(0, 0, 1, -side * (p.hold == Prop.Hold.PALM ? 18 : bone.contains("Distal") ? 50 : 78));
    }

    private final Vector3 along = new Vector3(), thumb = new Vector3(), palm = new Vector3();

    /** Works out where the item in this hand is, for a viewer in the direction of eye. */
    void place(boolean leftHand, Vector3 eye, Prop.Place out) {
        Prop p = leftHand ? left : right;
        String s = leftHand ? "left" : "right";
        int hand = model.bones.get(s + "Hand"), elbow = model.bones.get(s + "LowerArm");
        Integer knuckle = model.bones.get(s + "MiddleProximal");
        VrmModel.Node n = model.nodes[hand];
        // Directions in the T-pose: fingers point outwards, palms face down, thumbs are in front.
        along.set(n.restPos).sub(model.nodes[elbow].restPos).nor();
        thumb.set(0, 0, model.vrm0 ? -1 : 1);
        palm.set(0, -1, 0);
        float size = knuckle == null ? model.height * 0.05f : model.nodes[knuckle].restPos.dst(n.restPos);
        world[hand].getRotation(q, true).mul(q2.set(n.restWorld).conjugate());
        q.transform(along);
        q.transform(thumb);
        q.transform(palm);
        world[hand].getTranslation(out.grip);
        world[elbow].getTranslation(v3).sub(out.grip).scl(-1).nor(); // forearm, towards the hand
        out.edge.set(along);
        switch (p.hold) {
            case SHIELD:
                out.grip.mulAdd(along, size * 0.5f).mulAdd(palm, -size * 0.5f).mulAdd(eye, size * 1.4f);
                out.up.set(0, 1, 0);
                return;
            case PALM:
                out.grip.mulAdd(along, size).mulAdd(palm, size * 0.35f);
                out.up.set(0, 1, 0);
                return;
            case AIM:
                out.up.set(along).mulAdd(thumb, 0.4f);
                out.edge.set(thumb);
                break;
            default:
                out.up.set(thumb).mulAdd(along, p.hold == Prop.Hold.POLE ? 0.1f : 0.35f);
        }
        out.grip.mulAdd(along, size * 0.85f).mulAdd(palm, size * 0.35f);
        out.up.nor();
        if (p.hold == Prop.Hold.POLE) {
            // With the arm hanging down a pole would lie flat in the air; let it stand on the ground instead.
            float hanging = Math.max(0, Math.min(1, (-v3.y - 0.5f) / 0.35f));
            hanging = hanging * hanging * (3 - 2 * hanging);
            out.up.lerp(v3.set(thumb.x * 0.15f, 1, thumb.z * 0.15f), hanging).nor();
        }
        // A flat picture seen end-on would disappear, so never let it point straight at the viewer.
        float depth = out.up.dot(eye), most = 0.6f;
        if (Math.abs(depth) > most) {
            out.up.mulAdd(eye, -depth);
            if (out.up.len2() < 1e-4f) out.up.set(0, 1, 0).mulAdd(eye, -eye.y);
            out.up.nor().scl((float) Math.sqrt(1 - most * most)).mulAdd(eye, Math.signum(depth) * most);
        }
    }

    private void idleHips(Vector3 out) {
        out.set(0, 1 + 0.001f * (float) Math.sin(clock * 1.7f), 0);
    }

    private void matrices() {
        int h = model.bones.get("hips"), head = model.bones.get("head");
        for (int i : model.order) {
            VrmModel.Node n = model.nodes[i];
            v.set(n.t);
            if (i == h) {
                // Hip offsets are in model axes; the parent of the hips is unrotated in every VRM exporter.
                float height = n.restPos.y;
                v.add(hips.x * height, (hips.y - 1) * height, hips.z * height);
            }
            world[i].set(v, local[i], n.s);
            if (n.parent >= 0) world[i].mulLeft(world[n.parent]);
            if (i == head && headScale != 1) world[i].scale(headScale, headScale, headScale);
        }
    }

    /** The three kinds of the VRMC_node_constraint specification. */
    private void constrain(VrmModel.Constraint c) {
        Quaternion rest = model.nodes[c.node].r, to;
        if (c.kind == VrmModel.Constraint.AIM) {
            int parent = model.nodes[c.node].parent;
            if (parent < 0) q.idt(); else world[parent].getRotation(q, true);
            q2.set(q).mul(rest).transform(v.set(c.axis));
            world[c.source].getTranslation(v2).sub(world[c.node].getTranslation(v3)).nor();
            Quaternion turn = new Quaternion().setFromCross(v, v2);
            to = new Quaternion(q).conjugate().mul(turn).mul(q).mul(rest);
        } else {
            Quaternion src = model.nodes[c.source].r;
            if (c.kind == VrmModel.Constraint.ROTATION) to = new Quaternion(rest).mul(q.set(src).conjugate()).mul(local[c.source]);
            else {
                Quaternion delta = new Quaternion(rest).conjugate().mul(local[c.source]).mul(q.set(src).conjugate()).mul(rest);
                delta.transform(v.set(c.axis));
                q.setFromCross(c.axis, v).conjugate(); // removes the swing, leaving only the roll
                to = new Quaternion(rest).mul(q).mul(delta);
            }
        }
        local[c.node].set(rest).slerp(to, c.weight);
    }

    private void springs(float dt) {
        if (dt <= 0) return;
        for (Strand s : strands) {
            for (int j = 0; j < s.tail.length; j++) {
                int node = s.s.joints[j], next = s.s.joints[j + 1], parent = model.nodes[node].parent;
                VrmModel.Node n = model.nodes[node];
                Matrix4 w = world[node].set(n.t, n.r, n.s);
                if (parent >= 0) w.mulLeft(world[parent]);
                Vector3 head = w.getTranslation(v);
                Vector3 rest = v2.set(model.nodes[next].t).mul(w);
                if (!s.ready) {
                    s.tail[j].set(rest);
                    s.prev[j].set(rest);
                    s.length[j] = rest.dst(head);
                }
                float length = s.length[j];
                if (length < 1e-5f) continue;
                Vector3 tail = s.tail[j], p = v3.set(tail);
                p.add((tail.x - s.prev[j].x) * (1 - s.s.drag[j]), (tail.y - s.prev[j].y) * (1 - s.s.drag[j]), (tail.z - s.prev[j].z) * (1 - s.s.drag[j]));
                rest.sub(head).nor();
                p.mulAdd(rest, s.s.stiffness[j] * dt).mulAdd(s.s.gravityDir[j], s.s.gravity[j] * dt);
                constrain(p, head, length);
                for (int c : s.s.colliders) {
                    collide(p, model.colliders.get(c), s.s.radius[j]);
                    constrain(p, head, length);
                }
                s.prev[j].set(tail);
                tail.set(p);
                // Turn the joint so that its child points at the simulated tail.
                p.sub(head).nor();
                q.setFromCross(rest, p);
                float hx = head.x, hy = head.y, hz = head.z;
                w.setTranslation(0, 0, 0).mulLeft(m.set(q)).setTranslation(hx, hy, hz);
            }
            int last = s.s.joints[s.tail.length];
            VrmModel.Node n = model.nodes[last];
            world[last].set(n.t, n.r, n.s).mulLeft(world[s.s.joints[s.tail.length - 1]]);
            s.ready = true;
        }
    }

    private static void constrain(Vector3 p, Vector3 head, float length) {
        p.sub(head).nor().scl(length).add(head);
    }

    private final Vector3 ca = new Vector3(), cb = new Vector3();

    private void collide(Vector3 p, VrmModel.Collider c, float radius) {
        ca.set(c.a).mul(world[c.node]);
        cb.set(c.b).mul(world[c.node]).sub(ca);
        float len = cb.len2();
        if (len > 1e-10f) {
            float t = ((p.x - ca.x) * cb.x + (p.y - ca.y) * cb.y + (p.z - ca.z) * cb.z) / len;
            ca.mulAdd(cb, Math.max(0, Math.min(1, t)));
        }
        float r = c.radius + radius, d = p.dst(ca);
        if (d < r && d > 1e-6f) p.sub(ca).scl(r / d).add(ca);
    }

    private void face(float dt) {
        float step = Math.min(1, dt * 10);
        for (String e : model.expressions.keySet()) {
            if (e.startsWith("blink")) continue;
            float w = face.containsKey(e) ? face.get(e) : 0, to = mood.containsKey(e) ? mood.get(e) : 0;
            w += (to - w) * step;
            face.put(e, Math.abs(w - to) < 0.01f ? to : w);
        }
        float blink = 0;
        if (clock > nextBlink) {
            float t = (clock - nextBlink) / 0.16f;
            blink = Math.max(0, 1 - Math.abs(2 * t - 1));
            if (t >= 1) nextBlink = clock + 1.5f + random.nextFloat() * 4;
        }
        // Smiles and wide eyes already move the eyelids; blinking on top would push them through the face.
        if (mood.containsKey("happy") || mood.containsKey("relaxed") || mood.containsKey("surprised")) blink = 0;
        if (mood.containsKey("blink")) blink = mood.get("blink");
        if (model.expressions.containsKey("blink")) face.put("blink", blink);
    }
}
