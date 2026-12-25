package com.skyislands.social;

import com.sun.source.tree.*;
import com.sun.source.util.*;

import javax.lang.model.element.*;
import javax.tools.*;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;

/**
 * French for every player text. Reads the source with the Java compiler, follows every text that ends in {@link Fr}
 * (straight, or through a helper such as say(ctx, text)), puts "X" where a part changes and asks the real {@link Fr}
 * for the French. A text that comes back in English is missing. Run from the repo's folder.
 * With "all": staff texts too.
 */
public class FrenchTest {

    static Trees trees;
    static final String GAP = "\u0001";
    /** Where a text goes in: "Class.method#2" = its third argument. */
    static final Set<String> SINKS = new HashSet<>();
    static final Map<String, MethodTree> METHODS = new HashMap<>();
    static final Map<Element, Tree> VARS = new HashMap<>();
    static final Map<Element, ExpressionTree> LOOPS = new HashMap<>();
    static final Map<Element, List<ExpressionTree>> ASSIGNED = new HashMap<>();
    static final Map<Tree, CompilationUnitTree> UNIT = new IdentityHashMap<>();
    static final List<Object[]> CALLS = new ArrayList<>();   // {MethodInvocationTree, TreePath}

    static String key(ExecutableElement e) {
        return ((TypeElement) e.getEnclosingElement()).getQualifiedName() + "." + e;
    }

    public static void main(String[] args) throws Exception {
        boolean all = args.length > 0;
        Method parse = Fr.class.getDeclaredMethod("parse", String.class);
        parse.setAccessible(true);
        for (String f : new String[]{"fr-messages.txt", "fr-ui.txt"}) {
            parse.invoke(null, Files.readString(Path.of("src/main/resources/lang", f)));
        }
        var loaded = Fr.class.getDeclaredField("loaded");
        loaded.setAccessible(true);
        loaded.set(null, true);

        // the server's own lines: the full copy of before Pull #30 is put aside, somebody's own file is left alone
        Path dir = Files.createTempDirectory("fr"), own = dir.resolve("fr-messages.txt"), old = dir.resolve("fr-messages-old.txt");
        boolean fresh = Fr.ownLines(own).isEmpty() && Files.exists(own) && Files.readAllLines(own).stream().allMatch(l -> l.startsWith("#"));
        String copy = Files.readString(Path.of("src/main/resources/lang/fr-messages.txt"));
        Files.writeString(own, copy);
        boolean aside = Fr.ownLines(own).isEmpty() && Files.readString(old).equals(copy) && !Files.readString(own).equals(copy);
        String mine = Files.readString(own) + "Jump! => Hop !\n";
        Files.writeString(own, mine);
        boolean kept = Fr.ownLines(own).equals(mine) && Files.readString(own).equals(mine);
        for (Path p : List.of(own, old, dir)) Files.delete(p);
        System.out.println((fresh && aside && kept ? "ok   " : "FAIL ") + "the server's own French: " + (fresh ? "" : "no new file, ") + (aside ? "" : "the old copy still counts, ") + (kept ? "own lines stay" : "own lines are lost"));

        JavaCompiler jc = ToolProvider.getSystemJavaCompiler();
        StandardJavaFileManager fm = jc.getStandardFileManager(null, null, null);
        List<Path> files;
        try (var s = Files.walk(Path.of("src/main/java"))) {
            files = s.filter(p -> p.toString().endsWith(".java")).toList();
        }
        JavacTask task = (JavacTask) jc.getTask(null, fm, d -> { }, List.of("-proc:none", "-cp", System.getProperty("java.class.path")),
                null, fm.getJavaFileObjectsFromPaths(files));
        List<CompilationUnitTree> units = new ArrayList<>();
        task.parse().forEach(units::add);
        task.analyze();
        trees = Trees.instance(task);
        for (CompilationUnitTree u : units) scan(u);

        // helpers that pass their own text on
        for (boolean more = true; more; ) {
            more = false;
            for (Object[] c : CALLS) {
                for (ExpressionTree a : sinkArgs((MethodInvocationTree) c[0], (TreePath) c[1])) {
                    for (Element p : params(a, (TreePath) c[1])) {
                        ExecutableElement m = (ExecutableElement) p.getEnclosingElement();
                        if (SINKS.add(key(m) + "#" + m.getParameters().indexOf(p))) more = true;
                    }
                }
            }
        }
        // -Dfrench.dump=file writes every text with its French, to compare before and after a change
        StringBuilder dump = System.getProperty("french.dump") == null ? null : new StringBuilder();
        TreeMap<String, String> missing = new TreeMap<>();
        TreeMap<String, String> staff = new TreeMap<>(), half = new TreeMap<>();
        Set<String> checked = new HashSet<>();
        for (Object[] c : CALLS) {
            TreePath at = (TreePath) c[1];
            String file = Path.of(at.getCompilationUnit().getSourceFile().toUri()).getFileName().toString();
            long line = at.getCompilationUnit().getLineMap().getLineNumber(trees.getSourcePositions().getStartPosition(at.getCompilationUnit(), (Tree) c[0]));
            for (ExpressionTree a : sinkArgs((MethodInvocationTree) c[0], at)) {
                for (String t : eval(a, at, 0)) {
                    String plain = t.startsWith(Fr.PREFIX) ? t.substring(Fr.PREFIX.length()) : t;
                    if (plain.replace(GAP, "").chars().filter(Character::isLetter).count() < 3 || plain.matches("#[0-9a-f]{6}")) continue;   // "", "X: X", a colour
                    if (french(plain) || !checked.add(plain)) continue;
                    String sample = plain.replace(GAP, "7"), got = Fr.toFrench(sample);
                    if (!got.equals(sample) && ENGLISH.matcher(got.replaceAll("/[a-z][a-z ]*|[\"\u00ab][^\"\u00bb]*[\"\u00bb]|The Hollow Warden|The Floating Isles|Sky Islands", "")).find() && !staffOnly(at)) half.put(got, file + ":" + line);
                    if (dump != null) dump.append(plain.replace(GAP, "{}")).append("\n   ").append(got).append('\n');
                    if (!got.equals(sample) || same(sample)) continue;
                    (staffOnly(at) ? staff : missing).put(plain.replace(GAP, "{}"), file + ":" + line);
                }
            }
        }
        missing.forEach((t, w) -> System.out.println("FAIL no French: " + t + "   [" + w + "]"));
        if (dump != null) Files.writeString(Path.of(System.getProperty("french.dump")), dump);
        half.forEach((t, w) -> System.out.println("FAIL half French: " + t + "   [" + w + "]"));
        System.out.println((half.isEmpty() ? "ok   " : "FAIL ") + half.size() + " French texts with English left inside");
        TreeMap<String, String> around = new TreeMap<>();
        int shown = 0;
        for (Object[] c : CALLS) {
            TreePath at = (TreePath) c[1];
            ExpressionTree a = shown((MethodInvocationTree) c[0], at);
            if (a == null) continue;
            shown++;
            if (staffOnly(at) || staffPage(at)) continue;
            String file = Path.of(at.getCompilationUnit().getSourceFile().toUri()).getFileName().toString();
            long line = at.getCompilationUnit().getLineMap().getLineNumber(trees.getSourcePositions().getStartPosition(at.getCompilationUnit(), (Tree) c[0]));
            for (String t : eval(a, at, 0)) {
                String plain = t.startsWith(Fr.PREFIX) ? t.substring(Fr.PREFIX.length()) : t;
                if (plain.replace(GAP, "").chars().filter(Character::isLetter).count() < 3 || french(plain) || ALIKE.contains(plain.replace(GAP, "{}"))) continue;
                around.put(plain.replace(GAP, "{}"), file + ":" + line);
            }
        }
        around.forEach((t, w) -> System.out.println("FAIL shown without asking for the French: " + t + "   [" + w + "]"));
        System.out.println((around.isEmpty() && shown > 150 ? "ok   " : "FAIL ") + shown + " places that show a text, " + around.size() + " go around the French");
        if (all) staff.forEach((t, w) -> System.out.println("staff: " + t + "   [" + w + "]"));
        System.out.println((missing.isEmpty() && checked.size() > 500 ? "ok   " : "FAIL ") + checked.size() + " player texts checked, "
                + missing.size() + " without French (staff texts in English only: " + staff.size() + ")");
        System.exit(missing.isEmpty() && around.isEmpty() && half.isEmpty() && fresh && aside && kept ? 0 : 1);
    }

    /** Reads the same in French. */
    static final Set<String> ALIKE = Set.of("Page {} / {}", "[EN+FR] {}: {}");

    /** Words that are never French: a French line whose {} part kept an English sentence. */
    static final java.util.regex.Pattern ENGLISH = java.util.regex.Pattern.compile("(?i)\\b(the|your|you|yours|with|and|of|is|are|was|were|this|that|it|to|in|by|from|has|have|had|won|island|islands|blocks?|days?|hours?|ask|please|switch|switching|open|now|here|again|yet|more|until|when|if|but|they|them|their|who|what|where|first|last|next|players?|someone|nobody|stalls?|free|each|can|can't|isn't|don't|won't|been|be|at|for|not|no longer|kept|wait|click|press|type|use|used|nothing|already|only|ago|north|south|east|west|owner|friends?|online|sold|bought|price|empty|full|yes|new|old|all|any|other|one|two|than|every|week|today|minutes? ago)\\b");

    /** Pull #29: the text of a call that puts one straight on a player's screen (menu, chat, title, floating text), or null. */
    static ExpressionTree shown(MethodInvocationTree m, TreePath at) {
        if (!(trees.getElement(at) instanceof ExecutableElement x) || !(x.getEnclosingElement() instanceof TypeElement t)) return null;
        String cls = t.getSimpleName().toString(), n = x.getSimpleName().toString();
        List<? extends ExpressionTree> a = m.getArguments();
        if (inFr(at)) return null;
        if (cls.equals("UICommandBuilder") && n.equals("set") && a.size() == 2 && x.getParameters().get(1).asType().toString().endsWith("String")) {
            for (String sel : eval(a.get(0), at, 0)) if (sel.endsWith("Text")) return a.get(1);
            return null;
        }
        if (cls.equals("Message") && n.equals("raw") && a.size() == 1) return a.get(0);
        return null;
    }

    static boolean inFr(TreePath p) {
        return p.getCompilationUnit().getSourceFile().getName().replace('\\', '/').endsWith("social/Fr.java");
    }

    /** Pages only admins can open, in English on purpose. */
    static boolean staffPage(TreePath p) {
        return p.getCompilationUnit().getSourceFile().getName().replace('\\', '/').contains("/checklist/");
    }

    /** Already French: the code picked the language itself. */
    static boolean french(String s) {
        return s.matches("(?s).*[éèêàçùîôûÉÀœ].*") || s.matches("(?is).*\\b(le|la|les|un|une|des|du|ton|ta|tes|pas|dans|pour|avec|sur|est|tu|ce)\\b.*")
                && !s.matches("(?is).*\\b(the|your|you|is|to|a|in|of|and|for|on)\\b.*");
    }

    /** The French line exists and reads the same as the English one ("Surface"). */
    static boolean same(String s) {
        try {
            var f = Fr.class.getDeclaredField("EXACT");
            f.setAccessible(true);
            if (((Map<?, ?>) f.get(null)).containsKey(s)) return true;
            var p = Fr.class.getDeclaredField("PATTERNS");
            p.setAccessible(true);
            for (Object o : (List<?>) p.get(null)) if (((java.util.regex.Pattern) ((Object[]) o)[0]).matcher(s).matches()) return true;
            return s.matches(" *7 h 7 min");
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    static boolean staffOnly(TreePath p) {
        String src = Path.of(p.getCompilationUnit().getSourceFile().toUri()).getFileName().toString();
        for (; p != null; p = p.getParentPath()) {
            // the staff's half of files that also have a player's half
            if (p.getLeaf() instanceof MethodTree m && STAFF.contains(src + ":" + m.getName())) return true;
            if (p.getLeaf() instanceof ClassTree c && STAFF.contains(src + ":" + c.getSimpleName())) return true;
            if (p.getLeaf() instanceof ClassTree c) {
                String ext = String.valueOf(c.getSimpleName());
                String unit = Path.of(p.getCompilationUnit().getSourceFile().toUri()).getFileName().toString();
                if (unit.contains("Admin") || unit.matches("(ModCommand|ModerationCommands|ReportsAction|BoardCommands|StallSetup|Rollback|CardAdmin).*") || ext.contains("Admin") || ext.startsWith("ReportsA") || ext.equals("ReportsCmd")) return true;
            }
        }
        return false;
    }

    static final Set<String> STAFF = Set.of("ReportCommands.java:list", "ReportCommands.java:action", "ReportCommands.java:view",
            "ReportCommands.java:tp", "ReportCommands.java:close", "Ranks.java:RankCmd", "ShrineService.java:Rebuild",
            "VoteCommands.java:VoteReset", "VoteCommands.java:TrophyCmd",
            // /iadmin's test delivery
            "ChestDelivery.java:spawnHeld", "ChestDelivery.java:step", "ChestDelivery.java:frozen", "ChestDelivery.java:waitForPlayer");

    static List<ExpressionTree> sinkArgs(MethodInvocationTree m, TreePath at) {
        List<ExpressionTree> out = new ArrayList<>();
        Element e = trees.getElement(at);
        if (!(e instanceof ExecutableElement x) || !(x.getEnclosingElement() instanceof TypeElement t)) return out;
        String cls = t.getQualifiedName().toString(), n = x.getSimpleName().toString();
        List<? extends ExpressionTree> a = m.getArguments();
        if (cls.equals("com.skyislands.social.Fr")) {
            if ((n.equals("raw") || n.equals("text")) && a.size() == 2) out.add(a.get(1));
            else if (n.equals("toFrench")) out.add(a.get(0));
            else if (n.equals("ui")) for (int i = 3; i < a.size(); i += 2) out.add(a.get(i));
            return out;
        }
        for (int i = 0; i < a.size(); i++) if (SINKS.contains(key(x) + "#" + i)) out.add(a.get(i));
        return out;
    }

    /** The parameters of the enclosing method that this text is made of. */
    static Set<Element> params(ExpressionTree e, TreePath at) {
        Set<Element> out = new HashSet<>();
        TreePath in = trees.getPath(at.getCompilationUnit(), e);
        new TreePathScanner<Void, Void>() {
            @Override
            public Void visitIdentifier(IdentifierTree t, Void v) {
                Element x = trees.getElement(getCurrentPath());
                if (x != null && x.getKind() == ElementKind.PARAMETER && x.getEnclosingElement() instanceof ExecutableElement
                        && x.asType().toString().endsWith("String")) out.add(x);
                return null;
            }

            @Override
            public Void visitMethodInvocation(MethodInvocationTree t, Void v) {
                return null;   // a changed text isn't the parameter's any more
            }

            @Override
            public Void visitConditionalExpression(ConditionalExpressionTree t, Void v) {
                scan(t.getTrueExpression(), v);
                return scan(t.getFalseExpression(), v);
            }
        }.scan(in, null);
        // only when the text is the parameter, or the parameter after a fixed start
        if (e instanceof BinaryTree b && !(b.getRightOperand() instanceof IdentifierTree)) out.clear();
        return out;
    }

    static void scan(CompilationUnitTree u) {
        new TreePathScanner<Void, Void>() {
            @Override
            public Void visitMethodInvocation(MethodInvocationTree t, Void v) {
                CALLS.add(new Object[]{t, getCurrentPath()});
                return super.visitMethodInvocation(t, v);
            }

            @Override
            public Void visitMethod(MethodTree t, Void v) {
                if (trees.getElement(getCurrentPath()) instanceof ExecutableElement e) {
                    METHODS.put(key(e), t);
                    UNIT.put(t, u);
                }
                return super.visitMethod(t, v);
            }

            @Override
            public Void visitVariable(VariableTree t, Void v) {
                Element e = trees.getElement(getCurrentPath());
                if (e != null && t.getInitializer() != null) {
                    VARS.put(e, t.getInitializer());
                    UNIT.put(t.getInitializer(), u);
                }
                return super.visitVariable(t, v);
            }

            @Override
            public Void visitAssignment(AssignmentTree t, Void v) {
                Element e = trees.getElement(new TreePath(getCurrentPath(), t.getVariable()));
                if (e != null) {
                    ASSIGNED.computeIfAbsent(e, k -> new ArrayList<>()).add(t.getExpression());
                    UNIT.put(t.getExpression(), u);
                }
                return super.visitAssignment(t, v);
            }

            @Override
            public Void visitEnhancedForLoop(EnhancedForLoopTree t, Void v) {
                Element e = trees.getElement(new TreePath(getCurrentPath(), t.getVariable()));
                if (e != null) {
                    LOOPS.put(e, t.getExpression());
                    UNIT.put(t.getExpression(), u);
                }
                return super.visitEnhancedForLoop(t, v);
            }
        }.scan(u, null);
    }

    static TreePath path(Tree t, TreePath near) {
        CompilationUnitTree u = UNIT.getOrDefault(t, near.getCompilationUnit());
        TreePath p = trees.getPath(u, t);
        return p == null ? near : p;
    }

    static final Set<String> GAPS = Set.of(GAP);

    /** Every text an expression can be, with GAP for the parts that change. */
    static Set<String> eval(Tree e, TreePath near, int depth) {
        if (e == null || depth > 9) return GAPS;
        TreePath at = path(e, near);
        Set<String> out = new LinkedHashSet<>();
        switch (e) {
            case LiteralTree l -> out.add(l.getValue() instanceof String s ? s : l.getValue() == null ? "" : GAP);
            case ParenthesizedTree p -> out.addAll(eval(p.getExpression(), at, depth + 1));
            case ConditionalExpressionTree c -> {
                boolean lang = c.getCondition().toString().matches("(?s).*(\\bfr\\b|FR\\b|[fF]rench).*");
                if (lang) return GAPS;   // the code picks the language itself
                out.addAll(eval(c.getTrueExpression(), at, depth + 1));
                out.addAll(eval(c.getFalseExpression(), at, depth + 1));
            }
            case BinaryTree b when b.getKind() == Tree.Kind.PLUS -> {
                Set<String> l = eval(b.getLeftOperand(), at, depth), r = eval(b.getRightOperand(), at, depth);
                if (l.size() * r.size() > 400) return GAPS;
                for (String x : l) for (String y : r) out.add((x + y).replace(GAP + GAP, GAP));
            }
            case ArrayAccessTree a -> out.addAll(items(a.getExpression(), at, depth + 1));
            case IdentifierTree i -> out.addAll(var(trees.getElement(at), at, depth + 1));
            case MemberSelectTree m -> out.addAll(var(trees.getElement(at), at, depth + 1));
            case SwitchExpressionTree s -> {
                for (CaseTree k : s.getCases()) if (k.getBody() instanceof ExpressionTree x) out.addAll(eval(x, at, depth + 1));
            }
            case MethodInvocationTree m -> {
                if (trees.getElement(at) instanceof ExecutableElement x && METHODS.get(key(x)) != null
                        && x.getReturnType().toString().endsWith("String") && !key(x).startsWith("com.skyislands.social.Fr.")) {
                    MethodTree mt = METHODS.get(key(x));
                    if (String.valueOf(mt.getBody()).matches("(?s).*(Lang\\.FR|\"fr\"\\.equals|isFrench\\().*")) return GAPS;   // it picks the language itself
                    TreePath mp = path(mt, near);
                    new TreePathScanner<Void, Void>() {
                        @Override
                        public Void visitReturn(ReturnTree r, Void v) {
                            if (out.size() < 200) out.addAll(eval(r.getExpression(), getCurrentPath(), depth + 3));
                            return null;
                        }

                        @Override
                        public Void visitLambdaExpression(LambdaExpressionTree t, Void v) {
                            return null;
                        }

                        @Override
                        public Void visitClass(ClassTree t, Void v) {
                            return null;
                        }
                    }.scan(mp, null);
                }
            }
            default -> { }
        }
        return out.isEmpty() ? GAPS : out;
    }

    static Set<String> var(Element v, TreePath at, int depth) {
        if (!(v instanceof VariableElement x)) return GAPS;
        if (x.getConstantValue() instanceof String s) return Set.of(s);
        if (!x.asType().toString().endsWith("String")) return GAPS;
        Set<String> out = new LinkedHashSet<>();
        if (LOOPS.containsKey(v)) return items(LOOPS.get(v), at, depth);
        if (VARS.containsKey(v)) out.addAll(eval(VARS.get(v), at, depth));
        for (ExpressionTree e : ASSIGNED.getOrDefault(v, List.of())) if (!e.toString().contains(v + " +")) out.addAll(eval(e, at, depth));
        return out.isEmpty() ? GAPS : out;
    }

    /** The texts inside an array or a List.of(...). */
    static Set<String> items(Tree e, TreePath near, int depth) {
        if (depth > 9) return GAPS;
        TreePath at = path(e, near);
        Set<String> out = new LinkedHashSet<>();
        if (e instanceof NewArrayTree a) {
            for (ExpressionTree x : a.getInitializers() == null ? List.<ExpressionTree>of() : a.getInitializers()) {
                out.addAll(x instanceof NewArrayTree ? items(x, at, depth + 1) : eval(x, at, depth + 1));
            }
        } else if (e instanceof MethodInvocationTree m && m.getMethodSelect().toString().matches("(List|Set|Arrays)\\.(of|asList)")) {
            for (ExpressionTree x : m.getArguments()) out.addAll(eval(x, at, depth + 1));
        } else if (e instanceof IdentifierTree || e instanceof MemberSelectTree) {
            Element v = trees.getElement(at);
            if (v != null && VARS.containsKey(v)) return items(VARS.get(v), at, depth + 1);
        } else if (e instanceof ArrayAccessTree a) return items(a.getExpression(), at, depth + 1);
        return out.isEmpty() ? GAPS : out;
    }
}
