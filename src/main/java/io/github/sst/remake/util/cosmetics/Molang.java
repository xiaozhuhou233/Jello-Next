package io.github.sst.remake.util.cosmetics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Minimal Molang interpreter covering the subset used by Lunar Client's
 * Bedrock cosmetic animation files: queries (q./query.), context values
 * (c./context.), options (option.), variables (v./variable.), temps
 * (t./temp.), math helpers, lunar helpers, statements/assignments/returns,
 * ternaries, blocks and comparisons.
 */
public final class Molang {
    private Molang() {
    }

    public static final class Context {
        public final Map<String, Double> variables = new HashMap<>();
        public final Map<String, Double> temp = new HashMap<>();
        public final Map<String, Double> options = new HashMap<>();
        public final Map<String, Double> queries = new HashMap<>();
        public final Map<String, Double> client = new HashMap<>();
        public double lifeTime;
        public double animTime;
        public double tickDelta = 0.05D;

        public void setQuery(String name, double value) {
            queries.put(name, value);
        }

        public void setClient(String name, double value) {
            client.put(name, value);
        }

        public double query(String name) {
            if (name.equals("life_time")) return lifeTime;
            if (name.equals("anim_time")) return animTime;
            return queries.getOrDefault(name, 0.0D);
        }

        public double context(String name) {
            return client.getOrDefault(name, 0.0D);
        }

        public double option(String name) {
            return options.getOrDefault(name, 0.0D);
        }
    }

    private interface Expr {
        double eval(Context ctx);
    }

    /** A compiled Molang program that can be evaluated repeatedly. */
    public static final class Expression {
        private final Expr expr;

        Expression(Expr expr) {
            this.expr = expr;
        }

        public double eval(Context ctx) {
            ctx.temp.clear();
            try {
                double value = expr.eval(ctx);
                if (Double.isNaN(value) || Double.isInfinite(value)) return 0.0D;
                return value;
            } catch (Exception e) {
                return 0.0D;
            }
        }
    }

    private static final Map<String, Expr> CACHE = new ConcurrentHashMap<>();
    private static final Expr ZERO = ctx -> 0.0D;
    private static final Expression CONST_ZERO = new Expression(ZERO);

    public static Expression constant(double value) {
        return new Expression(ctx -> value);
    }

    public static Expression compile(String source) {
        if (source == null) return CONST_ZERO;
        String src = source.trim();
        if (src.isEmpty()) return CONST_ZERO;
        Expr expr = CACHE.computeIfAbsent(src, s -> {
            try {
                Parser parser = new Parser(tokenize(s));
                return parser.parseProgram();
            } catch (Exception e) {
                return ZERO;
            }
        });
        return new Expression(expr);
    }

    public static double eval(String source, Context ctx) {
        return compile(source).eval(ctx);
    }

    public static boolean isTruthy(String source, Context ctx) {
        return eval(source, ctx) != 0.0D;
    }

    // ------------------------------------------------------------------ lexer

    private enum TokType {NUM, IDENT, OP, EOF}

    private record Token(TokType type, String text, double num) {
    }

    private static List<Token> tokenize(String s) {
        List<Token> out = new ArrayList<>();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(s.charAt(i + 1)))) {
                int start = i;
                while (i < n && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                String t = s.substring(start, i);
                double value;
                try {
                    value = Double.parseDouble(t);
                } catch (NumberFormatException e) {
                    value = 0.0D;
                }
                out.add(new Token(TokType.NUM, t, value));
                continue;
            }
            if (Character.isLetter(c) || c == '_') {
                int start = i;
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_' || s.charAt(i) == '.')) {
                    i++;
                }
                out.add(new Token(TokType.IDENT, s.substring(start, i), 0.0D));
                continue;
            }
            if (i + 1 < n) {
                String two = s.substring(i, i + 2);
                if (two.equals("<=") || two.equals(">=") || two.equals("==") || two.equals("!=")
                        || two.equals("&&") || two.equals("||")) {
                    out.add(new Token(TokType.OP, two, 0.0D));
                    i += 2;
                    continue;
                }
            }
            out.add(new Token(TokType.OP, String.valueOf(c), 0.0D));
            i++;
        }
        out.add(new Token(TokType.EOF, "", 0.0D));
        return out;
    }

    // ----------------------------------------------------------------- parser

    private static final class Parser {
        private final List<Token> tokens;
        private int pos;

        Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        private Token peek() {
            return tokens.get(Math.min(pos, tokens.size() - 1));
        }

        private Token peekNext() {
            return tokens.get(Math.min(pos + 1, tokens.size() - 1));
        }

        private Token next() {
            Token t = peek();
            if (pos < tokens.size() - 1) pos++;
            return t;
        }

        private boolean isOp(String op) {
            Token t = peek();
            return t.type == TokType.OP && t.text.equals(op);
        }

        private boolean matchOp(String op) {
            if (isOp(op)) {
                next();
                return true;
            }
            return false;
        }

        private void expectOp(String op) {
            if (!matchOp(op)) throw new IllegalStateException("Expected " + op + " got " + peek().text);
        }

        Expr parseProgram() {
            List<Expr> list = new ArrayList<>();
            while (peek().type != TokType.EOF) {
                if (matchOp(";")) continue;
                list.add(parseStatement());
            }
            return sequence(list);
        }

        private static Expr sequence(List<Expr> list) {
            if (list.isEmpty()) return ZERO;
            if (list.size() == 1) return list.get(0);
            Expr[] arr = list.toArray(new Expr[0]);
            return ctx -> {
                double v = 0.0D;
                for (Expr e : arr) v = e.eval(ctx);
                return v;
            };
        }

        Expr parseStatement() {
            Token t = peek();
            if (t.type == TokType.IDENT && t.text.equalsIgnoreCase("return")) {
                next();
                Expr value = null;
                if (peek().type != TokType.EOF && !isOp(";") && !isOp("}")) {
                    value = parseTernary();
                }
                Expr finalValue = value;
                return ctx -> finalValue == null ? 0.0D : finalValue.eval(ctx);
            }
            if (matchOp("{")) {
                List<Expr> list = new ArrayList<>();
                while (peek().type != TokType.EOF && !isOp("}")) {
                    if (matchOp(";")) continue;
                    list.add(parseStatement());
                }
                matchOp("}");
                return sequence(list);
            }
            if (t.type == TokType.IDENT && peekNext().type == TokType.OP && peekNext().text.equals("=")) {
                String target = next().text;
                next(); // '='
                Expr rhs = parseTernary();
                return ctx -> {
                    double value = rhs.eval(ctx);
                    assign(target, value, ctx);
                    return value;
                };
            }
            return parseTernary();
        }

        private Expr parseTernary() {
            Expr cond = parseOr();
            if (matchOp("?")) {
                Expr a = parseBranch();
                if (matchOp(":")) {
                    Expr b = parseBranch();
                    return ctx -> cond.eval(ctx) != 0.0D ? a.eval(ctx) : b.eval(ctx);
                }
                // Lunar's Molang dialect allows "cond ? { statements };" without an else branch.
                return ctx -> cond.eval(ctx) != 0.0D ? a.eval(ctx) : 0.0D;
            }
            return cond;
        }

        private Expr parseBranch() {
            if (isOp("{")) return parseStatement();
            return parseTernary();
        }

        private Expr parseOr() {
            Expr left = parseAnd();
            while (matchOp("||")) {
                Expr right = parseAnd();
                Expr l = left;
                left = ctx -> (l.eval(ctx) != 0.0D || right.eval(ctx) != 0.0D) ? 1.0D : 0.0D;
            }
            return left;
        }

        private Expr parseAnd() {
            Expr left = parseEquality();
            while (matchOp("&&")) {
                Expr right = parseEquality();
                Expr l = left;
                left = ctx -> (l.eval(ctx) != 0.0D && right.eval(ctx) != 0.0D) ? 1.0D : 0.0D;
            }
            return left;
        }

        private Expr parseEquality() {
            Expr left = parseComparison();
            while (isOp("==") || isOp("!=")) {
                boolean equals = next().text.equals("==");
                Expr right = parseComparison();
                Expr l = left;
                left = ctx -> (l.eval(ctx) == right.eval(ctx)) == equals ? 1.0D : 0.0D;
            }
            return left;
        }

        private Expr parseComparison() {
            Expr left = parseAdditive();
            while (isOp("<") || isOp("<=") || isOp(">") || isOp(">=")) {
                String op = next().text;
                Expr right = parseAdditive();
                Expr l = left;
                switch (op) {
                    case "<" -> left = ctx -> l.eval(ctx) < right.eval(ctx) ? 1.0D : 0.0D;
                    case "<=" -> left = ctx -> l.eval(ctx) <= right.eval(ctx) ? 1.0D : 0.0D;
                    case ">" -> left = ctx -> l.eval(ctx) > right.eval(ctx) ? 1.0D : 0.0D;
                    default -> left = ctx -> l.eval(ctx) >= right.eval(ctx) ? 1.0D : 0.0D;
                }
            }
            return left;
        }

        private Expr parseAdditive() {
            Expr left = parseMultiplicative();
            while (isOp("+") || isOp("-")) {
                boolean plus = next().text.equals("+");
                Expr right = parseMultiplicative();
                Expr l = left;
                left = plus ? ctx -> l.eval(ctx) + right.eval(ctx) : ctx -> l.eval(ctx) - right.eval(ctx);
            }
            return left;
        }

        private Expr parseMultiplicative() {
            Expr left = parseUnary();
            while (isOp("*") || isOp("/") || isOp("%")) {
                String op = next().text;
                Expr right = parseUnary();
                Expr l = left;
                switch (op) {
                    case "*" -> left = ctx -> l.eval(ctx) * right.eval(ctx);
                    case "/" -> left = ctx -> {
                        double d = right.eval(ctx);
                        return d == 0.0D ? 0.0D : l.eval(ctx) / d;
                    };
                    default -> left = ctx -> {
                        double d = right.eval(ctx);
                        return d == 0.0D ? 0.0D : l.eval(ctx) % d;
                    };
                }
            }
            return left;
        }

        private Expr parseUnary() {
            if (matchOp("-")) {
                Expr e = parseUnary();
                return ctx -> -e.eval(ctx);
            }
            if (matchOp("+")) {
                return parseUnary();
            }
            if (matchOp("!")) {
                Expr e = parseUnary();
                return ctx -> e.eval(ctx) == 0.0D ? 1.0D : 0.0D;
            }
            return parsePrimary();
        }

        private Expr parsePrimary() {
            Token t = next();
            if (t.type == TokType.NUM) {
                double v = t.num();
                return ctx -> v;
            }
            if (t.type == TokType.IDENT) {
                if (isOp("(")) {
                    next();
                    List<Expr> args = new ArrayList<>();
                    if (!isOp(")")) {
                        do {
                            args.add(parseTernary());
                        } while (matchOp(","));
                    }
                    expectOp(")");
                    String fn = t.text().toLowerCase(Locale.ROOT);
                    Expr[] arr = args.toArray(new Expr[0]);
                    return ctx -> {
                        double[] values = new double[arr.length];
                        for (int i = 0; i < arr.length; i++) values[i] = arr[i].eval(ctx);
                        return call(fn, values, ctx);
                    };
                }
                return variable(t.text());
            }
            if (t.type == TokType.OP && t.text.equals("(")) {
                Expr inner = parseTernary();
                expectOp(")");
                return inner;
            }
            throw new IllegalStateException("Unexpected token " + t.text);
        }
    }

    private static Expr variable(String rawName) {
        String name = rawName.toLowerCase(Locale.ROOT);
        if (name.equals("true") || name.equals("false")) {
            double v = name.equals("true") ? 1.0D : 0.0D;
            return ctx -> v;
        }
        int dot = name.indexOf('.');
        if (dot < 0) return ZERO;
        String ns = name.substring(0, dot);
        String key = name.substring(dot + 1);
        return switch (ns) {
            case "q", "query" -> ctx -> ctx.query(key);
            case "v", "variable" -> ctx -> ctx.variables.getOrDefault(key, 0.0D);
            case "t", "temp" -> ctx -> ctx.temp.getOrDefault(key, 0.0D);
            case "c", "context" -> ctx -> ctx.client.getOrDefault(key, 0.0D);
            case "option", "options" -> ctx -> ctx.option(key);
            case "lunar" -> ctx -> ctx.client.getOrDefault(name, 0.0D);
            case "math" -> {
                if (key.equals("pi")) yield ctx -> Math.PI;
                if (key.equals("e")) yield ctx -> Math.E;
                yield ZERO;
            }
            default -> ZERO;
        };
    }

    private static void assign(String rawTarget, double value, Context ctx) {
        String target = rawTarget.toLowerCase(Locale.ROOT);
        int dot = target.indexOf('.');
        if (dot < 0) return;
        String ns = target.substring(0, dot);
        String key = target.substring(dot + 1);
        if (ns.equals("v") || ns.equals("variable")) {
            ctx.variables.put(key, value);
        } else if (ns.equals("t") || ns.equals("temp")) {
            ctx.temp.put(key, value);
        }
    }

    private static double arg(double[] a, int i, double fallback) {
        return i < a.length ? a[i] : fallback;
    }

    private static double call(String fn, double[] a, Context ctx) {
        double a0 = arg(a, 0, 0.0D);
        double a1 = arg(a, 1, 0.0D);
        double a2 = arg(a, 2, 0.0D);
        switch (fn) {
            case "math.abs":
            case "abs":
                return Math.abs(a0);
            case "math.sin":
            case "sin":
                // Minecraft Bedrock Molang trig functions operate in DEGREES, not radians.
                return Math.sin(Math.toRadians(a0));
            case "math.cos":
            case "cos":
                return Math.cos(Math.toRadians(a0));
            case "math.tan":
            case "tan":
                return Math.tan(Math.toRadians(a0));
            case "math.asin":
                return Math.toDegrees(Math.asin(Math.max(-1.0D, Math.min(1.0D, a0))));
            case "math.acos":
                return Math.toDegrees(Math.acos(Math.max(-1.0D, Math.min(1.0D, a0))));
            case "math.atan":
                return Math.toDegrees(Math.atan(a0));
            case "math.atan2":
                return Math.toDegrees(Math.atan2(a0, a1));
            case "math.sqrt":
                return a0 <= 0.0D ? 0.0D : Math.sqrt(a0);
            case "math.floor":
                return Math.floor(a0);
            case "math.ceil":
                return Math.ceil(a0);
            case "math.round":
                return (double) Math.round(a0);
            case "math.trunc":
                return a0 < 0 ? Math.ceil(a0) : Math.floor(a0);
            case "math.exp":
                return Math.exp(a0);
            case "math.ln":
                return a0 <= 0.0D ? 0.0D : Math.log(a0);
            case "math.clamp":
                return Math.max(a1, Math.min(a2, a0));
            case "math.min":
                return Math.min(a0, a1);
            case "math.max":
                return Math.max(a0, a1);
            case "math.pow":
                return Math.pow(a0, a1);
            case "math.mod":
                return a1 == 0.0D ? 0.0D : a0 - a1 * Math.floor(a0 / a1);
            case "math.lerp":
                return a0 + (a1 - a0) * a2;
            case "math.random":
                return a.length >= 2 ? a0 + ThreadLocalRandom.current().nextDouble() * (a1 - a0)
                        : ThreadLocalRandom.current().nextDouble();
            case "math.random_integer":
                if (a.length < 2) return 0.0D;
                return Math.floor(a0 + ThreadLocalRandom.current().nextDouble() * (a1 - a0 + 1.0D));
            case "math.sign":
                return Math.signum(a0);
            case "lunar.sigmoid": {
                // (value, magnitude, steepness) or (value, min, max)
                if (Math.abs(a2) <= 4.0D) {
                    return a1 * Math.tanh(a0 * a2);
                }
                return a1 + (a2 - a1) / (1.0D + Math.exp(-a0));
            }
            case "lunar.interval": {
                double period = a0;
                double window = a1;
                if (period <= 0.0D) return 0.0D;
                double m = ctx.lifeTime - period * Math.floor(ctx.lifeTime / period);
                return m < window ? 1.0D : 0.0D;
            }
            case "lunar.movewave_sin":
                return Math.sin(ctx.lifeTime * a0 + a2) * a1;
            case "lunar.movewave_cos":
                return Math.cos(ctx.lifeTime * a0 + a2) * a1;
            case "lunar.speed_vibration":
                return Math.sin(ctx.lifeTime * Math.max(0.001D, a0) * 800.0D) * 2.0D;
            default:
                if (fn.startsWith("math.")) {
                    // unknown math function: tolerate by returning 0 (like Molang default)
                    return 0.0D;
                }
                return 0.0D;
        }
    }
}
