import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.*;
import java.util.zip.*;
import javax.lang.model.element.Modifier;
import javax.tools.*;

/**
 * Makes the JAR of stub files that say what can be null in the JDK, out of an annotated JDK: JSpecify's, or the Checker Framework's (README.md). It only parses: nothing of the JDK is compiled.
 *
 * <pre>java JdkNullness.java &lt;folder of the JDK&gt; &lt;its revision&gt; &lt;out.jar&gt;</pre>
 *
 * <p>A class that somebody has gone through says so ({@code @NullMarked}, or Checker's {@code @AnnotatedFor("nullness")}), and is {@code @NullMarked} here: what has no {@code @Nullable} in it is never null, and the file has all
 * of its members that have one. Of any other class only the members with an annotation are there, and nothing is known of the rest.
 *
 * <p>The same source gives the same bytes: whoever downloads the JAR knows its checksum.
 */
public class JdkNullness {
    /** What a caller sees of the JDK. The rest of it says nothing about null, or is for nobody else. */
    private static final List<String> MODULES = List.of("java.base", "java.desktop", "java.logging", "java.management", "java.net.http", "java.prefs", "java.sql", "java.xml");

    private static final Set<String> NULLABLE = Set.of("Nullable", "MonotonicNonNull");

    /** The JDK's license, which goes with whatever is made of it. */
    private static final List<String> LICENSE = List.of("LICENSE", "ASSEMBLY_EXCEPTION", "ADDITIONAL_LICENSE_INFO");

    private int classes, marked, members;

    public static void main(String[] args) throws Exception {
        new JdkNullness().run(Path.of(args[0]), args[1], Path.of(args[2]));
    }

    private void run(Path jdk, String revision, Path out) throws Exception {
        var entries = new TreeMap<String, byte[]>();
        for (String name : LICENSE) {
            // Git can have given it the line ends of Windows
            entries.put(name, Files.readString(jdk.resolve(name)).replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        }
        entries.put("SOURCE", ("What can be null in the JDK, made by JdkNullness.java of Chord from revision " + revision + " of an annotated JDK: https://github.com/jspecify/jdk\n"
            + "It is under the license of that JDK, the GNU General Public License, version 2, with the Classpath Exception: LICENSE, ASSEMBLY_EXCEPTION and ADDITIONAL_LICENSE_INFO beside this file.\n").getBytes(StandardCharsets.UTF_8));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        for (String module : MODULES) {
            Path root = jdk.resolve("src").resolve(module).resolve("share/classes");
            if (!Files.isDirectory(root)) {
                throw new IOException("no " + root);
            }

            List<JavaFileObject> files;
            try (Stream<Path> found = Files.walk(root)) {
                files = found.filter(file -> file.toString().endsWith(".java") && isOfTheApi(root.relativize(file))).sorted(Comparator.comparing(file -> root.relativize(file).toString().replace('\\', '/')))
                    .<JavaFileObject>map(JdkNullness::open).toList();
            }

            var problems = new DiagnosticCollector<JavaFileObject>();
            var task = (JavacTask) compiler.getTask(null, null, problems, List.of("-proc:none", "--enable-preview", "--release", "" + Runtime.version().feature()), null, files);
            var text = new StringBuilder("// What can be null in ").append(module).append(". See SOURCE.\n");
            for (CompilationUnitTree unit : task.parse()) {
                if (unit.getPackage() == null) {
                    continue; // module-info
                }

                var body = new StringBuilder();
                for (Tree type : unit.getTypeDecls()) {
                    if (type instanceof ClassTree declared) {
                        write(declared, false, false, "", body);
                    }
                }

                if (!body.isEmpty()) {
                    text.append("\npackage ").append(unit.getPackageName()).append(";\n").append(body);
                }
            }

            for (var problem : problems.getDiagnostics()) {
                if (problem.getKind() == Diagnostic.Kind.ERROR) {
                    throw new IOException(problem.toString());
                }
            }

            entries.put("nullness/" + module + ".astub", text.toString().getBytes(StandardCharsets.UTF_8));
        }

        write(entries, out);
        System.out.printf("%d classes, %d of them gone through for nullness, %d members with an annotation%n", classes, marked, members);
        System.out.println(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(out))) + "  " + out.getFileName());
    }

    /** Not compressed: how small something gets is the matter of a library that is another one elsewhere. */
    private static void write(SortedMap<String, byte[]> entries, Path out) throws IOException {
        Files.createDirectories(out.toAbsolutePath().getParent());
        try (var zip = new ZipOutputStream(Files.newOutputStream(out))) {
            for (var entry : entries.entrySet()) {
                var crc = new CRC32();
                crc.update(entry.getValue());
                var header = new ZipEntry(entry.getKey());
                header.setMethod(ZipEntry.STORED);
                header.setSize(entry.getValue().length);
                header.setCrc(crc.getValue());
                header.setTimeLocal(LocalDateTime.of(1980, 2, 1, 0, 0));
                zip.putNextEntry(header);
                zip.write(entry.getValue());
            }
        }
    }

    private static boolean isOfTheApi(Path file) {
        String name = file.toString().replace('\\', '/');
        return (name.startsWith("java/") || name.startsWith("javax/")) && !name.endsWith("package-info.java") && !name.endsWith("module-info.java");
    }

    private static JavaFileObject open(Path file) {
        return new SimpleJavaFileObject(file.toUri(), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) throws IOException {
                return Files.readString(file);
            }
        };
    }

    // ---- declarations

    /** @param isMarked whether the class around it has been gone through */
    private void write(ClassTree type, boolean isMarked, boolean isInInterface, String indentation, StringBuilder out) {
        if (!isVisible(type.getModifiers(), isInInterface)) {
            return;
        }

        isMarked = (isMarked || isGoneThrough(type.getModifiers())) && !has(type.getModifiers(), "NullUnmarked");
        boolean isInterface = type.getKind() == Tree.Kind.INTERFACE || type.getKind() == Tree.Kind.ANNOTATION_TYPE;
        var body = new StringBuilder();
        String inner = indentation + "    ";
        for (Tree member : type.getMembers()) {
            if (member instanceof ClassTree nested) {
                write(nested, isMarked, isInterface, inner, body);
            } else if (member instanceof MethodTree method && isVisible(method.getModifiers(), isInterface)) {
                write(method, type.getSimpleName().toString(), inner, body);
            } else if (member instanceof VariableTree field && isVisible(field.getModifiers(), isInterface)) {
                String written = typeOf(field.getModifiers(), field.getType());
                if (written.contains("@")) {
                    body.append(inner).append(written).append(' ').append(field.getName()).append(";\n");
                    members++;
                }
            }
        }

        if (body.isEmpty() && !isMarked) {
            return;
        }

        classes++;
        marked += isMarked ? 1 : 0;
        out.append(indentation).append(isMarked ? "@NullMarked " : "").append(isInterface ? "interface " : "class ").append(type.getSimpleName()).append(parametersOf(type.getTypeParameters())).append(" {");
        out.append(body.isEmpty() ? "" : "\n").append(body).append(body.isEmpty() ? "" : indentation).append("}\n");
    }

    private void write(MethodTree method, String type, String indentation, StringBuilder out) {
        boolean isConstructor = method.getReturnType() == null;
        // Somebody has gone through the class, and did not know what to say of this one
        var text = new StringBuilder(has(method.getModifiers(), "NullUnmarked") ? "@NullUnmarked " : "");
        if (!isConstructor) {
            text.append(typeOf(method.getModifiers(), method.getReturnType())).append(' ').append(method.getName());
        } else {
            text.append(type);
        }

        text.append(method.getParameters().stream().map(parameter -> typeOf(parameter.getModifiers(), parameter.getType()) + " " + parameter.getName()).collect(Collectors.joining(", ", "(", ")")));
        if (text.indexOf("@") >= 0) {
            String variables = parametersOf(method.getTypeParameters());
            out.append(indentation).append(variables).append(variables.isEmpty() ? "" : " ").append(text).append(";\n");
            members++;
        }
    }

    private static boolean isVisible(ModifiersTree modifiers, boolean isInInterface) {
        return isInInterface || modifiers.getFlags().contains(Modifier.PUBLIC) || modifiers.getFlags().contains(Modifier.PROTECTED);
    }

    private static boolean isGoneThrough(ModifiersTree modifiers) {
        return has(modifiers, "NullMarked") || modifiers.getAnnotations().stream().anyMatch(annotation -> nameOf(annotation).equals("AnnotatedFor") && annotation.getArguments().toString().contains("\"nullness\""));
    }

    private static boolean has(ModifiersTree modifiers, String annotation) {
        return modifiers.getAnnotations().stream().anyMatch(one -> nameOf(one).equals(annotation));
    }

    /** Without their bounds, of which nobody asks (nullness.md, section 6). */
    private static String parametersOf(List<? extends TypeParameterTree> parameters) {
        return parameters.isEmpty() ? "" : parameters.stream().map(parameter -> parameter.getName().toString()).collect(Collectors.joining(", ", "<", ">"));
    }

    // ---- types

    /** What stands in front of a declaration is about its type, and about the elements if that is an array (JLS 9.7.4). */
    private static String typeOf(ModifiersTree modifiers, Tree type) {
        String nullness = nullnessOf(modifiers.getAnnotations());
        boolean isRest = (modifiers.toString() + type).endsWith("...");
        return write(type, nullness, isRest);
    }

    /** {@code @Nullable} for what can be null, and {@code @PolyNull} for what can be if something else is: an argument may be then, and of a result nothing is known. */
    private static String nullnessOf(List<? extends AnnotationTree> annotations) {
        for (AnnotationTree annotation : annotations) {
            if (NULLABLE.contains(nameOf(annotation))) {
                return "@Nullable ";
            }
            if (nameOf(annotation).equals("PolyNull")) {
                return "@PolyNull ";
            }
        }
        return "";
    }

    private static String nameOf(AnnotationTree annotation) {
        String name = annotation.getAnnotationType().toString();
        return name.substring(name.lastIndexOf('.') + 1);
    }

    /**
     * @param nullness what is said of the type itself from outside of it, or of the innermost element of an array
     * @param isRest   whether the outermost brackets are written {@code ...}
     */
    private static String write(Tree type, String nullness, boolean isRest) {
        // The outermost brackets first: in `String @A [] @B []`, @A is about the String[][]
        var brackets = new StringBuilder();
        String ofBrackets = "";
        while (true) {
            if (type instanceof AnnotatedTypeTree annotated) {
                String own = nullnessOf(annotated.getAnnotations());
                if (annotated.getUnderlyingType() instanceof ArrayTypeTree) {
                    ofBrackets = own;
                } else {
                    nullness = own.isEmpty() ? nullness : own;
                }
                type = annotated.getUnderlyingType();
            } else if (type instanceof ArrayTypeTree array) {
                brackets.append(ofBrackets.isEmpty() ? "" : " ").append(ofBrackets).append(isRest ? "..." : "[]");
                isRest = false;
                ofBrackets = "";
                type = array.getType();
            } else {
                break;
            }
        }

        return switch (type) {
            case PrimitiveTypeTree primitive -> primitive + brackets.toString();
            case ParameterizedTypeTree generic -> nullness + nameIn(generic.getType()) + generic.getTypeArguments().stream().map(argument -> write(argument, "", false)).collect(Collectors.joining(", ", "<", ">")) + brackets;
            case WildcardTree wildcard -> switch (wildcard.getKind()) {
                case EXTENDS_WILDCARD -> "? extends " + write(wildcard.getBound(), "", false);
                case SUPER_WILDCARD -> "? super " + write(wildcard.getBound(), "", false);
                default -> "?";
            };
            default -> nullness + nameIn(type) + brackets;
        };
    }

    /** The last part of a name: imports are none of these files. `java.io.@Nullable File` has its annotation in the middle. */
    private static String nameIn(Tree type) {
        if (type instanceof AnnotatedTypeTree annotated) {
            return nullnessOf(annotated.getAnnotations()) + nameIn(annotated.getUnderlyingType());
        }
        if (type instanceof MemberSelectTree select) {
            return select.getIdentifier().toString();
        }
        return type.toString();
    }
}
