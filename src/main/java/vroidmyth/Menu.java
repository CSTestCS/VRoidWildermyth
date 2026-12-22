package vroidmyth;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.InputProcessor;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Align;

import java.util.ArrayList;
import java.util.List;

/** The in-game window where each hero gets an avatar. */
final class Menu extends InputAdapter {
    private static final Color PAPER = new Color(0.13f, 0.11f, 0.10f, 0.96f), EDGE = new Color(0.62f, 0.48f, 0.28f, 1), INK = new Color(0.94f, 0.90f, 0.82f, 1),
            FAINT = new Color(0.70f, 0.65f, 0.57f, 1), BUTTON = new Color(0.25f, 0.21f, 0.18f, 1), HOVER = new Color(0.45f, 0.35f, 0.21f, 1), BAD = new Color(1, 0.55f, 0.45f, 1);
    private static final int ROWS = 8;
    private final SpriteBatch batch;
    private final BitmapFont font = font();
    private final Texture white;
    private final Matrix4 screen = new Matrix4();
    private final GlyphLayout layout = new GlyphLayout();
    private boolean open;
    private InputProcessor before;
    private int scroll, mx, my;
    private boolean clicked;
    private float s;
    private String notice;
    private float noticeFor;

    Menu() {
        // The batch's stock shader predates the OpenGL version the game runs on.
        boolean core = Gdx.gl30 != null;
        String pv = ShaderProgram.prependVertexCode, pf = ShaderProgram.prependFragmentCode;
        ShaderProgram.prependVertexCode = core ? "#version 150\n#define attribute in\n#define varying out\n" : "";
        ShaderProgram.prependFragmentCode = core ? "#version 150\n#define varying in\n#define texture2D texture\n#define gl_FragColor o_color\nout vec4 o_color;\n" : "";
        ShaderProgram shader;
        try {
            shader = new ShaderProgram("attribute vec4 a_position;\nattribute vec4 a_color;\nattribute vec2 a_texCoord0;\nuniform mat4 u_projTrans;\n"
                    + "varying vec4 v_color;\nvarying vec2 v_uv;\nvoid main() { v_color = a_color; v_color.a *= 255.0 / 254.0; v_uv = a_texCoord0; gl_Position = u_projTrans * a_position; }\n",
                    "varying vec4 v_color;\nvarying vec2 v_uv;\nuniform sampler2D u_texture;\nvoid main() { gl_FragColor = v_color * texture2D(u_texture, v_uv); }\n");
        } finally {
            ShaderProgram.prependVertexCode = pv;
            ShaderProgram.prependFragmentCode = pf;
        }
        if (!shader.isCompiled()) throw new IllegalStateException("Menu shader: " + shader.getLog());
        batch = new SpriteBatch(500, shader);
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        font.setUseIntegerPositions(false);
        Pixmap p = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        p.setColor(Color.WHITE);
        p.fill();
        white = new Texture(p);
        p.dispose();
        notice = "VRoid Avatars: " + key("menu", Input.Keys.INSERT) + " to choose, " + key("toggle", Input.Keys.HOME) + " to switch on or off";
        noticeFor = 12;
    }

    /** The font built into libGDX. Its picture is greyscale, which modern OpenGL refuses, so convert it. */
    private static BitmapFont font() {
        Pixmap grey = new Pixmap(Gdx.files.classpath("com/badlogic/gdx/utils/lsans-15.png")), p = new Pixmap(grey.getWidth(), grey.getHeight(), Pixmap.Format.RGBA8888);
        p.setBlending(Pixmap.Blending.None);
        p.drawPixmap(grey, 0, 0);
        Texture t = new Texture(p);
        grey.dispose();
        p.dispose();
        return new BitmapFont(Gdx.files.classpath("com/badlogic/gdx/utils/lsans-15.fnt"), new com.badlogic.gdx.graphics.g2d.TextureRegion(t), false);
    }

    private static String key(String what, int def) {
        return Input.Keys.toString(Mod.settings.key(what, def));
    }

    void say(String s) {
        notice = s;
        noticeFor = 2.5f;
    }

    void toggle() {
        open = !open;
        if (open) {
            before = Gdx.input.getInputProcessor();
            Gdx.input.setInputProcessor(this);
            Mod.library.scan();
            noticeFor = 0;
        } else if (Gdx.input.getInputProcessor() == this) Gdx.input.setInputProcessor(before);
    }

    // While the window is open, clicks and keys do not reach the game.
    @Override
    public boolean touchDown(int x, int y, int pointer, int button) {
        clicked = true;
        return true;
    }

    @Override
    public boolean keyDown(int k) {
        if (k == Input.Keys.ESCAPE) toggle();
        return true;
    }

    @Override
    public boolean scrolled(float dx, float dy) {
        scroll += dy > 0 ? 1 : -1;
        return true;
    }

    private void box(float x, float y, float w, float h, Color c) {
        batch.setColor(c);
        batch.draw(white, x, y, w, h);
    }

    private void text(String t, float x, float y, float w, int align, Color c, float scale) {
        font.getData().setScale(s * scale);
        layout.setText(font, t, c, w, align, false);
        if (layout.width > w) {
            font.getData().setScale(s * scale * w / layout.width);
            layout.setText(font, t, c, w, align, false);
        }
        font.draw(batch, layout, x, y + layout.height / 2);
    }

    /** A button centred on y; true in the frame it is clicked. */
    private boolean button(String t, float x, float y, float w) {
        float h = 26 * s;
        boolean over = mx >= x && mx < x + w && my >= y - h / 2 && my < y + h / 2;
        box(x, y - h / 2, w, h, over ? HOVER : BUTTON);
        text(t, x + 4 * s, y, w - 8 * s, Align.center, INK, 1);
        return over && clicked;
    }

    void draw() {
        noticeFor -= Gdx.graphics.getDeltaTime();
        if (!open && noticeFor <= 0) return;
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        if (w <= 0 || h <= 0) return;
        s = Math.max(0.8f, Math.min(h / 640f, w / 860f));
        mx = Gdx.input.getX();
        my = h - Gdx.input.getY();
        Gdx.gl20.glBindFramebuffer(GL20.GL_FRAMEBUFFER, 0);
        Gdx.gl20.glViewport(0, 0, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        Gdx.gl20.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl20.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl20.glDisable(GL20.GL_SCISSOR_TEST);
        Gdx.gl20.glActiveTexture(GL20.GL_TEXTURE0);
        batch.setProjectionMatrix(screen.setToOrtho2D(0, 0, w, h));
        batch.begin();
        try {
            if (open) window(Mod.heroes(), w, h);
            else {
                font.getData().setScale(s);
                layout.setText(font, notice);
                float nw = layout.width + 28 * s;
                box((w - nw) / 2, h - 50 * s, nw, 32 * s, PAPER);
                text(notice, (w - nw) / 2, h - 34 * s, nw, Align.center, INK, 1);
            }
        } finally {
            batch.end();
            clicked = false;
        }
    }

    private void window(List<Roster.Person> heroes, int w, int h) {
        Settings set = Mod.settings;
        Library lib = Mod.library;
        float pw = 760 * s, ph = 500 * s, x = (w - pw) / 2, y = (h - ph) / 2, pad = 24 * s;
        box(x - 2 * s, y - 2 * s, pw + 4 * s, ph + 4 * s, EDGE);
        box(x, y, pw, ph, PAPER);
        float line = y + ph - 32 * s;
        text("VRoid Avatars", x + pad, line, 300 * s, Align.left, INK, 1.5f);
        if (button("Avatars: " + (set.enabled ? "ON" : "OFF") + "  (" + key("toggle", Input.Keys.HOME) + ")", x + pw - pad - 170 * s, line, 170 * s)) set.toggle();
        if (button("Items in hands: " + (set.items() ? "ON" : "OFF"), x + pw - pad - 340 * s, line, 160 * s)) set.toggleItems();
        line -= 44 * s;
        text("Hero", x + pad, line, 150 * s, Align.left, FAINT, 1);
        text("Avatar", x + 190 * s, line, 270 * s, Align.center, FAINT, 1);
        text("Size", x + 480 * s, line, 118 * s, Align.center, FAINT, 1);
        text("Head", x + 618 * s, line, 118 * s, Align.center, FAINT, 1);
        line -= 34 * s;
        List<String> names = new ArrayList<>(lib.names);
        if (heroes.isEmpty()) text("Your heroes are listed here once they are on screen. Load a campaign first.", x + pad, line, pw - 2 * pad, Align.left, INK, 1);
        else if (names.isEmpty()) text("No avatars found. Put .vrm files in VRoidAvatars/avatars, then press Refresh.", x + pad, y + 72 * s, pw - 2 * pad, Align.left, BAD, 1);
        scroll = Math.max(0, Math.min(scroll, heroes.size() - ROWS));
        String problem = null;
        java.util.Map<Roster.Person, String> labels = Roster.labels(heroes);
        for (int i = scroll; i < heroes.size() && i < scroll + ROWS; i++, line -= 38 * s) {
            Roster.Person p = heroes.get(i);
            String avatar = set.avatar(p);
            text(labels.get(p), x + pad, line, 160 * s, Align.left, INK, 1.1f);
            int at = avatar == null ? -1 : names.indexOf(avatar), n = names.size();
            // One step before the first avatar is "none": the hero as drawn by the game.
            boolean back = button("<", x + 190 * s, line, 28 * s), next = button(">", x + 432 * s, line, 28 * s);
            if ((back || next) && n > 0) {
                int to = Math.floorMod(at + 1 + (next ? 1 : -1), n + 1) - 1;
                set.assign(p, to < 0 ? null : names.get(to));
                if (to >= 0) lib.model(names.get(to));
            } else if (back || next) set.assign(p, null);
            String label = avatar == null ? "none" : avatar;
            Color c = avatar == null ? FAINT : INK;
            if (avatar != null) {
                String why = at < 0 ? "the file is missing" : lib.problem(avatar);
                if (why != null) {
                    c = BAD;
                    problem = avatar + ": " + why;
                } else if (lib.loading(avatar)) label += "  (loading)";
            }
            text(label, x + 224 * s, line, 202 * s, Align.center, c, 1);
            if (avatar == null) continue;
            number(p, "size", set.size(p), x + 480 * s, line);
            number(p, "head", set.head(p), x + 618 * s, line);
        }
        if (heroes.size() > ROWS) text((scroll + 1) + "-" + Math.min(heroes.size(), scroll + ROWS) + " of " + heroes.size() + ", scroll for more", x + pad, y + 60 * s, pw - 2 * pad, Align.right, FAINT, 0.9f);
        if (problem != null) text(problem, x + pad, y + 60 * s, (pw - 2 * pad) * (heroes.size() > ROWS ? 0.7f : 1), Align.left, BAD, 0.95f);
        text(names.size() + " avatars, " + lib.clipCount + " animations in the VRoidAvatars folder", x + pad, y + 28 * s, 400 * s, Align.left, FAINT, 1);
        if (button("Refresh", x + pw - pad - 230 * s, y + 28 * s, 110 * s)) lib.scan();
        if (button("Close  (" + key("menu", Input.Keys.INSERT) + ")", x + pw - pad - 110 * s, y + 28 * s, 110 * s)) toggle();
    }

    private void number(Roster.Person hero, String what, float v, float x, float y) {
        if (button("-", x, y, 28 * s)) Mod.settings.resize(hero, what, Math.max(0.5f, v - 0.05f));
        text(Math.round(v * 100) + "%", x + 32 * s, y, 54 * s, Align.center, INK, 1);
        if (button("+", x + 90 * s, y, 28 * s)) Mod.settings.resize(hero, what, Math.min(2.5f, v + 0.05f));
    }
}
