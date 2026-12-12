import java.nio.file.Files;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.JarFile;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;

public final class PatchGaugeLayout implements Opcodes {
    private static final String UI = "hmi/parameters/InstrumentPanel";
    private static final String FLOW = "de/vw/mib/widgets/FlowList";

    public static void main(String[] args) throws Exception {
        patchOffroadSelection(Paths.get(args[0]), Paths.get(args[1]));
    }

    private static void patchOffroadSelection(Path firmware, Path classes) throws Exception {
        String entry = FLOW + ".class";
        ClassNode node = new ClassNode(ASM5);
        try (JarFile input = new JarFile(firmware.toFile());
                InputStream stream = input.getInputStream(input.getJarEntry(entry))) {
            new ClassReader(stream).accept(node, ClassReader.SKIP_FRAMES);
        }
        require(node.version == V1_5 && node.signature == null && node.name.equals(FLOW),
                "Unexpected stock FlowList class format");
        int count = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("set_absSelectedIndex") || !method.desc.equals("(I)V"))
                continue;
            InsnList patch = new InsnList();
            patch.add(new VarInsnNode(ALOAD, 0));
            patch.add(new VarInsnNode(ILOAD, 1));
            patch.add(new MethodInsnNode(INVOKESTATIC, UI, "offroadSelection", "(L" + FLOW + ";I)I", false));
            patch.add(new VarInsnNode(ISTORE, 1));
            method.instructions.insert(patch);
            count++;
        }
        require(count == 1, "Missing FlowList absolute selection setter");
        node.version = V1_3;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        Path output = classes.resolve(entry);
        Files.createDirectories(output.getParent());
        Files.write(output, writer.toByteArray());
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
