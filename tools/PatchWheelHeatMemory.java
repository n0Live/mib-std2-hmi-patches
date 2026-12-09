import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.JarFile;

import jdk.internal.org.objectweb.asm.ClassReader;
import jdk.internal.org.objectweb.asm.ClassVisitor;
import jdk.internal.org.objectweb.asm.ClassWriter;
import jdk.internal.org.objectweb.asm.Handle;
import jdk.internal.org.objectweb.asm.MethodVisitor;
import jdk.internal.org.objectweb.asm.Opcodes;
import jdk.internal.org.objectweb.asm.Type;

public final class PatchWheelHeatMemory implements Opcodes {
    private static final String CLIMATE =
            "de/vw/mib/asl/internal/car/climate/ClimateMainController";
    private static final String PROFILE =
            "de/vw/mib/asl/internal/car/personal/ASLTargetPersonalisation";
    private static final String MEMORY = "hmi/wheelheat/WheelHeatMemory";
    private static final String AIRCON = "org/dsi/ifc/caraircondition/DSICarAirCondition";
    private static final String COMFORT = "org/dsi/ifc/carcomfort/DSICarComfort";
    private static final String HEATER = "Lorg/dsi/ifc/caraircondition/AirconSteeringWheelHeater;";
    private PatchWheelHeatMemory() {
    }

    public static void main(String[] args) throws Exception {
        Path classes = Paths.get(args[1]);
        try (JarFile input = new JarFile(args[0])) {
            patch(input, classes, CLIMATE, 3);
            patch(input, classes, PROFILE, 7);
        }
    }

    private static void patch(JarFile input, Path classes, String owner, int expectedHooks)
            throws Exception {
        String entry = owner + ".class";
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        Instrumentation visitor = new Instrumentation(writer, owner);
        try (InputStream stream = input.getInputStream(input.getJarEntry(entry))) {
            new ClassReader(stream).accept(visitor, 0);
        }
        if (visitor.hooks != expectedHooks) {
            throw new IllegalStateException(owner + " contains " + visitor.hooks
                    + " hooks, expected " + expectedHooks);
        }
        Path output = classes.resolve(entry);
        Files.createDirectories(output.getParent());
        Files.write(output, writer.toByteArray());
        System.out.println(entry + " (" + visitor.hooks + " hooks)");
    }

    private static final class Instrumentation extends ClassVisitor {
        private final String owner;
        int hooks;

        Instrumentation(ClassVisitor delegate, String owner) {
            super(ASM5, delegate);
            this.owner = owner;
        }

        @Override
        public void visit(int version, int access, String name, String signature,
                String parent, String[] interfaces) {
            if (version != V1_5 || !name.equals(owner) || signature != null
                    || (access & (ACC_ENUM | ACC_ANNOTATION)) != 0) {
                throw new IllegalStateException("Unexpected stock class format for " + owner);
            }
            // The input is pinned to the exact firmware. Its instructions use the legacy JVM
            // instruction set. Re-emit them without classfile 49-only features.
            super.visit(V1_3, access, name, null, parent, interfaces);
        }

        @Override
        public MethodVisitor visitMethod(int access, final String name, final String descriptor,
                String signature, String[] exceptions) {
            MethodVisitor delegate = super.visitMethod(access, name, descriptor, signature, exceptions);
            return new MethodVisitor(ASM5, delegate) {
                @Override
                public void visitCode() {
                    super.visitCode();
                    if (!owner.equals(PROFILE)) {
                        return;
                    }
                    if (name.equals("dsiCarComfortUpdateDoorLockingActiveUser")
                            && descriptor.equals("(II)V")) {
                        super.visitVarInsn(ILOAD, 1);
                        super.visitVarInsn(ILOAD, 2);
                        callMemory("activeUser", descriptor);
                    } else if (name.equals("dsiCarComfortAcknowledgeDoorLockingUserProfileControl")
                            && descriptor.equals("(IZ)V")) {
                        super.visitVarInsn(ILOAD, 1);
                        super.visitVarInsn(ILOAD, 2);
                        super.visitVarInsn(ALOAD, 0);
                        super.visitFieldInsn(GETFIELD, PROFILE, "currentUserControl", "I");
                        callMemory("profileAck", "(IZI)V");
                    } else if (name.equals("dsiCarComfortUpdateDoorLockingUserProfileControlProcessing")
                            && descriptor.equals("(ZIZI)V")) {
                        super.visitVarInsn(ILOAD, 2);
                        super.visitVarInsn(ILOAD, 3);
                        super.visitVarInsn(ILOAD, 4);
                        callMemory("profileProcessing", "(IZI)V");
                    }
                }

                @Override
                public void visitInsn(int opcode) {
                    if (opcode == RETURN && owner.equals(CLIMATE)
                            && name.equals("updateAirconSteeringWheelHeater")
                            && descriptor.equals("(" + HEATER + "I)V")) {
                        super.visitVarInsn(ALOAD, 0);
                        super.visitVarInsn(ALOAD, 1);
                        super.visitVarInsn(ILOAD, 2);
                        callMemory("heaterUpdate", "(L" + CLIMATE + ";" + HEATER + "I)V");
                    }
                    super.visitInsn(opcode);
                }

                @Override
                public void visitMethodInsn(int opcode, String target, String method,
                        String type, boolean isInterface) {
                    if (owner.equals(CLIMATE)
                            && (name.equals("setSteeringWheelHeaterValueOnly")
                                || name.equals("toggleSteeringWheelHeaterAndSetValue"))
                            && opcode == INVOKEINTERFACE && target.equals(AIRCON)
                            && method.equals("setAirconSteeringWheelHeater")
                            && type.equals("(" + HEATER + ")V")) {
                        super.visitInsn(DUP);
                        callMemory("manualRequest", type);
                    } else if (owner.equals(PROFILE)
                            && (name.equals("setActiveDriver") || name.equals("resetDriver")
                                || name.equals("resetAll") || name.equals("copyDriver"))
                            && opcode == INVOKEINTERFACE && target.equals(COMFORT)
                            && method.equals("startDoorLockingUserProfileControl")
                            && type.equals("(II)V")) {
                        super.visitInsn(DUP2);
                        callMemory("profileRequest", type);
                    }
                    super.visitMethodInsn(opcode, target, method, type, isInterface);
                }

                @Override
                public void visitLdcInsn(Object value) {
                    if (value instanceof Type || value instanceof Handle) {
                        throw new IllegalStateException("Unsupported LDC in " + owner + "." + name);
                    }
                    super.visitLdcInsn(value);
                }

                @Override
                public void visitInvokeDynamicInsn(String invoked, String type, Handle handle,
                        Object... arguments) {
                    throw new IllegalStateException("Unsupported invokedynamic in " + owner + "." + name);
                }

                private void callMemory(String method, String type) {
                    super.visitMethodInsn(INVOKESTATIC, MEMORY, method, type, false);
                    hooks++;
                }
            };
        }
    }
}
