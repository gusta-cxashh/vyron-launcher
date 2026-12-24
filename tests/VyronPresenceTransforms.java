import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarFile;
import dev.vyron.client.launch.VyronTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.objectweb.asm.tree.analysis.SimpleVerifier;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.util.CheckClassAdapter;

public final class VyronPresenceTransforms {
    // LaunchWrapper defines the transformed classes without mixing JAR signers.
    private static final class GameLoader extends ClassLoader implements AutoCloseable {
        private final JarFile vanilla, optifine;
        GameLoader(String minecraft, String optifine) throws Exception {
            super(VyronPresenceTransforms.class.getClassLoader());
            this.vanilla = new JarFile(minecraft);
            this.optifine = optifine == null ? null : new JarFile(optifine);
        }
        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            String path = name.replace('.', '/') + ".class";
            java.util.jar.JarEntry entry = optifine == null ? null : optifine.getJarEntry(path);
            JarFile source = optifine;
            if (entry == null) { entry = vanilla.getJarEntry(path); source = vanilla; }
            if (entry == null) throw new ClassNotFoundException(name);
            try {
                byte[] bytes = read(source.getInputStream(entry));
                return defineClass(name, bytes, 0, bytes.length);
            } catch (Exception e) { throw new ClassNotFoundException(name, e); }
        }
        public void close() throws Exception {
            try { vanilla.close(); } finally { if (optifine != null) optifine.close(); }
        }
    }
    private static void verifyNameHook(ClassNode node, String minecraftJar, String optifineJar) throws Exception {
        try (GameLoader loader = new GameLoader(minecraftJar, optifineJar)) {
            for (MethodNode method : node.methods) {
                if (!method.name.equals("b") || !method.desc.equals("(Lpr;DDD)V")) continue;
                SimpleVerifier verifier = new SimpleVerifier();
                verifier.setClassLoader(loader);
                new Analyzer(verifier).analyze(node.name, method);
                // Prove the regression test catches the original reversed argument order.
                for (org.objectweb.asm.tree.AbstractInsnNode insn : method.instructions.toArray()) {
                    if (insn instanceof MethodInsnNode && ((MethodInsnNode) insn).name.equals("entityName")
                            && ((MethodInsnNode) insn).owner.equals("dev/vyron/client/PlayerPresence")) {
                        method.instructions.insertBefore(insn, new org.objectweb.asm.tree.InsnNode(Opcodes.SWAP));
                        try {
                            SimpleVerifier broken = new SimpleVerifier();
                            broken.setClassLoader(loader);
                            new Analyzer(broken).analyze(node.name, method);
                            throw new AssertionError("Verifier missed reversed name/entity arguments");
                        } catch (AnalyzerException expected) {
                            System.out.println("Rejected reversed name/entity arguments");
                        } finally {
                            method.instructions.remove(insn.getPrevious());
                        }
                        return;
                    }
                }
                throw new AssertionError("Missing entityName call");
            }
            throw new AssertionError("Missing name rendering method");
        }
    }
    private static byte[] read(InputStream input) throws Exception {
        if (input == null) throw new IllegalStateException("Missing class");
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    public static void main(String[] args) throws Exception {
        String[][] targets = {
            {"awh", "tabName"}, {"bjl", "entityName"}, {"avn", "drawGlyph"}, {"bkp", "capeTexture", "allowCapeGate"}
        };
        ClassNode hooks = new ClassNode();
        new ClassReader(read(VyronPresenceTransforms.class.getResourceAsStream(
            "/dev/vyron/client/PlayerPresence.class"))).accept(hooks, 0);
        Map<String, Boolean> signatures = new HashMap<String, Boolean>();
        for (MethodNode method : hooks.methods) signatures.put(method.name + method.desc, true);
        ClassNode cosmeticsHooks = new ClassNode();
        new ClassReader(read(VyronPresenceTransforms.class.getResourceAsStream(
            "/dev/vyron/client/PlayerCosmetics.class"))).accept(cosmeticsHooks, 0);
        Map<String, Boolean> cosmeticSignatures = new HashMap<String, Boolean>();
        for (MethodNode method : cosmeticsHooks.methods) cosmeticSignatures.put(method.name + method.desc, true);
        try (JarFile minecraft = new JarFile(args[0])) {
            for (String[] target : targets) {
                byte[] original = read(minecraft.getInputStream(minecraft.getJarEntry(target[0] + ".class")));
                byte[] result = new VyronTransformer().transform(target[0], target[0], original);
                if (result == original) throw new AssertionError("Unchanged " + target[0]);
                new ClassReader(result).accept(new CheckClassAdapter(new ClassWriter(0)), 0);
                ClassNode node = new ClassNode();
                new ClassReader(result).accept(node, 0);
                Map<String, Integer> calls = new HashMap<String, Integer>();
                for (MethodNode method : node.methods) {
                    if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0)
                        new Analyzer(new BasicVerifier()).analyze(node.name, method);
                    for (org.objectweb.asm.tree.AbstractInsnNode insn : method.instructions.toArray()) {
                        if (!(insn instanceof MethodInsnNode)) continue;
                        MethodInsnNode call = (MethodInsnNode) insn;
                        if (call.owner.equals("dev/vyron/client/PlayerCosmetics")) {
                            if (!cosmeticSignatures.containsKey(call.name + call.desc))
                                throw new AssertionError("Missing cosmetic hook " + call.name + call.desc);
                            calls.put(call.name, calls.containsKey(call.name) ? calls.get(call.name) + 1 : 1);
                            continue;
                        }
                        if (!call.owner.equals("dev/vyron/client/PlayerPresence")) continue;
                        if (!signatures.containsKey(call.name + call.desc))
                            throw new AssertionError("Missing hook " + call.name + call.desc);
                        calls.put(call.name, calls.containsKey(call.name) ? calls.get(call.name) + 1 : 1);
                    }
                }
                for (int i = 1; i < target.length; i++)
                    if (!calls.containsKey(target[i])) throw new AssertionError("Missing " + target[i]);
                if (target[0].equals("bkp") && calls.get("allowCapeGate") < 2)
                    throw new AssertionError("Cape must bypass both vanilla-only gates");
                if (target[0].equals("bjl")) verifyNameHook(node, args[0], null);
                System.out.println("Verified " + target[0] + " " + calls);
            }
            if (args.length > 1) {
                try (JarFile optifine = new JarFile(args[1])) {
                    if (optifine.getJarEntry("bjl.class") == null) throw new AssertionError("Missing OptiFine bjl");
                    byte[] original = read(optifine.getInputStream(optifine.getJarEntry("bjl.class")));
                    byte[] result = new VyronTransformer().transform("bjl", "bjl", original);
                    ClassNode node = new ClassNode();
                    new ClassReader(result).accept(node, 0);
                    verifyNameHook(node, args[0], args[1]);
                    System.out.println("Verified OptiFine name rendering");
                    byte[] cape = read(optifine.getInputStream(optifine.getJarEntry("bkp.class")));
                    ClassNode capeNode = new ClassNode();
                    new ClassReader(new VyronTransformer().transform("bkp", "bkp", cape)).accept(capeNode, 0);
                    int gates = 0;
                    for (MethodNode method : capeNode.methods)
                        for (org.objectweb.asm.tree.AbstractInsnNode insn : method.instructions.toArray())
                            if (insn instanceof MethodInsnNode && ((MethodInsnNode)insn).name.equals("allowCapeGate")) gates++;
                    if (gates < 2) throw new AssertionError("Missing OptiFine cape gates");
                    System.out.println("Verified OptiFine cape gates");
                }
            }
        }
    }
}
