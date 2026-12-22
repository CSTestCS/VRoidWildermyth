package vroidmyth;

import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.stream.*;

/** Builds VRoidAvatars.jar: compiled classes, asm.jar, output. ASM is renamed so that it can never clash with the game's libraries. */
public final class Pack {
    private static final Remapper MOVE = new Remapper() {
        @Override
        public String map(String n) {
            return n.startsWith("org/objectweb/asm/") ? "vroidmyth/asm/" + n.substring(18) : n;
        }
    };

    public static void main(String[] a) throws Exception {
        Map<String, byte[]> in = new TreeMap<>();
        Path root = Paths.get(a[0]);
        try (Stream<Path> w = Files.walk(root)) {
            for (Path p : (Iterable<Path>) w.filter(x -> x.toString().endsWith(".class"))::iterator) in.put(root.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
        }
        try (JarFile asm = new JarFile(a[1])) {
            for (JarEntry e : Collections.list(asm.entries())) {
                if (!e.getName().startsWith("org/objectweb/asm/") || !e.getName().endsWith(".class")) continue;
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                try (InputStream s = asm.getInputStream(e)) {
                    for (int c; (c = s.read()) >= 0; ) b.write(c);
                }
                in.put(e.getName(), b.toByteArray());
            }
        }
        Manifest m = new Manifest();
        m.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(a[2]), m)) {
            for (Map.Entry<String, byte[]> e : in.entrySet()) {
                ClassWriter w = new ClassWriter(0);
                new ClassReader(e.getValue()).accept(new ClassRemapper(w, MOVE), 0);
                String n = e.getKey();
                out.putNextEntry(new JarEntry(MOVE.map(n.substring(0, n.length() - 6)) + ".class"));
                out.write(w.toByteArray());
                out.closeEntry();
            }
            out.putNextEntry(new JarEntry("vroidmyth/asm/LICENSE.txt"));
            out.write(Files.readAllBytes(Paths.get(a[3])));
            out.closeEntry();
        }
    }
}
