package vroidmyth;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Affine2;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.BufferUtils;
import com.esotericsoftware.spine.AnimationState;
import com.esotericsoftware.spine.Bone;
import com.esotericsoftware.spine.BoneData;
import com.esotericsoftware.spine.Skeleton;
import com.worldwalkergames.legacy.game.mission.data.FigureAnimationState;
import com.worldwalkergames.legacy.game.mission.data.Script;
import com.worldwalkergames.legacy.game.model.Individual;
import com.worldwalkergames.legacy.render.puppet.PuppetInstance;
import com.worldwalkergames.legacy.render.puppet.PuppetRenderState;
import vroidmyth.engine.Avatar;
import vroidmyth.engine.AvatarRenderer;
import vroidmyth.engine.Clip;
import vroidmyth.engine.VrmModel;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Objects;

/** One place where a hero is shown: on the battlefield, on a portrait card or in a comic panel. */
final class Figure {
    static final AvatarRenderer RENDERER = new AvatarRenderer();
    /** How much of the avatar's surroundings the picture includes, in body heights, for jumps and reaching arms. */
    private static final float BELOW = 0.4f, ABOVE = 1.6f;
    private static final short[] QUAD = {0, 1, 2, 2, 3, 0};

    final String name;
    final Avatar avatar;
    private final Library library;
    private final boolean mission;
    private final AvatarRenderer.Target target = new AvatarRenderer.Target();
    long lastFrame = -1;
    private long dressed = -1;
    private int size, wanted = 256;
    private float shrinkAfter, yaw, walkFor;
    private boolean turned, upright;
    private Script seen;
    private int priority;
    private boolean oneShot, holding;

    Figure(String name, VrmModel model, Library library, boolean mission) {
        this.name = name;
        this.library = library;
        this.mission = mission;
        avatar = new Avatar(model);
    }

    void dispose() {
        RENDERER.dispose(target);
    }

    // ---- pose

    private void act(PuppetInstance puppet, PuppetRenderState state, float dt) {
        AnimationState.TrackEntry track = puppet.spine.animation.getCurrent(0);
        String form = track == null ? null : track.getAnimation().getName(), mood = Actions.mood(form);
        if (form != null) Log.once("form " + form);
        Script best = null;
        String[] names = {};
        int top = 0;
        walkFor -= dt;
        FigureAnimationState scripts = mission ? (FigureAnimationState) state.getAnySibling(FigureAnimationState.class) : null;
        // By index: the game may be in the middle of its own loop over this list.
        Array<?> running = scripts == null ? null : (Array<?>) scripts.getScripts();
        for (int i = 0; running != null && i < running.size; i++) {
            Script s = (Script) running.get(i);
            if (s == null || s.isDone || s.activeSequence < s.startingSequence) continue;
            if (s.id != null) Log.once("script " + s.id);
            String[] n = Actions.forScript(s.id);
            if (n.length == 0) continue;
            if (Actions.loops(n)) walkFor = 0.2f;
            if (Actions.priority(n) > top) {
                best = s;
                names = n;
                top = Actions.priority(n);
            }
        }
        boolean dead = form != null && form.startsWith("dead") || Actions.holds(names);
        if (dead) {
            if (mood == null) mood = "dead";
            Clip c = library.clip(name, "falldead", "death", "dead", "die", "dying");
            if (c != null && !holding) start(c, false, 3);
            holding = c != null;
        } else {
            if (holding) oneShot = false;
            holding = false;
            if (oneShot && avatar.finished()) oneShot = false;
            if (best != null && best != seen && !Actions.loops(names)) {
                seen = best;
                Clip c = library.clip(name, names);
                if (c != null && (!oneShot || top >= priority)) start(c, true, top);
                if (names[1].equals("hit")) mood = "hit";
            }
            if (!oneShot) {
                Clip c = null;
                if (walkFor > 0) c = library.clip(name, "walk", "walking", "run", "running");
                upright = c != null;
                if (c == null && mood != null) c = library.clip(name, "comic" + mood, mood);
                if (c == null && !mission) c = library.clip(name, "comicidle");
                if (c == null) c = library.clip(name, "idle");
                if (c != avatar.playing()) avatar.play(c, true);
            }
        }
        if (dead && holding) upright = true;
        if (seen != null && Actions.forScript(seen.id).length > 1 && Actions.forScript(seen.id)[1].equals("hit") && !seen.isDone && mood == null) mood = "hit";
        avatar.express(Actions.face(mood));
        avatar.update(dt);
    }

    private void start(Clip c, boolean oneShot, int priority) {
        // Attacks in the game are over quickly; long clips are sped up to keep pace.
        avatar.play(c, false, oneShot ? Math.max(1, c.duration() / 1.6f) : 1);
        this.oneShot = oneShot;
        this.priority = priority;
        upright = true;
    }

    // ---- drawing

    private final Affine2 setup = new Affine2(), step = new Affine2(), place = new Affine2();
    private final Vector2 foot = new Vector2(), head = new Vector2(), p = new Vector2();

    private static void setup(BoneData b, Affine2 out, Affine2 tmp) {
        if (b == null) {
            out.idt();
            return;
        }
        setup(b.getParent(), out, tmp);
        tmp.setToTrnRotScl(b.getX(), b.getY(), b.getRotation(), b.getScaleX(), b.getScaleY());
        out.mul(tmp);
    }

    void draw(PolygonSpriteBatch batch, Skeleton skeleton, PuppetInstance puppet, PuppetRenderState state, float userSize, float headSize) {
        Bone feet = skeleton.findBone("bone");
        if (feet == null) feet = skeleton.getRootBone();
        BoneData neck = skeleton.getData().findBone("bone3");
        // Where the artist put the feet and the base of the head.
        if (neck != null) setup(neck, setup, step); else setup.idt().translate(0, 340);
        setup.getTranslation(head);
        setup(feet.getData(), setup, step);
        setup.getTranslation(foot);
        float reach = head.y - foot.y;
        if (reach < 1) reach = 340;
        // The game keeps the face position of every hero, in units of 512 drawing pixels, and frames portraits by it.
        float px = 512 * skeleton.getData().getBones().first().getScaleY(), face = 0, centre = foot.x;
        Individual person = (Individual) state.getAnySibling(Individual.class);
        if (person != null && person.facePosition != null && !person.facePosition.epsilonEquals(0.5f, 0.5f, 0.01f)) {
            face = person.facePosition.y * px - foot.y;
            if (!mission) centre = (person.facePosition.x - 0.5f) * px;
        }
        // From the drawing's own rest position to where the game has moved it now.
        place.idt();
        place.m00 = feet.getA();
        place.m01 = feet.getB();
        place.m02 = feet.getWorldX();
        place.m10 = feet.getC();
        place.m11 = feet.getD();
        place.m12 = feet.getWorldY();
        if (Math.abs(setup.det()) > 1e-9f) place.mul(setup.inv());
        boolean mirrored = place.det() < 0;

        long frame = Gdx.graphics.getFrameId();
        VrmModel m = avatar.model;
        float neckHeight = m.nodes[m.bones.get("head")].restPos.y;
        if (!(neckHeight > 0.1f)) neckHeight = m.height * 0.85f;
        float unit = reach / neckHeight * userSize; // drawing units per metre
        if (face > 0.2f * px) unit = face / (neckHeight + (m.height - neckHeight) * 0.42f * headSize) * userSize;
        float bottom = -BELOW * m.height, top = ABOVE * m.height, half = (top - bottom) / 2;
        boolean fresh = frame != lastFrame;
        if (fresh) {
            float dt = lastFrame < 0 ? 0 : Math.min(0.1f, Gdx.graphics.getDeltaTime());
            avatar.headScale = headSize;
            if (frame - dressed >= 6 || dressed < 0) {
                Gear.dress(avatar, state);
                dressed = frame;
            }
            act(puppet, state, dt);
            float to = mirrored ? -28 : 28;
            yaw = turned ? yaw + (to - yaw) * Math.min(1, dt * 10) : to;
            turned = true;
        }
        if (upright) { // the player's animation already contains the movement
            float sx = (float) Math.hypot(place.m00, place.m10), sy = (float) Math.hypot(place.m01, place.m11);
            p.set(foot);
            place.applyTo(p);
            place.idt();
            place.m00 = mirrored ? -sx : sx;
            place.m11 = sy;
            place.m02 = p.x - place.m00 * foot.x;
            place.m12 = p.y - place.m11 * foot.y;
        }
        float[] v = vertices;
        int k = 0;
        for (int i = 0; i < 4; i++) {
            boolean right = i == 1 || i == 2, up = i >= 2;
            p.set(centre + (right ? half : -half) * unit, foot.y + (up ? top : bottom) * unit);
            place.applyTo(p);
            v[k++] = p.x;
            v[k++] = p.y;
            k++;
            v[k++] = right != mirrored ? 1 : 0; // never mirror the avatar itself, only turn it
            v[k++] = up ? 1 : 0;
        }
        batch.flush();
        if (size == 0 || frame % 8 == 0) measure(batch, v);
        if (fresh && wanted * 2 < size) shrinkAfter += Gdx.graphics.getDeltaTime(); else if (wanted * 2 >= size) shrinkAfter = 0;
        boolean resize = wanted > size || shrinkAfter > 2;
        if (resize) {
            size = wanted;
            shrinkAfter = 0;
        }
        if (fresh || resize) RENDERER.render(avatar, target, size, size, bottom, top, yaw);
        lastFrame = frame;
        Color c = skeleton.getColor();
        float bits = Color.toFloatBits(c.r, c.g, c.b, c.a);
        for (int i = 0; i < 4; i++) v[i * 5 + 2] = bits;
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        batch.draw(target.image, v, 0, 20, QUAD, 0, 6);
    }

    private final float[] vertices = new float[20];
    private static final FloatBuffer FLOATS = BufferUtils.newFloatBuffer(16);
    private static final IntBuffer INTS = BufferUtils.newIntBuffer(16);
    private static final Matrix4 WORLD = new Matrix4(), PROJ = new Matrix4();
    private static final Vector3 A = new Vector3(), B = new Vector3();

    private static boolean uniform(ShaderProgram shader, String name, Matrix4 out) {
        int at = shader.hasUniform(name) ? shader.getUniformLocation(name) : -1;
        if (at < 0) return false;
        ((java.nio.Buffer) FLOATS).clear();
        Gdx.gl20.glGetUniformfv(shader.getHandle(), at, FLOATS);
        ((java.nio.Buffer) FLOATS).position(0);
        FLOATS.get(out.val);
        return true;
    }

    /** Finds how many screen pixels the picture will cover, so that close-ups in comics stay sharp. */
    private void measure(PolygonSpriteBatch batch, float[] v) {
        wanted = Math.max(size, 512);
        ShaderProgram shader = batch.getShader();
        if (shader == null || !uniform(shader, "u_world", WORLD) || !uniform(shader, "u_projTrans", PROJ)) return;
        PROJ.mul(WORLD);
        A.set(v[0], v[1], 0).prj(PROJ);
        B.set(v[15], v[16], 0).prj(PROJ);
        ((java.nio.Buffer) INTS).clear();
        Gdx.gl20.glGetIntegerv(GL20.GL_VIEWPORT, INTS);
        float px = (float) Math.hypot((A.x - B.x) / 2 * INTS.get(2), (A.y - B.y) / 2 * INTS.get(3));
        if (!(px >= 0)) return;
        int s = 128;
        while (s < px * 1.15f && s < 2048) s *= 2;
        wanted = s;
    }

    boolean shows(String avatarName, VrmModel model) {
        return Objects.equals(name, avatarName) && avatar.model == model;
    }
}
