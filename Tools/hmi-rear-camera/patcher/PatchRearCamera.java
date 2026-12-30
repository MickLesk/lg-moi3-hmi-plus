import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.nio.file.*;
import java.util.*;

/**
 * Build-time patch of four supplier parking classes for RearCameraHooks.
 * usage: PatchRearCamera MAIN_JAR OUTPUT_DIRECTORY (needs asm and asm-tree on the classpath)
 * Stops when a supplier class does not contain exactly the expected places.
 */
public class PatchRearCamera {
    static final String HOOKS = "moi3/rearcamera/RearCameraHooks";
    static final String CTL = "de/vw/mib/appadapter/parking2/display/DisplayContentController";
    static final String DC = "de/vw/mib/asl/clientapi/carparking/display/DisplayContent";

    public static void main(String[] a) throws Exception {
        Path out = Paths.get(a[1]);
        java.util.zip.ZipFile main = new java.util.zip.ZipFile(a[0]);
        String[] targets = {
            "de/vw/mib/appadapter/parking2/display/DisplayContentViewModel",
            CTL,
            "generated/de/vw/mib/appui/parking2/internal/Parking2ActivityImpl",
            "generated/de/vw/mib/appui/parking2/internal/AppScriptWidget"};
        for (String t : targets) {
            byte[] b;
            try (java.io.InputStream in = main.getInputStream(main.getEntry(t + ".class"))) { b = in.readAllBytes(); }
            ClassNode cn = new ClassNode();
            new ClassReader(b).accept(cn, 0);
            int n;
            switch (t.substring(t.lastIndexOf('/') + 1)) {
                case "DisplayContentViewModel": n = viewModel(cn); expect(t, n, 1); break;
                case "DisplayContentController": n = controller(cn); expect(t, n, 2); break;
                case "Parking2ActivityImpl": n = activity(cn); expect(t, n, 3); break;
                default: n = scripts(cn); expect(t, n, 2); break;
            }
            ClassWriter cw = new ClassWriter(0);   // keep original frames + maxs; we only add stack-neutral or +1 sequences
            cn.accept(cw);
            Path o = out.resolve(t + ".class");
            Files.createDirectories(o.getParent());
            Files.write(o, cw.toByteArray());
            System.out.println("patched " + t + " sites=" + n);
        }
    }

    static void expect(String t, int n, int want) {
        if (n != want) throw new IllegalStateException(t + ": expected " + want + " patch sites, found " + n);
    }

    static MethodNode method(ClassNode cn, String name, String desc) {
        for (MethodNode m : cn.methods) if (m.name.equals(name) && (desc == null || m.desc.equals(desc))) return m;
        throw new IllegalStateException("method not found: " + name + desc);
    }

    /** updateDisplayContent(Z, DisplayContent): call RearCameraHooks.displayContent(this.displayController, valid, dc) before every return. */
    static int viewModel(ClassNode cn) {
        MethodNode m = method(cn, "updateDisplayContent", "(ZL" + DC + ";)V");
        int returns = 0;
        for (AbstractInsnNode i : m.instructions.toArray()) {
            if (i.getOpcode() != Opcodes.RETURN) continue;
            InsnList l = new InsnList();
            l.add(new VarInsnNode(Opcodes.ALOAD, 0));
            l.add(new FieldInsnNode(Opcodes.GETFIELD, cn.name, "displayController", "L" + CTL + ";"));
            l.add(new VarInsnNode(Opcodes.ILOAD, 1));
            l.add(new VarInsnNode(Opcodes.ALOAD, 2));
            l.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "displayContent", "(L" + CTL + ";ZL" + DC + ";)V", false));
            m.instructions.insertBefore(i, l);
            returns++;
        }
        m.maxStack = Math.max(m.maxStack, 3);
        return returns > 0 ? 1 : 0;
    }

    /** _mda_displayParkingAcknowledged(): call RearCameraHooks.acknowledged(this) before every return. */
    static int controller(ClassNode cn) {
        MethodNode m = method(cn, "_mda_displayParkingAcknowledged", "()V");
        int returns = 0;
        for (AbstractInsnNode i : m.instructions.toArray()) {
            if (i.getOpcode() != Opcodes.RETURN) continue;
            InsnList l = new InsnList();
            l.add(new VarInsnNode(Opcodes.ALOAD, 0));
            l.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "acknowledged", "(L" + CTL + ";)V", false));
            m.instructions.insertBefore(i, l);
            returns++;
        }
        m.maxStack = Math.max(m.maxStack, 1);
        if (returns == 0) return 0;
        MethodNode c = method(cn, "changePopup", "(I)V");
        if ((c.access & Opcodes.ACC_STATIC) != 0) throw new IllegalStateException("changePopup is static");
        InsnList h = new InsnList();
        h.add(new VarInsnNode(Opcodes.ILOAD, 1));
        h.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "popup", "(I)I", false));
        h.add(new VarInsnNode(Opcodes.ISTORE, 1));
        c.instructions.insert(h);
        c.maxStack = Math.max(c.maxStack, 1);
        return 2;
    }

    /** Parking view state entry actions: 2000000194 (car window state) = RearCameraHooks.windowState(leftContent, mainContent). */
    static int activity(ClassNode cn) {
        int a = windowSites(method(cn, "performStateEntryAction_subHapticParking2DynState", null));
        if (a != 2) throw new IllegalStateException("entry window state sites " + a);
        int b = windowSites(method(cn, "performInternalTransitionAction_subHapticParking2DynState00", null));
        if (b != 1) throw new IllegalStateException("transition 65 window state sites " + b);
        return a + b;
    }

    static int windowSites(MethodNode m) {
        int found = 0;
        for (AbstractInsnNode i : m.instructions.toArray()) {
            if (!(i instanceof LdcInsnNode) || !Integer.valueOf(2000000194).equals(((LdcInsnNode) i).cst)) continue;
            AbstractInsnNode a0 = real(i.getNext());
            AbstractInsnNode gf = a0 == null ? null : real(a0.getNext());
            AbstractInsnNode l141 = gf == null ? null : real(gf.getNext());
            AbstractInsnNode get = l141 == null ? null : real(l141.getNext());
            AbstractInsnNode set = get == null ? null : real(get.getNext());
            if (a0 != null && a0.getOpcode() == Opcodes.ALOAD && gf instanceof FieldInsnNode
                    && l141 instanceof LdcInsnNode && Integer.valueOf(2000000141).equals(((LdcInsnNode) l141).cst)
                    && get instanceof MethodInsnNode && ((MethodInsnNode) get).name.equals("getLocalHmiInt")
                    && set instanceof MethodInsnNode && ((MethodInsnNode) set).name.equals("setLocalHmiInt")) {
                InsnList l = new InsnList();
                l.add(new VarInsnNode(Opcodes.ALOAD, 0));
                l.add(new FieldInsnNode(Opcodes.GETFIELD, ((FieldInsnNode) gf).owner, ((FieldInsnNode) gf).name, ((FieldInsnNode) gf).desc));
                l.add(new LdcInsnNode(Integer.valueOf(2000000140)));
                l.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, ((MethodInsnNode) get).owner, "getLocalHmiInt", "(I)I", true));
                l.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "windowState", "(II)I", false));
                m.instructions.insert(get, l);
                m.maxStack = Math.max(m.maxStack, 6);
                found++;
            }
        }
        return found;
    }

    /** first real instruction at or after i (skips labels, line numbers, frames) */
    static AbstractInsnNode real(AbstractInsnNode i) {
        while (i != null && i.getOpcode() == -1) i = i.getNext();
        return i;
    }

    static int scripts(ClassNode cn) {
        int sites = 0;
        // ParkingContentVisibility: isPdcActive = inBoolean(3)
        MethodNode v = method(cn, "evalParkingViewContainerParkingContentScriptWidgetParkingContentVisibilityBehavior", "()V");
        int f = 0;
        for (AbstractInsnNode i : v.instructions.toArray()) {
            if (i.getOpcode() == Opcodes.ICONST_3 && real(i.getNext()) instanceof MethodInsnNode
                    && ((MethodInsnNode) real(i.getNext())).name.equals("inBoolean")) {
                v.instructions.insert(real(i.getNext()), new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "sensorsActive", "(Z)Z", false));
                f++;
            }
        }
        if (f != 1) throw new IllegalStateException("pdcActive sites " + f);
        sites++;
        // HideBtnOpsWhenBv: second outBoolean call is outBoolean(1, ...)
        MethodNode h = method(cn, "evalParkingViewContainerParkingContentContainerMiniOpsCommonWindowWidgetContainerOpscontentScriptWidgetHideBtnOpsWhenBvBehavior", "()V");
        List<MethodInsnNode> outs = new ArrayList<>();
        for (AbstractInsnNode i : h.instructions.toArray())
            if (i instanceof MethodInsnNode && ((MethodInsnNode) i).name.equals("outBoolean")) outs.add((MethodInsnNode) i);
        if (outs.size() != 3) throw new IllegalStateException("outBoolean calls " + outs.size());
        h.instructions.insertBefore(outs.get(1), new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "darkPanel", "(Z)Z", false));
        sites++;
        return sites;
    }
}
