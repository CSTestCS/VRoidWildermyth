package vroidmyth;

import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.*;
import java.util.jar.*;

/** Writes empty classes for what the game jar mentions but only the full game contains: game.jar, output folder. Tests only. */
public final class StubGen implements Opcodes {
    public static void main(String[] args) throws Exception {
        Set<String> all = new TreeSet<>(), faces = new HashSet<>(), solid = new HashSet<>();
        Map<String, Set<String>> members = new HashMap<>();
        try (JarFile jar = new JarFile(args[0])) {
            for (Enumeration<JarEntry> e = jar.entries(); e.hasMoreElements(); ) {
                JarEntry j = e.nextElement();
                if (!j.getName().endsWith(".class")) continue;
                try (InputStream in = jar.getInputStream(j)) {
                    ClassReader r = new ClassReader(in);
                    faces.addAll(Arrays.asList(r.getInterfaces()));
                    solid.add(r.getSuperName());
                    r.accept(new ClassRemapper(null, new Remapper() {
                        @Override
                        public String map(String n) {
                            all.add(n);
                            return n;
                        }
                    }) {
                        @Override
                        public MethodVisitor visitMethod(int a, String n, String d, String s, String[] x) {
                            super.visitMethod(a, n, d, s, x);
                            return new MethodRemapper(new MethodVisitor(ASM9) {
                                @Override
                                public void visitMethodInsn(int op, String o, String n, String d, boolean itf) {
                                    if (itf) faces.add(o);
                                    if (op == INVOKESTATIC) solid.add(o);
                                    members.computeIfAbsent(o, k -> new TreeSet<>()).add((op == INVOKESTATIC ? "s " : "m ") + n + " " + d);
                                }

                                @Override
                                public void visitFieldInsn(int op, String o, String n, String d) {
                                    if (op == GETSTATIC || op == PUTSTATIC) solid.add(o);
                                    members.computeIfAbsent(o, k -> new TreeSet<>()).add((op == GETSTATIC || op == PUTSTATIC ? "S " : "f ") + n + " " + d);
                                }

                                @Override
                                public void visitTypeInsn(int op, String t) {
                                    if (op == NEW) solid.add(t);
                                }
                            }, remapper);
                        }
                    }, ClassReader.SKIP_DEBUG);
                }
            }
        }
        Map<String, String> parents = new HashMap<>();
        String g = "com/worldwalkergames/";
        for (String c : new String[]{"legacy/game/model/Attachments", "legacy/game/model/status/Status", "legacy/game/model/Status", "legacy/game/model/Item", "legacy/game/model/item/Item"})
            parents.put(g + c, g + "engine/Component");
        parents.put(g + "legacy/game/mission/MissionToClientSerializer", g + "serialization/Serializer");
        for (String c : all) if (c.startsWith(g) && c.endsWith("Serializer") && !c.equals(g + "serialization/Serializer")) parents.putIfAbsent(c, g + "serialization/Serializer");
        solid.addAll(parents.keySet());
        solid.addAll(parents.values());
        parents.put("de/golfgl/gdx/controllers/ControllerMenuStage", "com/badlogic/gdx/scenes/scene2d/Stage");
        int n = 0;
        for (String c : all) {
            if (c.startsWith("[") || c.startsWith("java") || StubGen.class.getClassLoader().getResource(c + ".class") != null) continue;
            ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            boolean itf = !solid.contains(c); // the verifier lets anything pass as an interface
            w.visit(V1_8, ACC_PUBLIC | (itf ? ACC_INTERFACE | ACC_ABSTRACT : ACC_SUPER), c, null, parents.getOrDefault(c, "java/lang/Object"), null);
            Set<String> own = itf ? Collections.emptySet() : members.getOrDefault(c, new TreeSet<>());
            if (!itf && !own.contains("m <init> ()V")) own.add("m <init> ()V");
            for (String line : own) {
                String[] m = line.split(" ");
                boolean st = m[0].equalsIgnoreCase("s");
                if (m[0].equals("S") || m[0].equals("f")) {
                    w.visitField(ACC_PUBLIC | (st ? ACC_STATIC : 0), m[1], m[2], null, null).visitEnd();
                    continue;
                }
                MethodVisitor v = w.visitMethod(ACC_PUBLIC | (st ? ACC_STATIC : 0), m[1], m[2], null, null);
                v.visitCode();
                if (m[1].equals("<init>")) {
                    v.visitVarInsn(ALOAD, 0);
                    v.visitMethodInsn(INVOKESPECIAL, parents.getOrDefault(c, "java/lang/Object"), "<init>", "()V", false);
                }
                Type t = Type.getReturnType(m[2]);
                int k = t.getSort();
                if (k == Type.VOID) v.visitInsn(RETURN);
                else {
                    v.visitInsn(k == Type.LONG ? LCONST_0 : k == Type.FLOAT ? FCONST_0 : k == Type.DOUBLE ? DCONST_0 : k >= Type.ARRAY ? ACONST_NULL : ICONST_0);
                    v.visitInsn(t.getOpcode(IRETURN));
                }
                v.visitMaxs(0, 0);
                v.visitEnd();
            }
            w.visitEnd();
            File f = new File(args[1], c + ".class");
            f.getParentFile().mkdirs();
            Files.write(f.toPath(), w.toByteArray());
            n++;
        }
        System.out.println(n + " placeholder classes");
    }
}
