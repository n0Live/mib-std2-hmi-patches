import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.JarFile;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;

/** Preserve stock MIBMain and insert one guarded, asynchronous startup call. */
public final class PatchAwdBoot implements Opcodes {
    public static void main(String[] args) throws Exception {
        String entry = "de/vw/mib/MIBMain.class";
        ClassNode node = new ClassNode(ASM5);
        try (JarFile jar = new JarFile(args[0]); InputStream in = jar.getInputStream(jar.getJarEntry(entry))) {
            new ClassReader(in).accept(node, ClassReader.SKIP_FRAMES);
        }
        require(node.version == V1_5 && node.signature == null, "Unexpected stock MIBMain format");
        int count = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("main") || !method.desc.equals("([Ljava/lang/String;)V")) continue;
            require((method.access & (ACC_PUBLIC | ACC_STATIC)) == (ACC_PUBLIC | ACC_STATIC), "Unexpected main flags");
            LabelNode start = new LabelNode(), end = new LabelNode(), handler = new LabelNode(), done = new LabelNode();
            InsnList patch = new InsnList();
            patch.add(start);
            patch.add(new MethodInsnNode(INVOKESTATIC, "hmi/awd/AwdOffroad", "bootstrap", "()V", false));
            patch.add(end);
            patch.add(new JumpInsnNode(GOTO, done));
            patch.add(handler);
            patch.add(new InsnNode(POP));
            patch.add(done);
            method.instructions.insert(patch);
            method.tryCatchBlocks.add(0, new TryCatchBlockNode(start, end, handler, "java/lang/Throwable"));
            count++;
        }
        require(count == 1, "Expected exactly one stock main method");
        node.version = V1_3;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        Path out = Paths.get(args[1], entry);
        Files.createDirectories(out.getParent());
        Files.write(out, writer.toByteArray());
    }
    static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
