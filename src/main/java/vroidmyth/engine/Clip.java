package vroidmyth.engine;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

import java.util.HashMap;
import java.util.Map;

/**
 * An animation in model axes (x to the avatar's left, y up, z forward), independent of any avatar.
 * Rotations are changes from the T-pose; hip movement is a fraction of hip height.
 */
public final class Clip {
    public static final float FPS = 30;
    public String name;
    public int frames;
    /** xyzw per frame, by VRM 1.0 bone name. */
    public final Map<String, float[]> rotations = new HashMap<>();
    public float[] hips;

    public float duration() {
        return Math.max(1, frames - 1) / FPS;
    }

    public boolean rotation(String bone, float time, Quaternion out) {
        float[] v = rotations.get(bone);
        if (v == null) return false;
        float f = Math.max(0, Math.min(frames - 1, time * FPS));
        int a = (int) f, b = Math.min(a + 1, frames - 1);
        float t = f - a, dot = 0;
        for (int i = 0; i < 4; i++) dot += v[a * 4 + i] * v[b * 4 + i];
        float s = dot < 0 ? -t : t;
        out.set(v[a * 4] * (1 - t) + v[b * 4] * s, v[a * 4 + 1] * (1 - t) + v[b * 4 + 1] * s,
                v[a * 4 + 2] * (1 - t) + v[b * 4 + 2] * s, v[a * 4 + 3] * (1 - t) + v[b * 4 + 3] * s).nor();
        return true;
    }

    public void hips(float time, Vector3 out) {
        out.set(0, 1, 0);
        if (hips == null) return;
        float f = Math.max(0, Math.min(frames - 1, time * FPS));
        int a = (int) f, b = Math.min(a + 1, frames - 1);
        float t = f - a;
        out.set(hips[a * 3] * (1 - t) + hips[b * 3] * t, hips[a * 3 + 1] * (1 - t) + hips[b * 3 + 1] * t,
                hips[a * 3 + 2] * (1 - t) + hips[b * 3 + 2] * t);
    }
}
