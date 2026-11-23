import java.io.BufferedOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import jdk.internal.org.objectweb.asm.ClassReader;
import jdk.internal.org.objectweb.asm.ClassVisitor;
import jdk.internal.org.objectweb.asm.ClassWriter;
import jdk.internal.org.objectweb.asm.Opcodes;

/** Compile-only copies: JXE exports contain invalid nesting metadata. */
public final class PrepareClasspath {
    public static void main(String[] args) throws Exception {
        Path output = Paths.get(args[1]);
        try (JarFile jar = new JarFile(args[0]);
                JarOutputStream result = new JarOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(output), 256 * 1024))) {
            int total = 0;
            for (Enumeration<JarEntry> entries = jar.entries(); entries.hasMoreElements();) {
                if (entries.nextElement().getName().endsWith(".class")) total++;
            }
            int written = 0;
            long lastReport = System.nanoTime();
            System.out.printf("Preparing QiChargeIcon classpath: 0/%d classes%n", total);
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                ClassWriter writer = new ClassWriter(0);
                ClassVisitor visitor = new ClassVisitor(Opcodes.ASM5, writer) {
                    @Override public void visitOuterClass(String owner, String name, String desc) {}
                    @Override public void visitInnerClass(String name, String outer, String inner, int access) {}
                };
                try (InputStream stream = jar.getInputStream(entry)) {
                    new ClassReader(stream).accept(visitor, 0);
                }
                result.putNextEntry(new JarEntry(entry.getName()));
                result.write(writer.toByteArray());
                result.closeEntry();
                written++;
                long now = System.nanoTime();
                if (written == total || now - lastReport >= 5_000_000_000L) {
                    System.out.printf("Preparing QiChargeIcon classpath: %d/%d classes%n", written, total);
                    lastReport = now;
                }
            }
        }
    }
}
