import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import jdk.internal.org.objectweb.asm.ClassReader;
import jdk.internal.org.objectweb.asm.Opcodes;
import jdk.internal.org.objectweb.asm.tree.AbstractInsnNode;
import jdk.internal.org.objectweb.asm.tree.ClassNode;
import jdk.internal.org.objectweb.asm.tree.FieldInsnNode;
import jdk.internal.org.objectweb.asm.tree.MethodInsnNode;
import jdk.internal.org.objectweb.asm.tree.MethodNode;
import sun.misc.Unsafe;

/** Behaviour checks against the actual class overrides in the packaged JARs. */
public final class VerifyOptionalPatches {
    public static void main(String[] args) throws Exception {
        Field singleton = field(Unsafe.class, "theUnsafe");
        Unsafe unsafe = (Unsafe)singleton.get(null);
        if (!"QiChargeIcon".equals(args[0])) checkSpeedWarning(unsafe);
        if (!"SpeedWarnFix".equals(args[0])) checkQi(unsafe);
    }

    private static void checkSpeedWarning(Unsafe unsafe) throws Exception {
        Class<?> target = Class.forName("de.vw.mib.asl.internal.car.bordcomputer.ASLCarBordComputerHsmTarget");
        Class<?> dsi = Class.forName("org.dsi.ifc.carkombi.DSICarKombi");
        Class<?> configuration = Class.forName("org.dsi.ifc.carkombi.BCMenueConfiguration");
        Class<?> patch = Class.forName("hmi.speedwarning.SpeedWarning");
        checkClusterHooks(target);
        List<Object[]> writes = new ArrayList<>();
        Object service = proxy(dsi, (object, method, args) -> {
            require("setBCMenueConfig".equals(method.getName()), "unexpected cluster command");
            writes.add(args);
            return null;
        });
        Object instance = unsafe.allocateInstance(target);
        int menu = dsi.getField("BCMENUE_ONE").getInt(null);
        int otherMenu = dsi.getField("BCMENUE_TWO").getInt(null);
        Object state = method(patch, "stateFor", Object.class).invoke(null, instance);
        long[] lastAttempt = (long[]) field(patch, "lastAttempt").get(state);

        Object disabled = configuration.newInstance();
        Field enabled = configuration.getField("speedWarningFIS");
        for (Field setting : configuration.getFields()) {
            if (setting.getType() == boolean.class && !setting.equals(enabled)
                    && !java.lang.reflect.Modifier.isStatic(setting.getModifiers()))
                setting.setBoolean(disabled, true);
        }
        Method update = method(patch, "update", Object.class, dsi, configuration, int.class, int.class);
        update.invoke(null, instance, service, disabled, 0, menu);
        require(writes.isEmpty(), "invalid DSI payload wrote to cluster");
        update.invoke(null, instance, service, disabled, 1, menu);
        require(writes.size() == 1 && Integer.valueOf(menu).equals(writes.get(0)[1]), "wrong menu or request count");
        Object request = writes.get(0)[0];
        require(enabled.getBoolean(request) && !enabled.getBoolean(disabled), "original DSI payload was modified");
        for (Field setting : configuration.getFields()) {
            if (setting.getType() == boolean.class && !setting.equals(enabled))
                require(setting.getBoolean(request) == setting.getBoolean(disabled), "lost " + setting.getName());
        }
        update.invoke(null, instance, service, disabled, 1, menu);
        require(writes.size() == 1, "repeated updates bypassed the retry interval");
        for (int i = 0; i < 3; i++) {
            lastAttempt[menu] = System.currentTimeMillis() - 6000;
            update.invoke(null, instance, service, disabled, 1, menu);
        }
        require(writes.size() == 3, "retry series must stop after three requests");
        update.invoke(null, instance, service, disabled, 1, otherMenu);
        require(writes.size() == 4, "retry state must be independent per menu");
        update.invoke(null, instance, service, request, 1, menu);
        require(writes.size() == 4, "confirmation must not write");
        update.invoke(null, instance, service, disabled, 1, menu);
        require(writes.size() == 5, "confirmation must reset the retry series");
    }

    private static void checkClusterHooks(Class<?> target) throws Exception {
        ClassNode code = bytecode(target);
        String[] menus = {"BCMENUE_ONE", "BCMENUE_TWO", "BCMENUE_THREE"};
        for (int i = 0; i < menus.length; i++) {
            MethodNode method = find(code, "dsiCarKombiUpdateBCMenue" + (i + 1) + "Config", 2);
            boolean hook = false;
            boolean stock = false;
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode)instruction;
                if ("hmi/speedwarning/SpeedWarning".equals(call.owner) && "update".equals(call.name)) {
                    require(!hook && !stock && call.getOpcode() == Opcodes.INVOKESTATIC, "unexpected cluster hook");
                    FieldInsnNode menu = (FieldInsnNode)call.getPrevious();
                    require(menu.getOpcode() == Opcodes.GETSTATIC && menus[i].equals(menu.name), "wrong injected menu");
                    hook = true;
                }
                if (code.name.equals(call.owner) && "handleBCMenueConfig".equals(call.name)) stock = true;
            }
            require(hook && stock, "cluster hook and stock handler must both run");
        }
    }

    private static void checkQi(Unsafe unsafe) throws Exception {
        Class<?> widget = Class.forName("de.vw.mib.widgets.AbstractWidget");
        Class<?> serviceManager = Class.forName("de.vw.mib.widgets.internal.ServiceManager");
        Field configuration = serviceManager.getField("configurationManager");
        String qi = "Cl_5.4_WirelessCharging";
        Object instance = unsafe.allocateInstance(Class.forName("de.vw.mib.widgets.Container"));
        Class<?> insets = Class.forName("de.vw.mib.graphics.Insets");
        Class<?> easing = Class.forName("[Lde.vw.mib.animation.easing.EasingParams;");
        Method init = method(widget, "init", boolean.class, int.class, boolean.class, easing, boolean.class,
                int.class, boolean.class, String.class, int.class, insets, boolean.class, int.class, int.class, int.class);
        Method visible = method(widget, "is_visible");
        Field alpha = field(widget, "alpha");
        MethodNode setter = find(bytecode(widget), "set_visible", 1);
        require(java.util.Arrays.stream(setter.instructions.toArray()).anyMatch(instruction ->
                instruction instanceof MethodInsnNode && "hmi/qi/ChargeIcon".equals(((MethodInsnNode)instruction).owner)
                && "visible".equals(((MethodInsnNode)instruction).name)), "visibility setter hook missing");

        configuration.set(null, null);
        initializeWidget(init, instance, qi, 90, true);
        require((Boolean)visible.invoke(instance), "configuration unavailable must use stock visibility");
        require(alpha.getShort(instance) == 90, "nonzero opacity was changed");
        for (boolean coded : new boolean[] {true, false}) {
            configuration.set(null, proxy(configuration.getType(), (object, method, args) -> {
                require("isFeatureFlagSet".equals(method.getName()) && Integer.valueOf(435).equals(args[0]),
                        "wrong wireless charging flag");
                return coded;
            }));
            initializeWidget(init, instance, qi, 0, !coded);
            require((Boolean)visible.invoke(instance) == coded, "visibility did not follow coding");
            require(alpha.getShort(instance) == 255, "coded icon stayed transparent");
        }
        initializeWidget(init, instance, "other", 0, true);
        require((Boolean)visible.invoke(instance) && alpha.getShort(instance) == 0,
                "unrelated widget visibility or opacity was changed");
    }

    private static void initializeWidget(Method init, Object widget, String name, int alpha, boolean visible)
            throws Exception {
        init.invoke(widget, true, alpha, true, null, true, 20, true, name, 1, null, visible, 20, 0, 0);
    }

    private static ClassNode bytecode(Class<?> type) throws Exception {
        ClassNode code = new ClassNode(Opcodes.ASM5);
        try (java.io.InputStream input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            new ClassReader(input).accept(code, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        require(code.version == Opcodes.V1_3, "patched class must target J9");
        return code;
    }

    private static MethodNode find(ClassNode code, String name, int argumentCount) {
        for (MethodNode method : code.methods) {
            if (method.name.equals(name) && jdk.internal.org.objectweb.asm.Type.getArgumentTypes(method.desc).length == argumentCount)
                return method;
        }
        throw new AssertionError("Missing method " + name);
    }

    private static Object proxy(Class<?> type, java.lang.reflect.InvocationHandler handler) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler);
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field result = owner.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }

    private static Method method(Class<?> owner, String name, Class<?>... args) throws Exception {
        Method result = owner.getDeclaredMethod(name, args);
        result.setAccessible(true);
        return result;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
