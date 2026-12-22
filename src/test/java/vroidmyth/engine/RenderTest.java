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

/** Draws a contact sheet: args are gl2|gl3, avatar.vrm, animation.fbx, output.png. */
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
        for (int i = 0; i < 8; i++) {
            Avatar a = new Avatar(model);
            if (i >= 4) a.play(clip, true);
            else a.express(faces[i], 1f);
            for (int f = 0; f < 45 + i * 25; f++) a.update(1 / 60f);
            Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
            Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
            float bottom = i == 1 || i == 2 || i == 3 ? model.height * 0.72f : -0.15f, top = model.height * 1.08f;
            r.render(a, t, w * 2, h * 2, bottom, top, i == 0 ? 25 : 0);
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
