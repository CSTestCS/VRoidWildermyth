package vroidmyth;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Starts the game with the avatar hooks in place. If anything goes wrong here, the game starts without them. */
public final class Launcher {
    private static final String GAME = "com.worldwalkergames.legacy.LegacyDesktop";

    public static void main(String[] args) throws Throwable {
        Log.open(Mod.FOLDER);
        Log.line("VRoid Avatars, Java " + System.getProperty("java.version"));
        try {
            Patcher.apply(Launcher.class.getClassLoader());
            Mod.ready = true;
            Log.line("Hooks installed");
        } catch (Throwable t) {
            Log.error("Could not install the hooks; the game runs without avatars", t);
        }
        Method main = Class.forName(GAME).getMethod("main", String[].class);
        try {
            main.invoke(null, (Object) args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
