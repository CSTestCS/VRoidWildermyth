package vroidmyth.engine;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.math.Vector3;

/** A picture of an item, held in a hand. Lengths are fractions of the avatar's height. */
public final class Prop {
    /** How it is held: in the fist with the tip up, the same but a long pole, pointing ahead, worn in front of the fist, or on the palm. */
    public enum Hold { STICK, POLE, AIM, SHIELD, PALM }

    public final Hold hold;
    /** Premultiplied, cut to the visible part; null once it is on the graphics card. */
    Pixmap image;
    int texture;
    public final float width, height;
    /** Where the hand goes, from the left and the bottom of the picture. */
    public final float gripX, gripY;
    /** Whether the edge of an axe, or the belly of a bow, is on the right of the picture. */
    public final boolean edgeRight;

    /** Picture as the game stores it: tip up. grip is a fraction from the bottom of the visible part. */
    public Prop(Pixmap picture, Hold hold, float length, float grip, boolean bow) {
        this.hold = hold;
        int w = picture.getWidth(), h = picture.getHeight(), x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if ((picture.getPixel(x, y) & 255) > 40) {
            x0 = Math.min(x0, x);
            x1 = Math.max(x1, x);
            y0 = Math.min(y0, y);
            y1 = Math.max(y1, y);
        }
        if (x1 < 0) throw new IllegalArgumentException("the picture is empty");
        int cw = x1 - x0 + 1, ch = y1 - y0 + 1;
        image = new Pixmap(cw + 2, ch + 2, Pixmap.Format.RGBA8888); // a clear rim keeps the edges smooth
        image.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            int c = picture.getPixel(x0 + x, y0 + y), a = c & 255;
            image.drawPixel(x + 1, y + 1, (c >>> 24) * a / 255 << 24 | (c >>> 16 & 255) * a / 255 << 16 | (c >>> 8 & 255) * a / 255 << 8 | a);
        }
        boolean whole = hold == Hold.SHIELD || hold == Hold.PALM;
        float scale = length / (whole ? Math.max(cw, ch) : ch);
        width = (cw + 2) * scale;
        height = (ch + 2) * scale;
        // The handle is what the picture shows at the height of the grip. A bow also shows its string there, which is thinner.
        int row = Math.round((1 - grip) * (ch - 1)), band = Math.max(1, ch / 40), best = 0;
        int[] column = new int[cw];
        for (int y = Math.max(0, row - band); y <= Math.min(ch - 1, row + band); y++) for (int x = 0; x < cw; x++) column[x] += picture.getPixel(x0 + x, y0 + y) & 255;
        float at = cw / 2f, top = 0;
        for (int x = 0; x < cw; ) {
            if (column[x] < 60) {
                x++;
                continue;
            }
            int from = x;
            float sum = 0;
            for (; x < cw && column[x] >= 60; x++) sum += column[x];
            if (sum > top) {
                top = sum;
                at = (from + x) / 2f;
            }
        }
        gripX = whole ? 0.5f : (at + 1) / (cw + 2);
        gripY = hold == Hold.SHIELD ? 0.5f : hold == Hold.PALM ? 0 : (grip * (ch - 1) + 1) / (ch + 2);
        if (bow) edgeRight = at > cw / 2f;
        else {
            long balance = 0;
            for (int y = 0; y < ch / 2; y++) for (int x = 0; x < cw; x++) balance += (long) ((x - at) * (picture.getPixel(x0 + x, y0 + y) & 255));
            edgeRight = balance >= 0;
        }
    }

    /** Where it is this frame, in the avatar's space. */
    public static final class Place {
        public final Vector3 grip = new Vector3(), up = new Vector3(), edge = new Vector3();
    }
}
