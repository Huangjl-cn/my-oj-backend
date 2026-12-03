package com.hjl.oj.companion.edit;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 按内容判断一处代码修改改的是什么（{@link EditKind}）。只用正则和关键字，不调模型；拿不准的一律算解题逻辑，宁可多拦。
 *
 * <p>逐行比对新旧代码后：
 * <ul>
 *     <li>一删一增的两行只差符号（括号、分号、引号、逗号、点）或拼错的长单词：修语法；</li>
 *     <li>只加了注释，或代码不变只多了行尾注释：批注；</li>
 *     <li>新增的行用户原来就有（原样挪动）、删掉的行修改后还在别处：不算改动；</li>
 *     <li>其余新增或删掉的行全是框架行（{@link #isSkeleton}）：搭框架；</li>
 *     <li>只要有一行不是：解题逻辑。</li>
 * </ul>
 */
public final class EditClassifier {

    /**
     * @param kind 这处修改的类别
     * @param line 决定类别的那一行（解题逻辑时是第一行逻辑代码），没有为 null
     */
    public record Result(EditKind kind, String line) {
    }

    private static final String PYTHON = "python";

    private static final String JAVA = "java";

    private static final String JAVASCRIPT = "javascript";

    private static final Pattern STRING = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`[^`]*`");

    private static final Pattern WORD_OR_OPERATOR = Pattern.compile("[\\p{L}\\p{N}_$]+|[+\\-*/%=<>!&|^~?:]+");

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$]*");

    private static final Pattern NO_WORDS = Pattern.compile("[^\\p{L}\\p{N}]*");

    private static final Pattern IMPORT = Pattern.compile("^(import|from|package|using|#include)\\b");

    /**
     * JavaScript 的引入：const { TreeNode } = require("oj")（字符串已经遮掉）
     */
    private static final Pattern REQUIRE = Pattern.compile("^(?:const|let|var)\\s+[^=]+=\\s*require\\s*\\(\\s*(?:\"\"|'')\\s*\\)$");

    private static final Pattern ANNOTATION_LINE = Pattern.compile("^@[\\w.]+(\\(.*\\))?$");

    private static final Pattern CONTROL = Pattern.compile(
            "\\b(if|else|elif|for|foreach|while|do|switch|case|default|break|continue|goto|yield|lambda|match)\\b|\\?");

    private static final Pattern BRANCH = Pattern.compile("\\b(if|else|elif|while|do|switch|case|default)\\b|\\?");

    private static final String MODIFIERS = "(?:(?:public|private|protected|static|final|abstract|synchronized|inline|virtual"
            + "|constexpr|const|export|async|override|unsigned|signed)\\s+)*";

    private static final Pattern TYPE_DECLARATION = Pattern.compile(
            "^" + MODIFIERS + "(class|interface|struct|enum|record)\\s+[\\w$]+[^=;]*$|^type\\s+\\w+\\s+(struct|interface)\\s*\\{?$");

    /**
     * Java / C++ 的函数签名：返回类型、名字、括号里每一项都是「类型 名字」
     */
    private static final Pattern C_SIGNATURE = Pattern.compile(
            "^" + MODIFIERS + "([\\w$:<>,\\[\\]?&*.]+(?:\\s*<[^()]*>)?)\\s+[*&]?([A-Za-z_$][\\w$]*)\\s*\\((.*)\\)"
                    + "\\s*(?:const\\s*)?(?:throws\\s+[\\w.,\\s]+)?\\{?$");

    private static final Pattern C_PARAMETER = Pattern.compile(
            "^(?:final\\s+|const\\s+)*[\\w$:<>,\\[\\]?&*.\\s]+?\\s*[\\s*&]\\s*[A-Za-z_$][\\w$]*(?:\\s*\\[\\s*\\])*$|^\\.\\.\\.$");

    private static final Pattern PYTHON_DEF = Pattern.compile("^(?:async\\s+)?def\\s+([A-Za-z_]\\w*)\\s*\\(.*\\)\\s*(?:->\\s*[^:]+)?:$");

    private static final Pattern PYTHON_CLASS = Pattern.compile("^class\\s+\\w+\\s*(?:\\(.*\\))?:$");

    private static final Pattern PYTHON_MAIN = Pattern.compile("^if\\s+__name__\\s*==\\s*(\"\"|'')\\s*:$");

    private static final Pattern GO_FUNC = Pattern.compile("^func\\s+(?:\\([^)]*\\)\\s*)?([A-Za-z_]\\w*)\\s*\\([^)]*\\)[^{=]*\\{?$");

    private static final Pattern JS_FUNCTION = Pattern.compile(
            "^(?:export\\s+)?(?:async\\s+)?function\\s*\\*?\\s*([\\w$]*)\\s*\\([^)]*\\)\\s*\\{?$"
                    + "|^(?:const|let|var)\\s+([\\w$]+)\\s*=\\s*(?:async\\s+)?(?:function\\s*\\([^)]*\\)|\\([^)]*\\)\\s*=>|[\\w$]+\\s*=>)\\s*\\{?$");

    private static final Pattern JS_METHOD = Pattern.compile("^(?:static\\s+|async\\s+)*([\\w$]+)\\s*\\([\\w$,\\s]*\\)\\s*\\{$");

    private static final Pattern TRY_CATCH = Pattern.compile(
            "^(?:\\}\\s*)?(?:try|finally)\\s*[{:]?$|^(?:\\}\\s*)?catch\\s*\\([^)]*\\)\\s*\\{?$"
                    + "|^except(?:\\s+[\\w.,\\s()]+)?(?:\\s+as\\s+\\w+)?\\s*:$");

    private static final Pattern PLACEHOLDER = Pattern.compile("^(pass|\\.\\.\\.)$");

    private static final Pattern INPUT = Pattern.compile(
            "Scanner|\\.next(?:Int|Long|Double|Line|Boolean)?\\s*\\(|readLine|readline|readFileSync|"
                    + "parse(?:Int|Long|Double|Float)|Integer\\.valueOf|Long\\.valueOf|\\binput\\s*\\(|sys\\.stdin|\\bcin\\b|"
                    + "scanf|getline|fmt\\.F?[Ss]can|bufio\\.|os\\.Stdin|process\\.stdin|BufferedReader|InputStreamReader|"
                    + "ReadBytes|ReadString|StreamTokenizer|sync_with_stdio|cin\\.tie|JSON\\.(?:fromJson|parse)|json\\.loads|new\\s+Gson|"
                    + "\\bstoi\\b|\\bstoll\\b|\\batoi\\b|strconv\\.Atoi|\\boj::read\\b|\\bJson\\.gson\\s*\\(");

    private static final Pattern PRINT = Pattern.compile(
            "^(?:System\\.(?:out|err)\\.print(?:ln|f)?|print|println|printf|puts|fmt\\.F?Print(?:ln|f)?|console\\.(?:log|error)"
                    + "|(?:std::)?(?:cout|cerr)|out\\.print(?:ln)?|writer\\.(?:write|print)|bw\\.write|sys\\.stdout\\.write"
                    + "|oj::write)\\b");

    private static final Pattern FLUSH = Pattern.compile("^[\\w$.]+\\.(?:flush|Flush|close)\\s*\\(\\)$");

    private static final Pattern ARITHMETIC = Pattern.compile("[-*/%<>=!?^|~]");

    private static final Pattern ATOM = Pattern.compile(
            "^-?\\d[\\w.]*$|^(?:\"\"|''|``)$|^(?:true|false|True|False|null|None|nil|nullptr|undefined)$"
                    + "|^[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*$|^&[A-Za-z_$][\\w$]*$");

    private static final Pattern EMPTY_COLLECTION = Pattern.compile("^(?:\\[\\s*]|\\{\\s*}|\\(\\s*\\))$");

    private static final Pattern NEW_OBJECT = Pattern.compile("^new\\s+[\\w$.]+(?:\\s*<[^()]*>)?\\s*\\((.*)\\)$");

    private static final Pattern NEW_ARRAY = Pattern.compile(
            "^new\\s+[\\w$.<>]+(?:\\s*\\[\\s*(?:\\d+|[A-Za-z_$][\\w$]*)?\\s*])+(?:\\s*\\{\\s*})?$");

    private static final Pattern EMPTY_CONSTRUCTOR = Pattern.compile("^[\\w$:]+(?:\\s*<[^()]*>)?\\s*\\(\\s*\\)$");

    private static final Pattern GO_MAKE = Pattern.compile("^make\\(\\s*(?:\\[]|map\\[)[^()]*\\)$");

    private static final Pattern CALL = Pattern.compile("^(?:await\\s+)?(?:new\\s+[\\w$]+\\(\\)\\.)?([\\w$.:]+)\\s*\\((.*)\\)$");

    private static final Pattern ASSIGNMENT_LEFT = Pattern.compile(
            "^(?:(?:final|const|static|let|var|auto|val)\\s+)*(?:[\\w$:<>,\\[\\]?&*.\\s]+?\\s+[*&]?)?"
                    + "[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*(?:\\s*:\\s*[\\w\\[\\], .]+)?$");

    private static final Pattern DECLARATION = Pattern.compile(
            "^(?:(?:final|const|static|var|auto)\\s+)*[\\w$:<>,\\[\\]?&*.]+(?:\\s*<[^()]*>)?\\s+[*&]?[A-Za-z_$][\\w$]*"
                    + "(?:\\s*\\[\\s*\\w*\\s*])*(?:\\s*,\\s*[*&]?[A-Za-z_$][\\w$]*)*(?:\\s+[\\w\\[\\]*.]+)?$");

    /**
     * 不算声明的开头词：return x、print x 之类
     */
    private static final Set<String> STATEMENT_WORDS = Set.of("return", "throw", "new", "delete", "print", "await",
            "yield", "goto", "import", "using", "package", "else", "case", "assert", "raise", "del", "global", "echo");

    /**
     * 本身就是在算东西的库函数：不带点也算解题逻辑
     */
    private static final Set<String> LOGIC_FUNCTIONS = Set.of("max", "min", "sum", "sorted", "sort", "abs", "pow",
            "sqrt", "divmod", "map", "filter", "reversed", "reverse", "enumerate", "zip", "range", "any", "all", "round",
            "ord", "chr", "bin", "hex", "oct", "Counter", "defaultdict", "deque", "heapify", "heappush", "heappop",
            "bisect_left", "bisect_right", "accumulate", "swap", "lower_bound", "upper_bound", "gcd", "__gcd", "lcm",
            "memset", "fill", "append", "copy", "delete", "floor", "ceil", "log", "exp", "hash", "next_permutation",
            "unique", "count", "find", "replace", "substr", "substring", "join", "split", "strip", "parseInt");

    /**
     * 带点也放行的方法：只取大小，不算东西
     */
    private static final Set<String> HARMLESS_METHODS = Set.of("size", "length", "len", "isEmpty", "empty");

    private static final Set<String> KEYWORDS = Set.of("if", "else", "elif", "for", "while", "do", "switch", "case",
            "break", "continue", "return", "true", "false", "True", "False", "null", "None", "nil", "and", "or", "not",
            "int", "long", "double", "float", "char", "bool", "boolean", "void", "String", "string", "auto", "var",
            "let", "const", "final", "static", "public", "private", "new", "def", "func", "class", "struct", "this",
            "self", "in", "is", "range", "len", "size");

    private static final int TYPO_MIN_LENGTH = 4;

    private static final int TYPO_MAX_DISTANCE = 2;

    /**
     * 太长的行不跑正则，直接算解题逻辑
     */
    private static final int MAX_LINE_CHARS = 300;

    private EditClassifier() {
    }

    /**
     * @param before 修改前的整份代码（用户原来就有的行，原样挪动不算新写）
     * @param after  修改后的整份代码（删掉的行还在里面，算挪走）
     */
    public static Result classify(String oldText, String newText, String language, String before, String after) {
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        diff(lines(oldText), lines(newText), added, removed);
        Set<String> known = codeLines(before, language);
        Set<String> remaining = codeLines(after, language);
        Set<String> functions = definedFunctions(join(before, after), language);

        EditKind kind = null;
        String deciding = null;
        // 一删一增只差符号或拼写：修语法；代码不变只多了行尾注释：批注
        for (Iterator<String> addedIterator = added.iterator(); addedIterator.hasNext(); ) {
            String addedLine = addedIterator.next();
            for (Iterator<String> removedIterator = removed.iterator(); removedIterator.hasNext(); ) {
                String removedLine = removedIterator.next();
                EditKind paired = pair(removedLine, addedLine, language);
                if (paired != null) {
                    removedIterator.remove();
                    addedIterator.remove();
                    kind = higher(kind, paired);
                    break;
                }
            }
        }
        for (String line : added) {
            EditKind lineKind = lineKind(line, language, known, functions);
            if (lineKind != null && (kind == null || lineKind.compareTo(kind) > 0)) {
                kind = lineKind;
                deciding = line.strip();
            }
        }
        for (String line : removed) {
            EditKind lineKind = lineKind(line, language, remaining, functions);
            // 删掉批注不算改动
            if (lineKind == EditKind.ANNOTATION) {
                continue;
            }
            if (lineKind != null && (kind == null || lineKind.compareTo(kind) > 0)) {
                kind = lineKind;
                deciding = line.strip();
            }
        }
        return new Result(kind == null ? EditKind.SYNTAX : kind, deciding);
    }

    /**
     * 一段新写的代码里第一行解题逻辑（笔记里的代码块用）
     *
     * @param known 用户自己写过的内容，照抄的行不算
     */
    public static Optional<String> firstLogicLine(String code, String language, String known) {
        Set<String> knownLines = codeLines(known, language);
        Set<String> functions = definedFunctions(join(code, known), language);
        for (String line : lines(code)) {
            if (lineKind(line, language, knownLines, functions) == EditKind.LOGIC) {
                return Optional.of(line.strip());
            }
        }
        return Optional.empty();
    }

    /**
     * 一行新增或删掉的代码算什么；空行、原样挪动的行不算改动，返回 null
     */
    private static EditKind lineKind(String line, String language, Set<String> elsewhere, Set<String> functions) {
        if (line.isBlank()) {
            return null;
        }
        if (isComment(line, language)) {
            return EditKind.ANNOTATION;
        }
        String code = codePart(line, language);
        if (code.isEmpty()) {
            return EditKind.ANNOTATION;
        }
        if (elsewhere.contains(code)) {
            return null;
        }
        return isSkeleton(code, language, functions) ? EditKind.SKELETON : EditKind.LOGIC;
    }

    private static EditKind pair(String removedLine, String addedLine, String language) {
        String removedCode = codePart(removedLine, language);
        String addedCode = codePart(addedLine, language);
        if (removedCode.equals(addedCode)) {
            return EditKind.ANNOTATION;
        }
        return sameWords(removedCode, addedCode) ? EditKind.SYNTAX : null;
    }

    private static EditKind higher(EditKind current, EditKind candidate) {
        return current == null || candidate.compareTo(current) > 0 ? candidate : current;
    }

    // region 框架行

    /**
     * 一行代码（已去掉注释）是不是框架：不含解题逻辑的结构、声明、调用、读写
     *
     * @param functions 代码里定义了的函数名，调用它们算接线
     */
    static boolean isSkeleton(String codeLine, String language, Set<String> functions) {
        if (codeLine.length() > MAX_LINE_CHARS) {
            return false;
        }
        String line = stripStatementEnd(mask(codeLine));
        if (NO_WORDS.matcher(line).matches()) {
            return true;
        }
        if (IMPORT.matcher(line).find() || REQUIRE.matcher(line).matches() || ANNOTATION_LINE.matcher(line).matches()) {
            return true;
        }
        if (PYTHON.equals(language) && (PYTHON_MAIN.matcher(line).matches() || PLACEHOLDER.matcher(line).matches()
                || PYTHON_DEF.matcher(line).matches() || PYTHON_CLASS.matcher(line).matches())) {
            return true;
        }
        if (INPUT.matcher(line).find()) {
            return !BRANCH.matcher(line).find();
        }
        if (isPrint(line)) {
            return true;
        }
        if (CONTROL.matcher(line).find()) {
            return false;
        }
        return TYPE_DECLARATION.matcher(line).matches()
                || TRY_CATCH.matcher(line).matches()
                || FLUSH.matcher(line).matches()
                || isSignature(line, language)
                || isReturn(line, language, functions)
                || isDeclaration(line, language, functions)
                || isCallStatement(line, language, functions);
    }

    private static boolean isPrint(String line) {
        if (!PRINT.matcher(line).find() || CONTROL.matcher(line).find()) {
            return false;
        }
        String rest = line.replace("<<", " ").replace("::", " ").replace("->", " ");
        if (ARITHMETIC.matcher(rest).find()) {
            return false;
        }
        // 拼接只允许和字符串拼（打印标签），a + b 这种在算东西
        return !rest.contains("+") || rest.contains("\"\"") || rest.contains("''");
    }

    private static boolean isSignature(String line, String language) {
        if (GO_FUNC.matcher(line).matches()) {
            return true;
        }
        if (JAVASCRIPT.equals(language) && (JS_FUNCTION.matcher(line).matches() || JS_METHOD.matcher(line).matches())) {
            return true;
        }
        Matcher matcher = C_SIGNATURE.matcher(line);
        if (!matcher.matches() || STATEMENT_WORDS.contains(firstWord(line))) {
            return false;
        }
        String parameters = matcher.group(3).strip();
        if (parameters.isEmpty() || "void".equals(parameters)) {
            return true;
        }
        for (String parameter : splitTopLevel(parameters)) {
            if (!C_PARAMETER.matcher(parameter.strip()).matches()) {
                return false;
            }
        }
        return true;
    }

    private static boolean isReturn(String line, String language, Set<String> functions) {
        if (!line.equals("return") && !line.startsWith("return ")) {
            return false;
        }
        String value = line.substring("return".length()).strip();
        return value.isEmpty() || allSimple(value, language, functions);
    }

    private static boolean isDeclaration(String line, String language, Set<String> functions) {
        if (STATEMENT_WORDS.contains(firstWord(line))) {
            return false;
        }
        int equals = assignmentIndex(line);
        if (equals < 0) {
            // 类型里的指针、引用（Go 的 var root *TreeNode、[]*int，C++ 的 int *p、TreeNode* node）不是乘法
            String withoutTypeMarks = line.replaceAll("<[^()]*>", "")
                    .replaceAll("([\\s\\]])[*&]+(?=[A-Za-z_$])", "$1")
                    .replaceAll("(?<=[\\w\\]])[*&]+(?=\\s)", "");
            return DECLARATION.matcher(line).matches() && !ARITHMETIC.matcher(withoutTypeMarks).find();
        }
        String left = line.substring(0, equals).replaceAll(":$", "").strip();
        String right = line.substring(equals + 1).strip();
        return ASSIGNMENT_LEFT.matcher(left).matches() && allSimple(right, language, functions);
    }

    private static boolean isCallStatement(String line, String language, Set<String> functions) {
        Matcher matcher = CALL.matcher(line);
        return matcher.matches() && isWiringCall(matcher.group(1), matcher.group(2), language, functions);
    }

    /**
     * 逗号隔开的每一项都是简单的值
     */
    private static boolean allSimple(String values, String language, Set<String> functions) {
        for (String value : splitTopLevel(values)) {
            if (!isSimpleValue(value.strip(), language, functions)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 字面量、变量、空集合、新建对象或数组、调用代码里的函数（参数也都是简单的值）
     */
    private static boolean isSimpleValue(String value, String language, Set<String> functions) {
        if (value.isEmpty()) {
            return false;
        }
        if (ATOM.matcher(value).matches() || EMPTY_COLLECTION.matcher(value).matches()
                || NEW_ARRAY.matcher(value).matches() || EMPTY_CONSTRUCTOR.matcher(value).matches()
                || GO_MAKE.matcher(value).matches()) {
            return true;
        }
        Matcher newObject = NEW_OBJECT.matcher(value);
        if (newObject.matches()) {
            String arguments = newObject.group(1).strip();
            return arguments.isEmpty() || allSimple(arguments, language, functions);
        }
        Matcher call = CALL.matcher(value);
        return call.matches() && isWiringCall(call.group(1), call.group(2), language, functions);
    }

    /**
     * 调用自己代码里的函数算接线；库函数在算东西，算解题逻辑
     */
    private static boolean isWiringCall(String callee, String arguments, String language, Set<String> functions) {
        String name = callee.substring(Math.max(callee.lastIndexOf('.'), callee.lastIndexOf(':')) + 1);
        boolean allowed;
        if (functions.contains(name) || HARMLESS_METHODS.contains(name)) {
            allowed = true;
        } else if (callee.contains(".") || callee.contains("::")) {
            allowed = false;
        } else {
            // 不带点的调用：Java 里只能是本类的方法；别的语言排除常见的库函数
            allowed = JAVA.equals(language) || !LOGIC_FUNCTIONS.contains(name);
        }
        return allowed && (arguments.isBlank() || allSimple(arguments, language, functions));
    }

    // endregion

    // region 工具

    private static String join(String first, String second) {
        return (first == null ? "" : first) + "\n" + (second == null ? "" : second);
    }

    static List<String> lines(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        return List.of(text.replace("\r\n", "\n").split("\n", -1));
    }

    static boolean isComment(String line, String language) {
        String trimmed = line.strip();
        if (trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.equals("*") || trimmed.startsWith("* ")
                || trimmed.startsWith("*/")) {
            return true;
        }
        return PYTHON.equals(language) && trimmed.startsWith("#");
    }

    /**
     * 去掉行尾注释，只留代码部分（字符串里的注释符号不算）
     */
    static String codePart(String line, String language) {
        String masked = mask(line);
        int end = masked.length();
        int slash = masked.indexOf("//");
        if (slash >= 0) {
            end = Math.min(end, slash);
        }
        if (PYTHON.equals(language)) {
            int hash = masked.indexOf('#');
            if (hash >= 0) {
                end = Math.min(end, hash);
            }
        }
        // 字符串变成了空串，长度变了：按去掉的位置回到原文截取
        return line.substring(0, originalIndex(line, end)).strip();
    }

    /**
     * 字符串内容清空（"abc" → ""），只看代码结构
     */
    private static String mask(String line) {
        return STRING.matcher(line).replaceAll(match -> {
            String quote = match.group().substring(0, 1);
            return Matcher.quoteReplacement(quote + quote);
        });
    }

    private static int originalIndex(String line, int maskedIndex) {
        Matcher matcher = STRING.matcher(line);
        int shift = 0;
        while (matcher.find()) {
            int maskedStart = matcher.start() - shift;
            if (maskedStart >= maskedIndex) {
                break;
            }
            shift += matcher.end() - matcher.start() - 2;
        }
        return Math.min(line.length(), maskedIndex + shift);
    }

    private static String stripStatementEnd(String line) {
        String stripped = line.strip();
        while (stripped.endsWith(";")) {
            stripped = stripped.substring(0, stripped.length() - 1).strip();
        }
        return stripped;
    }

    private static String firstWord(String line) {
        Matcher matcher = IDENTIFIER.matcher(line);
        return matcher.lookingAt() ? matcher.group() : "";
    }

    /**
     * 赋值号的位置：排除 ==、<=、>=、!=、+= 这类
     */
    private static int assignmentIndex(String line) {
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) != '=') {
                continue;
            }
            char previous = i > 0 ? line.charAt(i - 1) : ' ';
            char next = i + 1 < line.length() ? line.charAt(i + 1) : ' ';
            if (next == '=' || next == '>' || "=<>!+-*/%&|^~".indexOf(previous) >= 0) {
                return -1;
            }
            return i;
        }
        return -1;
    }

    /**
     * 按最外层的逗号切开（括号、尖括号、方括号里的逗号不切）
     */
    static List<String> splitTopLevel(String text) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(' || c == '[' || c == '{' || c == '<') {
                depth++;
            } else if ((c == ')' || c == ']' || c == '}' || c == '>') && depth > 0) {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(text.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(text.substring(start));
        return parts;
    }

    /**
     * 代码里每行的代码部分（去掉注释和首尾空白），用来判断一行是不是原样挪动
     */
    private static Set<String> codeLines(String code, String language) {
        Set<String> result = new HashSet<>();
        for (String line : lines(code)) {
            if (!line.isBlank() && !isComment(line, language)) {
                String part = codePart(line, language);
                if (!part.isEmpty()) {
                    result.add(part);
                }
            }
        }
        return result;
    }

    static Set<String> definedFunctions(String code, String language) {
        Set<String> names = new HashSet<>();
        for (String line : lines(code)) {
            String stripped = stripStatementEnd(mask(codePart(line, language)));
            for (Pattern pattern : List.of(PYTHON_DEF, GO_FUNC, JS_FUNCTION)) {
                Matcher matcher = pattern.matcher(stripped);
                if (matcher.matches()) {
                    for (int group = 1; group <= matcher.groupCount(); group++) {
                        if (matcher.group(group) != null && !matcher.group(group).isEmpty()) {
                            names.add(matcher.group(group));
                        }
                    }
                }
            }
            Matcher signature = C_SIGNATURE.matcher(stripped);
            if (signature.matches() && !STATEMENT_WORDS.contains(firstWord(stripped))) {
                names.add(signature.group(2));
            }
        }
        return names;
    }

    /**
     * 两行的单词和运算符一样，只差括号、分号、引号、逗号、点和空白，或者有长单词拼错了一两个字母
     */
    static boolean sameWords(String a, String b) {
        List<String> left = words(a);
        List<String> right = words(b);
        if (left.size() != right.size() || left.isEmpty()) {
            return false;
        }
        for (int i = 0; i < left.size(); i++) {
            if (!left.get(i).equals(right.get(i)) && !isTypo(left.get(i), right.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static List<String> words(String line) {
        List<String> words = new ArrayList<>();
        Matcher matcher = WORD_OR_OPERATOR.matcher(line);
        while (matcher.find()) {
            words.add(matcher.group());
        }
        return words;
    }

    private static boolean isTypo(String a, String b) {
        if (!IDENTIFIER.matcher(a).matches() || !IDENTIFIER.matcher(b).matches()
                || Math.min(a.length(), b.length()) < TYPO_MIN_LENGTH
                || (KEYWORDS.contains(a) && KEYWORDS.contains(b))) {
            return false;
        }
        return editDistance(a.toLowerCase(Locale.ROOT), b.toLowerCase(Locale.ROOT)) <= TYPO_MAX_DISTANCE;
    }

    static int editDistance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    /**
     * 基于最长公共子序列的行级比对，忽略首尾空白
     */
    private static void diff(List<String> oldLines, List<String> newLines, List<String> added, List<String> removed) {
        int n = oldLines.size();
        int m = newLines.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = oldLines.get(i).strip().equals(newLines.get(j).strip())
                        ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            if (oldLines.get(i).strip().equals(newLines.get(j).strip())) {
                i++;
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                removed.add(oldLines.get(i++));
            } else {
                added.add(newLines.get(j++));
            }
        }
        while (i < n) {
            removed.add(oldLines.get(i++));
        }
        while (j < m) {
            added.add(newLines.get(j++));
        }
    }

    // endregion
}
