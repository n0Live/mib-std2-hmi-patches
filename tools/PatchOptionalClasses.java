import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;

/** Injects the small optional patches into the classes supplied by the firmware. */
public final class PatchOptionalClasses implements Opcodes {
    private static final String WIDGET = "de/vw/mib/widgets/AbstractWidget";
    private static final String CLUSTER = "de/vw/mib/asl/internal/car/bordcomputer/ASLCarBordComputerHsmTarget";
    private static final String DSI = "org/dsi/ifc/carkombi/DSICarKombi";
    private static final String MENU_CONFIG = "Lorg/dsi/ifc/carkombi/BCMenueConfiguration;";
    private static final String QI = "hmi/qi/ChargeIcon";
    private static final String WIDGET_INIT = "(ZIZ[Lde/vw/mib/animation/easing/EasingParams;ZIZ"
            + "Ljava/lang/String;ILde/vw/mib/graphics/Insets;ZIII)V";

    public static void main(String[] args) throws Exception {
        String owner;
        if ("SpeedWarnFix".equals(args[0])) owner = CLUSTER;
        else if ("QiChargeIcon".equals(args[0])) owner = WIDGET;
        else throw new IllegalArgumentException("Unknown optional patch: " + args[0]);

        String entry = owner + ".class";
        ClassNode tree = new ClassNode(ASM5);
        try (JarFile jar = new JarFile(args[1])) {
            JarEntry original = jar.getJarEntry(entry);
            require(original != null, "Missing stock class " + entry);
            try (InputStream in = jar.getInputStream(original)) {
                new ClassReader(in).accept(tree, ClassReader.SKIP_FRAMES);
            }
        }
        require(owner.equals(tree.name) && tree.version >= V1_2 && tree.version <= V1_5,
                "Unexpected stock class " + entry + " (version " + tree.version + ")");
        if (WIDGET.equals(owner)) patchWidget(tree);
        else patchCluster(tree);

        tree.version = V1_3;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        tree.accept(writer);
        Path output = Paths.get(args[2], entry);
        Files.createDirectories(output.getParent());
        Files.write(output, writer.toByteArray());
    }

    private static void patchWidget(ClassNode tree) {
        repairNumbers(tree, "<init>", "()V", 524288);
        repairNumbers(tree, "is_enabled", "()Z", 10L);
        repairNumbers(tree, "is_visible", "()Z", 12L);
        repairNumbers(tree, "updateLocalTransform", "()V", -2500.0f);
        repairNumbers(tree, "getAbsAlpha", "()I", 255.0f);
        repairNumbers(tree, "invalidate", "()V", 48L, 48L);
        repairNumbers(tree, "paint", "(Lde/vw/mib/graphics/Graphics3D;Lde/vw/mib/widgets/models/ViewModel;"
                + "Lde/vw/mib/graphics/Rectangle;Lde/vw/mib/graphics/Rectangle;F)V",
                0x40000000, 0x80000000, 48L);

        MethodNode init = method(tree, "init", WIDGET_INIT);
        AbstractInsnNode alpha = null;
        AbstractInsnNode visible = null;
        for (AbstractInsnNode instruction : init.instructions.toArray()) {
            if (instruction.getOpcode() == PUTFIELD) {
                FieldInsnNode field = (FieldInsnNode)instruction;
                if (WIDGET.equals(field.owner) && "alpha".equals(field.name) && "S".equals(field.desc)) {
                    require(alpha == null, "Ambiguous widget alpha assignment");
                    alpha = previous(field);
                    require(alpha.getOpcode() == I2S && loads(previous(alpha), ILOAD, 2),
                            "Unexpected widget alpha assignment");
                }
            }
            if (calls(instruction, WIDGET, "setInternalStateFlag", "(IZ)V")) {
                AbstractInsnNode argument = previous(instruction);
                if (loads(argument, ILOAD, 11) && previous(argument).getOpcode() == ICONST_2) {
                    require(visible == null, "Ambiguous widget visibility assignment");
                    visible = instruction;
                }
            }
        }
        require(alpha != null && visible != null, "Missing widget initialization hook");
        InsnList opacity = new InsnList();
        opacity.add(new VarInsnNode(ALOAD, 8));
        opacity.add(new MethodInsnNode(INVOKESTATIC, QI, "alpha", "(ILjava/lang/String;)I", false));
        init.instructions.insertBefore(alpha, opacity);
        init.instructions.insertBefore(visible, visibility());

        MethodNode setter = method(tree, "set_visible", "(Z)V");
        InsnList before = new InsnList();
        before.add(new VarInsnNode(ILOAD, 1));
        before.add(visibility());
        before.add(new VarInsnNode(ISTORE, 1));
        setter.instructions.insert(before);
    }

    private static InsnList visibility() {
        InsnList instructions = new InsnList();
        instructions.add(new VarInsnNode(ALOAD, 0));
        instructions.add(new FieldInsnNode(GETFIELD, WIDGET, "name", "Ljava/lang/String;"));
        instructions.add(new MethodInsnNode(INVOKESTATIC, QI, "visible", "(ZLjava/lang/String;)Z", false));
        return instructions;
    }

    private static void patchCluster(ClassNode tree) {
        repairNumbers(tree, "getSubClassifier", "()I", 16777216);
        repairNumbers(tree, "getDefaultTargetId", "()I", 1200011);
        repairNumbers(tree, "registerOnModelEvents", "()V", 1073745192, 1073744867, 1073744868,
                1073745209, 1073745135, 1073745136, 1073744870, 1073745242, 1073745237,
                3400023, 2100013, 1073745134);
        repairNumbers(tree, "dsiCarKombiUpdateBCCurrentRange2", "(Lorg/dsi/ifc/global/CarBCCurrentRange;I)V", 0.621371d);
        repairNumbers(tree, "handleNegativeValues", "(FI)V", -0.9d, -0.1d);
        repairNumbers(tree, "getConsumptionMappingValueFor", "(F)F", -3276.8d, -3276.7d, -3276.6d, -3276.5d);
        repairNumbers(tree, "dsiCarEcoUpdateBCmEConsumption", "(IIII)V", 0.05d);
        repairNumbers(tree, "checkIfTemperatureIsInRangeOil", "(FI)Z", 50f, 150f, 120f, 310f);
        repairNumbers(tree, "checkTemperatureRangeOil", "(FI)F", 50f, 50f, 150f, 150f, 120f, 120f, 310f, 310f);
        repairNumbers(tree, "checkIfTemperatureIsInRangeCoolant", "(FI)Z", 50f, 130f, 120f, 280f);
        repairNumbers(tree, "checkTemperatureRangeCoolant", "(FI)F", 50f, 50f, 130f, 130f, 120f, 120f, 280f, 280f);
        repairNumbers(tree, "<clinit>", "()V", 65535, 6553.5d);

        String[] menus = {"BCMENUE_ONE", "BCMENUE_TWO", "BCMENUE_THREE"};
        for (int i = 0; i < menus.length; i++) {
            MethodNode update = method(tree, "dsiCarKombiUpdateBCMenue" + (i + 1) + "Config", "(" + MENU_CONFIG + "I)V");
            int originalCalls = 0;
            for (AbstractInsnNode instruction : update.instructions.toArray()) {
                if (calls(instruction, CLUSTER, "handleBCMenueConfig", "(" + MENU_CONFIG + ")V")) originalCalls++;
            }
            require(originalCalls == 1, "Unexpected stock cluster update " + update.name);
            InsnList hook = new InsnList();
            hook.add(new VarInsnNode(ALOAD, 0));
            hook.add(new VarInsnNode(ALOAD, 0));
            hook.add(new FieldInsnNode(GETFIELD, CLUSTER, "dsiCarKombi", "L" + DSI + ";"));
            hook.add(new VarInsnNode(ALOAD, 1));
            hook.add(new VarInsnNode(ILOAD, 2));
            hook.add(new FieldInsnNode(GETSTATIC, DSI, menus[i], "I"));
            hook.add(new MethodInsnNode(INVOKESTATIC, "hmi/speedwarning/SpeedWarning", "update",
                    "(Ljava/lang/Object;L" + DSI + ";" + MENU_CONFIG + "II)V", false));
            update.instructions.insert(hook);
        }
    }

    /**
     * Known literals restored by the previous patches from legacy JXE exports.
     * Keep correct input intact. Accept only a byte-reversed value or a known missing widget mask.
     */
    private static void repairNumbers(ClassNode owner, String name, String descriptor, Number... expected) {
        MethodNode method = method(owner, name, descriptor);
        int i = 0;
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (!(instruction instanceof LdcInsnNode)) continue;
            LdcInsnNode literal = (LdcInsnNode)instruction;
            if (!(literal.cst instanceof Number)) continue;
            require(i < expected.length, "Extra numeric literal in " + method.name);
            Number value = expected[i++];
            if (value.equals(literal.cst)) continue;
            boolean missingMask = WIDGET.equals(owner.name) && value instanceof Long
                    && (Integer.valueOf(0).equals(literal.cst) || Long.valueOf(0).equals(literal.cst));
            require(missingMask || reversed(value).equals(literal.cst), "Unexpected numeric literal in "
                    + method.name + ": " + literal.cst + ", expected " + value);
            literal.cst = value;
        }
        require(i == expected.length, "Missing numeric literal in " + method.name);
    }

    private static Number reversed(Number value) {
        if (value instanceof Integer) return Integer.reverseBytes(value.intValue());
        if (value instanceof Long) return Long.reverseBytes(value.longValue());
        if (value instanceof Float) return Float.intBitsToFloat(Integer.reverseBytes(Float.floatToRawIntBits(value.floatValue())));
        return Double.longBitsToDouble(Long.reverseBytes(Double.doubleToRawLongBits(value.doubleValue())));
    }

    private static MethodNode method(ClassNode owner, String name, String descriptor) {
        for (MethodNode candidate : owner.methods) {
            if (name.equals(candidate.name) && descriptor.equals(candidate.desc)) return candidate;
        }
        throw new IllegalStateException("Missing stock method " + owner.name + "." + name + descriptor);
    }

    private static boolean calls(AbstractInsnNode instruction, String owner, String name, String descriptor) {
        if (!(instruction instanceof MethodInsnNode)) return false;
        MethodInsnNode call = (MethodInsnNode)instruction;
        return owner.equals(call.owner) && name.equals(call.name) && descriptor.equals(call.desc);
    }

    private static AbstractInsnNode previous(AbstractInsnNode instruction) {
        AbstractInsnNode node = instruction.getPrevious();
        while (node != null && node.getOpcode() < 0) node = node.getPrevious();
        require(node != null, "Missing expected stock instruction");
        return node;
    }

    private static boolean loads(AbstractInsnNode instruction, int opcode, int slot) {
        return instruction.getOpcode() == opcode && ((VarInsnNode)instruction).var == slot;
    }

    private static void require(boolean test, String message) {
        if (!test) throw new IllegalStateException(message);
    }
}
