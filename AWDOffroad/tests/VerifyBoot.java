import java.io.*;
import java.util.jar.JarFile;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;
import jdk.internal.org.objectweb.asm.util.TraceClassVisitor;

public final class VerifyBoot implements Opcodes {
    private static final String MAIN = "de/vw/mib/MIBMain";
    private static final String HELPER = "hmi/awd/AwdOffroad";

    static byte[] entry(String jar, String name) throws IOException {
        try (JarFile archive = new JarFile(jar); InputStream in = archive.getInputStream(archive.getJarEntry(name))) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] block = new byte[4096]; int n;
            while ((n = in.read(block)) >= 0) bytes.write(block, 0, n);
            return bytes.toByteArray();
        }
    }

    static ClassNode node(byte[] bytes) {
        ClassNode value = new ClassNode(ASM5);
        new ClassReader(bytes).accept(value, ClassReader.SKIP_FRAMES);
        return value;
    }

    static byte[] normalize(ClassNode node) {
        node.version = V1_3;
        ClassWriter out = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(out);
        return out.toByteArray();
    }

    static String trace(byte[] bytes) {
        StringWriter text = new StringWriter();
        new ClassReader(bytes).accept(new TraceClassVisitor(new PrintWriter(text)), 0);
        return text.toString();
    }

    public static void main(String[] args) throws Exception {
        byte[] patched = entry(args[1], MAIN + ".class");
        ClassNode changed = node(patched);
        int found = 0;
        for (MethodNode method : changed.methods) {
            if (!method.name.equals("main")) continue;
            AbstractInsnNode[] prefix = method.instructions.toArray();
            PatchAwdBoot.require(prefix[0] instanceof LabelNode && prefix[1] instanceof MethodInsnNode
                && prefix[2] instanceof LabelNode && prefix[3].getOpcode() == GOTO
                && prefix[4] instanceof LabelNode && prefix[5].getOpcode() == POP
                && prefix[6] instanceof LabelNode, "Unexpected startup prefix");
            MethodInsnNode call = (MethodInsnNode)prefix[1];
            PatchAwdBoot.require(call.getOpcode() == INVOKESTATIC && call.owner.equals(HELPER)
                && call.name.equals("bootstrap") && call.desc.equals("()V"), "Wrong boot call");
            TryCatchBlockNode guard = method.tryCatchBlocks.get(0);
            PatchAwdBoot.require(guard.type.equals("java/lang/Throwable") && guard.start == prefix[0]
                && guard.end == prefix[2] && guard.handler == prefix[4]
                && ((JumpInsnNode)prefix[3]).label == prefix[6], "Startup call not fully guarded");
            for (int i = 0; i < 7; i++) method.instructions.remove(prefix[i]);
            method.tryCatchBlocks.remove(0);
            found++;
        }
        byte[] stock = normalize(node(entry(args[0], MAIN + ".class")));
        byte[] restored = normalize(changed);
        // Constant-pool numbering can change after an ASM round trip. Compare every
        // field, method, instruction, operand, handler and debug entry by its value.
        PatchAwdBoot.require(found == 1 && trace(restored).equals(trace(stock)),
            "Stock MIBMain changed beyond the single guarded hook");
        Class.forName("de.vw.mib.MIBMain", false, VerifyBoot.class.getClassLoader());
        System.setProperty("hmi.awd.enabled", "false");
        runGuardTest(patched, false);
        runGuardTest(patched, true);
        System.out.println("AWDOffroad boot hook: stock code preserved; disabled/missing-helper startup passed");
    }

    static void runGuardTest(final byte[] patched, final boolean missingHelper) throws Exception {
        final String marker = "awd.test.stock.main.continued." + missingHelper;
        System.clearProperty(marker);
        final byte[] runnable = fakeRunnable(marker);
        ClassLoader loader = new ClassLoader(VerifyBoot.class.getClassLoader()) {
            protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                Class<?> cached = findLoadedClass(name);
                if (cached != null) return cached;
                if (name.equals("de.vw.mib.MIBMain")) return defineClass(name, patched, 0, patched.length);
                if (name.equals("de.vw.mib.MIBMain$1")) return defineClass(name, runnable, 0, runnable.length);
                if (missingHelper && name.equals("hmi.awd.AwdOffroad")) throw new NoClassDefFoundError("test missing helper");
                return super.loadClass(name, resolve);
            }
        };
        // Stock main runs only a generated harmless Runnable, never the real HMI.
        Class<?> main = Class.forName("de.vw.mib.MIBMain", true, loader);
        main.getMethod("main", String[].class).invoke(null, (Object)new String[0]);
        for (int i = 0; i < 100 && System.getProperty(marker) == null; i++) Thread.sleep(10);
        PatchAwdBoot.require("yes".equals(System.getProperty(marker)), "Stock startup did not continue, missingHelper=" + missingHelper);
    }

    static byte[] fakeRunnable(String marker) {
        ClassWriter out = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        out.visit(V1_3, ACC_PUBLIC, MAIN + "$1", null, "java/lang/Object", new String[] {"java/lang/Runnable"});
        MethodVisitor constructor = out.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode(); constructor.visitVarInsn(ALOAD, 0);
        constructor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(RETURN); constructor.visitMaxs(0, 0); constructor.visitEnd();
        MethodVisitor run = out.visitMethod(ACC_PUBLIC, "run", "()V", null, null);
        run.visitCode(); run.visitLdcInsn(marker); run.visitLdcInsn("yes");
        run.visitMethodInsn(INVOKESTATIC, "java/lang/System", "setProperty", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", false);
        run.visitInsn(POP); run.visitInsn(RETURN); run.visitMaxs(0, 0); run.visitEnd();
        out.visitEnd();
        return out.toByteArray();
    }
}
