package vroidmyth;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Adds calls to Mod in four game methods while the game loads. The files on disk are never changed.
 * All four are checked before the first is defined, so a game update cannot leave them half installed.
 */
final class Patcher implements Opcodes {
    private static final String MOD = "vroidmyth/Mod";
    private static final String SPINE = "com/esotericsoftware/spine/", GAME = "com/worldwalkergames/legacy/";
    /** class, method, descriptor. */
    static final String[][] TARGETS = {
            {SPINE + "SkeletonMeshRenderer", "draw", "(Lcom/badlogic/gdx/graphics/g2d/PolygonSpriteBatch;L" + SPINE + "Skeleton;)V"},
            {GAME + "render/puppet/PuppetUtil", "validateInstance", "(L" + GAME + "context/ClientDataContext;Ljava/lang/String;L" + GAME
                    + "render/puppet/PuppetRenderState;)L" + GAME + "render/puppet/PuppetInstance;"},
            {GAME + "ui/comics/ClientEntityCloner", "cloneEntity", "(Lcom/worldwalkergames/engine/Entity;)Lcom/worldwalkergames/engine/Entity;"},
            {GAME + "LegacyDesktop", "render", "()V"},
    };

    static void apply(ClassLoader loader) throws Exception {
        Map<String, byte[]> patched = new LinkedHashMap<>();
        for (String[] t : TARGETS) patched.put(t[0], patch(read(loader, t[0]), t));
        for (Map.Entry<String, byte[]> e : patched.entrySet()) define(loader, e.getKey().replace('/', '.'), e.getValue());
    }

    private static byte[] read(ClassLoader loader, String name) throws Exception {
        try (InputStream in = loader.getResourceAsStream(name + ".class")) {
            if (in == null) throw new ClassNotFoundException(name);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return out.toByteArray();
        }
    }

    static byte[] patch(byte[] original, String[] target) {
        ClassReader reader = new ClassReader(original);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        boolean[] found = {false};
        reader.accept(new ClassVisitor(ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor m = super.visitMethod(access, name, desc, sig, ex);
                if (!name.equals(target[1]) || !desc.equals(target[2]) || (access & ACC_BRIDGE) != 0) return m;
                found[0] = true;
                return new Hook(m, name);
            }
        }, 0);
        if (!found[0]) throw new IllegalStateException("This game version has no " + target[0] + "." + target[1]);
        return writer.toByteArray();
    }

    private static final class Hook extends MethodVisitor {
        private final String method;

        Hook(MethodVisitor m, String method) {
            super(ASM9, m);
            this.method = method;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            if (!method.equals("draw")) return;
            Label go = new Label();
            visitVarInsn(ALOAD, 1);
            visitVarInsn(ALOAD, 2);
            super.visitMethodInsn(INVOKESTATIC, MOD, "draw", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false);
            visitJumpInsn(IFEQ, go);
            super.visitInsn(RETURN);
            visitLabel(go);
            visitFrame(F_SAME, 0, null, 0, null);
        }

        @Override
        public void visitInsn(int op) {
            if (op == ARETURN && method.equals("validateInstance")) {
                super.visitInsn(DUP);
                visitVarInsn(ALOAD, 1);
                visitVarInsn(ALOAD, 2);
                super.visitMethodInsn(INVOKESTATIC, MOD, "bind", "(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/Object;)V", false);
            } else if (op == ARETURN && method.equals("cloneEntity")) {
                super.visitInsn(DUP);
                visitVarInsn(ALOAD, 1);
                super.visitMethodInsn(INVOKESTATIC, MOD, "cloned", "(Ljava/lang/Object;Ljava/lang/Object;)V", false);
            } else if (op == RETURN && method.equals("render")) {
                visitVarInsn(ALOAD, 0);
                super.visitMethodInsn(INVOKESTATIC, MOD, "frame", "(Ljava/lang/Object;)V", false);
            }
            super.visitInsn(op);
        }
    }

    private static void define(ClassLoader loader, String name, byte[] code) throws Exception {
        try {
            Method m = ClassLoader.class.getDeclaredMethod("defineClass", String.class, byte[].class, int.class, int.class, ProtectionDomain.class);
            m.setAccessible(true); // Java 8, which the game ships with
            m.invoke(loader, name, code, 0, code.length, Launcher.class.getProtectionDomain());
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("Could not load " + name, e.getCause());
        } catch (RuntimeException e) {
            // Java 9 and later close that door but offer another: define through a neighbour in the same package.
            String pkg = name.substring(0, name.lastIndexOf('.') + 1);
            String near = name.contains("spine") ? "BlendMode" : name.contains("PuppetUtil") ? "PuppetShadowState" : name.contains("comics") ? "ClipGroup" : "ConfigConstants";
            Class<?> lookup = Class.forName("java.lang.invoke.MethodHandles$Lookup"), handles = Class.forName("java.lang.invoke.MethodHandles");
            Object mine = handles.getMethod("lookup").invoke(null);
            Object theirs = handles.getMethod("privateLookupIn", Class.class, lookup).invoke(null, Class.forName(pkg + near, false, loader), mine);
            lookup.getMethod("defineClass", byte[].class).invoke(theirs, (Object) code);
        }
    }
}
