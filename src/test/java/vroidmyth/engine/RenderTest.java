package vroidmyth.engine;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;

import java.io.File;
import java.nio.IntBuffer;
import com.badlogic.gdx.utils.BufferUtils;

/** Draws a contact sheet: args are gl2|gl3, avatar.vrm, animation.fbx, output.png and optionally "items" to put things in the hands. */
public final class RenderTest {
    public static void main(String[] args) {
        Lwjgl3ApplicationConfiguration c = new Lwjgl3ApplicationConfiguration();
        c.setInitialVisible(false);
        c.setWindowedMode(64, 64);
        c.disableAudio(true);
        if (args[0].equals("gl3")) c.setOpenGLEmulation(Lwjgl3ApplicationConfiguration.GLEmulation.GL30, 3, 2);
        new Lwjgl3Application(new ApplicationAdapter() {
            @Override public void create() {
                try {
                    run(args);
                } catch (Throwable t) {
                    t.printStackTrace();
                    Runtime.getRuntime().halt(1);
                }
                Gdx.app.exit();
            }
        }, c);
    }

    private static int get(int n) {
        IntBuffer b = BufferUtils.newIntBuffer(16);
        Gdx.gl20.glGetIntegerv(n, b);
        return b.get(0);
    }

    private static Pixmap art(int w, int h, int... boxes) {
        Pixmap p = new Pixmap(w, h, Pixmap.Format.RGBA8888);
        for (int i = 0; i < boxes.length; i += 5) {
            p.setColor(boxes[i + 4]);
            p.fillRectangle(boxes[i], boxes[i + 1], boxes[i + 2], boxes[i + 3]);
        }
        return p;
    }

    private static void hold(Avatar a, int i) {
        Prop sword = new Prop(art(120, 600, 52, 0, 16, 490, 0xd8e0f0ff, 10, 490, 100, 16, 0xe0b040ff, 52, 506, 16, 80, 0x804020ff), Prop.Hold.STICK, 0.56f, 0.08f, false);
        Prop staff = new Prop(art(80, 900, 32, 0, 16, 900, 0x905828ff, 10, 0, 60, 60, 0x40e0c0ff), Prop.Hold.POLE, 0.98f, 0.52f, false);
        Pixmap b = new Pixmap(200, 700, Pixmap.Format.RGBA8888);
        for (int y = 0; y < 700; y++) {
            int x = 40 + (int) (130 * Math.sin(Math.PI * y / 700)), t = 5 + (int) (8 * Math.sin(Math.PI * y / 700));
            b.setColor(0x906030ff);
            b.fillRectangle(x, y, t * 2, 1);
            b.setColor(0xffffffff);
            b.fillRectangle(42, y, 3, 1);
        }
        Prop bow = new Prop(b, Prop.Hold.POLE, 0.72f, 0.5f, true);
        if (i == 0 || i == 6) {
            a.right = sword;
            a.left = new Prop(art(220, 240, 0, 0, 220, 240, 0xb03030ff, 90, 30, 40, 180, 0xf0d060ff), Prop.Hold.SHIELD, 0.36f, 0, false);
        } else if (i == 1) a.right = staff;
        else if (i == 2 || i == 7) a.right = new Prop(art(200, 500, 20, 0, 16, 500, 0x805030ff, 36, 10, 120, 120, 0xd0d8e0ff), Prop.Hold.STICK, 0.48f, 0.2f, false);
        else if (i == 3) a.left = bow;
        else if (i == 4) a.right = new Prop(art(240, 400, 112, 0, 16, 400, 0x805030ff, 0, 40, 240, 16, 0x606060ff), Prop.Hold.AIM, 0.46f, 0.35f, false);
        else {
            a.right = sword;
            a.left = new Prop(art(100, 100, 10, 10, 80, 80, 0x8040e0ff), Prop.Hold.PALM, 0.16f, 0, false);
        }
    }

    private static void run(String[] args) throws Exception {
        System.out.println(Gdx.gl.glGetString(GL20.GL_VERSION));
        VrmModel model = VrmModel.load(new File(args[1]));
        Clip clip = MixamoFbx.load(new File(args[2]));
        System.out.println(model.title + " height " + model.height + ", clip " + clip.frames + " frames, " + clip.rotations.size() + " bones");
        AvatarRenderer r = new AvatarRenderer();
        AvatarRenderer.Target t = new AvatarRenderer.Target();
        int w = 360, h = 480;
        Pixmap sheet = new Pixmap(w * 4, h * 2, Pixmap.Format.RGBA8888);
        sheet.setColor(0.45f, 0.55f, 0.5f, 1);
        sheet.fill();
        String[] faces = {"neutral", "happy", "angry", "surprised"};
        boolean items = args.length > 4;
        for (int i = 0; i < 8; i++) {
            Avatar a = new Avatar(model);
            if (items) hold(a, i);
            if (items ? i >= 6 : i >= 4) a.play(clip, true);
            else a.express(faces[i % 4], 1f);
            for (int f = 0; f < 45 + i * 25; f++) a.update(1 / 60f);
            Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
            Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
            float bottom = items ? -0.1f : i == 1 || i == 2 || i == 3 ? model.height * 0.72f : -0.15f, top = model.height * (items ? 1.3f : 1.08f);
            r.render(a, t, w * 2, h * 2, bottom, top, i == 0 || items ? i % 2 == 0 ? 28 : -28 : 0);
            if (!Gdx.gl.glIsEnabled(GL20.GL_SCISSOR_TEST) || Gdx.gl.glIsEnabled(GL20.GL_DEPTH_TEST) || get(GL20.GL_FRAMEBUFFER_BINDING) != 0
                    || get(GL20.GL_CURRENT_PROGRAM) != 0) throw new IllegalStateException("GL state was not restored");
            int e = Gdx.gl.glGetError();
            if (e != 0) throw new IllegalStateException("GL error " + e);
            int fbo = Gdx.gl.glGenFramebuffer();
            Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, fbo);
            Gdx.gl.glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_COLOR_ATTACHMENT0, GL20.GL_TEXTURE_2D, t.texture, 0);
            Pixmap p = new Pixmap(w * 2, h * 2, Pixmap.Format.RGBA8888);
            Gdx.gl.glReadPixels(0, 0, w * 2, h * 2, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, p.getPixels());
            Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, 0);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int s = p.getPixel(x * 2, h * 2 - 1 - y * 2), dx = i % 4 * w + x, dy = i / 4 * h + y, d = sheet.getPixel(dx, dy), al = s & 255, out = 255;
                for (int k = 8; k < 32; k += 8) out |= Math.min(255, (s >>> k & 255) + (d >>> k & 255) * (255 - al) / 255) << k;
                sheet.drawPixel(dx, dy, out);
            }
            p.dispose();
        }
        Avatar a = new Avatar(model);
        a.play(clip, true);
        long n = System.nanoTime();
        for (int i = 0; i < 300; i++) a.update(1 / 60f);
        System.out.println("pose + hair: " + (System.nanoTime() - n) / 300000 + " us per frame");
        PixmapIO.writePNG(new FileHandle(new File(args[3])), sheet);
    }
}
