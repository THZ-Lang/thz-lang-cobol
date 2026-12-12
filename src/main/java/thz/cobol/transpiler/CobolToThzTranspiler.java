package thz.cobol.transpiler;

import thz.cobol.model.*;

import java.util.List;

/**
 * CobolToThzTranspiler — Transpila a lógica completa de um programa COBOL
 * (Data Division e Procedure Division) para um módulo nativo THZ-LANG.
 */
public final class CobolToThzTranspiler {

    private CobolToThzTranspiler() {}

    /**
     * Transpila um programa COBOL em código-fonte THZ-LANG idiomático.
     */
    public static String transpile(CobolProgram program) {
        StringBuilder sb = new StringBuilder();

        String moduleName = toPascalCase(program.programId());

        sb.append("PROGRAMA ").append(moduleName).append("\n\n");

        sb.append("METADADOS_ARQUITETURA\n");
        sb.append("    DOMINIO: \"ModernizacaoLegado\"\n");
        sb.append("    SUBDOMINIO: \"ProcessamentoCOBOL\"\n");
        sb.append("    CAMADA: \"Dominio\"\n");
        sb.append("    VERSAO: \"0.1.0\"\n");
        sb.append("    AUTOR: \"THZ-LANG COBOL Transpiler\"\n");
        sb.append("    SLO_LATENCIA_MAXIMA: \"5ms\"\n");
        sb.append("    CONFORMIDADE: \"ISO-IEC-10967\"\n");
        sb.append("FIM_METADADOS\n\n");

        // Estruturas de dados (Working Storage e Linkage)
        if (!program.workingStorage().isEmpty()) {
            sb.append("# --- DADOS DA WORKING-STORAGE ---\n");
            for (CobolField f : program.workingStorage()) {
                sb.append(CopybookToThzTranspiler.transpile(new CopybookAst(f.getName(), List.of(f))));
            }
        }

        if (!program.linkageSection().isEmpty()) {
            sb.append("# --- DADOS DA LINKAGE SECTION ---\n");
            for (CobolField f : program.linkageSection()) {
                sb.append(CopybookToThzTranspiler.transpile(new CopybookAst(f.getName(), List.of(f))));
            }
        }

        // Regra de Negócio principal
        sb.append("REGRA_NEGOCIO Regra").append(moduleName).append("\n");
        sb.append("    IDENTIFICADOR_REGRA: \"RN-CBL-").append(program.programId()).append("\"\n");
        sb.append("    RASTREIO_REQUISITO: \"REQ-CBL-MIGRATION\"\n");
        sb.append("    DESCRICAO: \"Lógica transpilada da PROCEDURE DIVISION do programa ").append(program.programId()).append("\"\n\n");

        for (CobolParagraph paragraph : program.paragraphs()) {
            emitOperacao(paragraph, sb);
        }

        sb.append("FIM_REGRA_NEGOCIO\n\n");
        sb.append("FIM_PROGRAMA\n");

        return sb.toString();
    }

    private static void emitOperacao(CobolParagraph paragraph, StringBuilder sb) {
        String opName = toPascalCase(paragraph.name());

        sb.append("    OPERACAO ").append(opName).append("() : LOGICO\n");
        sb.append("    INICIO\n");

        for (CobolStatement stmt : paragraph.statements()) {
            emitStatement(stmt, sb, 2);
        }

        sb.append("        RETORNE VERDADEIRO\n");
        sb.append("    FIM\n\n");
    }

    private static void emitStatement(CobolStatement stmt, StringBuilder sb, int indentLevel) {
        String indent = "    ".repeat(indentLevel);
        switch (stmt) {
            case CobolStatement.Move(String src, String dst) -> {
                String varDst = toSnakeCase(dst);
                String valSrc = formatValue(src);
                sb.append(indent).append(varDst).append(" <- ").append(valSrc).append("\n");
            }
            case CobolStatement.Compute(String target, String expr) -> {
                String varDst = toSnakeCase(target);
                String thzExpr = translateExpression(expr);
                sb.append(indent).append(varDst).append(" <- ").append(thzExpr).append("\n");
            }
            case CobolStatement.Add(String src, String dst, String giving) -> {
                String target = giving != null ? toSnakeCase(giving) : toSnakeCase(dst);
                sb.append(indent).append(target).append(" <- ").append(toSnakeCase(dst)).append(" + ").append(formatValue(src)).append("\n");
            }
            case CobolStatement.Subtract(String src, String dst, String giving) -> {
                String target = giving != null ? toSnakeCase(giving) : toSnakeCase(dst);
                sb.append(indent).append(target).append(" <- ").append(toSnakeCase(dst)).append(" - ").append(formatValue(src)).append("\n");
            }
            case CobolStatement.Multiply(String factor, String targetField, String giving) -> {
                String target = giving != null ? toSnakeCase(giving) : toSnakeCase(targetField);
                sb.append(indent).append(target).append(" <- ").append(toSnakeCase(targetField)).append(" * ").append(formatValue(factor)).append("\n");
            }
            case CobolStatement.Divide(String dividendOrDivisor, String other, boolean intoForm, String giving, String remainder) -> {
                String dividend = intoForm ? formatValue(other) : formatValue(dividendOrDivisor);
                String divisor = intoForm ? formatValue(dividendOrDivisor) : formatValue(other);
                String target = giving != null ? toSnakeCase(giving) : toSnakeCase(other);
                sb.append(indent).append(target).append(" <- ").append(dividend).append(" / ").append(divisor).append("\n");
                if (remainder != null && !remainder.isBlank()) {
                    sb.append(indent).append(toSnakeCase(remainder)).append(" <- ").append(dividend).append(" % ").append(divisor).append("\n");
                }
            }
            case CobolStatement.Display(List<String> items) -> {
                sb.append(indent).append("EXIBA ");
                StringBuilder concat = new StringBuilder();
                for (int i = 0; i < items.size(); i++) {
                    concat.append(formatValue(items.get(i)));
                    if (i + 1 < items.size()) concat.append(" + \" \" + ");
                }
                sb.append(concat).append("\n");
            }
            case CobolStatement.Perform(String target, Integer times, String until) -> {
                String targetOp = toPascalCase(target);
                if (times != null) {
                    sb.append(indent).append("PARA i DE 1 ATE ").append(times).append(" PASSO 1 FACA\n");
                    sb.append(indent).append("    ").append(targetOp).append("()\n");
                    sb.append(indent).append("FIM_PARA\n");
                } else if (until != null && !until.isBlank()) {
                    sb.append(indent).append("ENQUANTO NAO (").append(translateExpression(until)).append(") FACA\n");
                    sb.append(indent).append("    ").append(targetOp).append("()\n");
                    sb.append(indent).append("FIM_ENQUANTO\n");
                } else {
                    sb.append(indent).append(targetOp).append("()\n");
                }
            }
            case CobolStatement.PerformVarying(String target, String variable, String fromVal, String byVal, String until) -> {
                String var = toSnakeCase(variable);
                String targetOp = toPascalCase(target);
                String step = (byVal != null && !byVal.isBlank()) ? formatValue(byVal) : "1";
                sb.append(indent).append(var).append(" <- ").append(formatValue(fromVal)).append("\n");
                sb.append(indent).append("ENQUANTO NAO (").append(translateExpression(until)).append(") FACA\n");
                sb.append(indent).append("    ").append(targetOp).append("()\n");
                sb.append(indent).append("    ").append(var).append(" <- ").append(var).append(" + ").append(step).append("\n");
                sb.append(indent).append("FIM_ENQUANTO\n");
            }
            case CobolStatement.Call(String prog, List<String> params) -> {
                sb.append(indent).append("COBOL.chamar(\"").append(prog).append("\"");
                for (String p : params) {
                    sb.append(", ").append(toSnakeCase(p));
                }
                sb.append(")\n");
            }
            case CobolStatement.Goback() -> {
                sb.append(indent).append("RETORNE VERDADEIRO\n");
            }
            case CobolStatement.IfStatement(String cond, List<CobolStatement> thenB, List<CobolStatement> elseB) -> {
                sb.append(indent).append("SE ").append(translateExpression(cond)).append(" ENTAO\n");
                for (CobolStatement s : thenB) {
                    emitStatement(s, sb, indentLevel + 1);
                }
                if (!elseB.isEmpty()) {
                    sb.append(indent).append("SENAO\n");
                    for (CobolStatement s : elseB) {
                        emitStatement(s, sb, indentLevel + 1);
                    }
                }
                sb.append(indent).append("FIM_SE\n");
            }
            case CobolStatement.Evaluate(String subject, List<CobolStatement.WhenBranch> whenBranches, List<CobolStatement> otherBranch) -> {
                emitEvaluateChain(subject, whenBranches, 0, otherBranch, sb, indentLevel);
            }
        }
    }

    private static void emitEvaluateChain(
            String subject,
            List<CobolStatement.WhenBranch> branches,
            int index,
            List<CobolStatement> otherBranch,
            StringBuilder sb,
            int indentLevel
    ) {
        String indent = "    ".repeat(indentLevel);
        if (branches == null || index >= branches.size()) {
            if (otherBranch != null) {
                for (CobolStatement s : otherBranch) {
                    emitStatement(s, sb, indentLevel);
                }
            }
            return;
        }

        CobolStatement.WhenBranch branch = branches.get(index);
        String condExpr = buildWhenCondition(subject, branch.condition());
        sb.append(indent).append("SE ").append(condExpr).append(" ENTAO\n");
        for (CobolStatement s : branch.statements()) {
            emitStatement(s, sb, indentLevel + 1);
        }

        boolean hasNext = index + 1 < branches.size();
        boolean hasOther = otherBranch != null && !otherBranch.isEmpty();
        if (hasNext || hasOther) {
            sb.append(indent).append("SENAO\n");
            emitEvaluateChain(subject, branches, index + 1, otherBranch, sb, indentLevel + 1);
        }
        sb.append(indent).append("FIM_SE\n");
    }

    private static String buildWhenCondition(String subject, String whenCondition) {
        if (subject != null && subject.trim().equalsIgnoreCase("TRUE")) {
            return translateExpression(whenCondition);
        }
        if (subject != null && subject.trim().equalsIgnoreCase("FALSE")) {
            return "NAO (" + translateExpression(whenCondition) + ")";
        }
        return translateExpression(subject) + " == " + translateExpression(whenCondition);
    }

    private static String formatValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return "\"\"";
        }
        String s = raw.trim();
        if (s.equalsIgnoreCase("ZERO") || s.equalsIgnoreCase("ZEROS") || s.equalsIgnoreCase("ZEROES")) {
            return "0";
        }
        if (s.equalsIgnoreCase("SPACE") || s.equalsIgnoreCase("SPACES")) {
            return "\"\"";
        }
        if (s.length() >= 2 && ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\"")))) {
            return "\"" + s.substring(1, s.length() - 1) + "\"";
        }
        if (Character.isDigit(s.charAt(0)) || s.startsWith("-") || s.startsWith("+")) {
            return s;
        }
        return toSnakeCase(s);
    }

    static String translateExpression(String expr) {
        if (expr == null || expr.isBlank()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int n = expr.length();
        int i = 0;
        while (i < n) {
            char c = expr.charAt(i);
            if (c == '"' || c == '\'') {
                int start = i;
                char q = c;
                i++;
                while (i < n && expr.charAt(i) != q) {
                    i++;
                }
                if (i < n) i++;
                out.append("\"").append(expr, start + 1, Math.max(start + 1, i - 1)).append("\"");
            } else {
                int start = i;
                while (i < n && expr.charAt(i) != '"' && expr.charAt(i) != '\'') {
                    i++;
                }
                out.append(translateExpressionSegment(expr.substring(start, i)));
            }
        }
        return out.toString().trim();
    }

    private static String translateExpressionSegment(String segment) {
        String s = segment
                .replaceAll("(?i)\\bNOT\\s+EQUAL\\s+TO\\b", "!=")
                .replaceAll("(?i)\\bNOT\\s*=", "!=")
                .replaceAll("(?i)\\bGREATER\\s+THAN\\s+OR\\s+EQUAL\\s+TO\\b", ">=")
                .replaceAll("(?i)\\bLESS\\s+THAN\\s+OR\\s+EQUAL\\s+TO\\b", "<=")
                .replaceAll("(?i)\\bGREATER\\s+THAN\\b", ">")
                .replaceAll("(?i)\\bLESS\\s+THAN\\b", "<")
                .replaceAll("(?i)\\bEQUAL\\s+TO\\b", "==")
                .replaceAll("(?<![!<>=])=(?!=)", "==")
                .replaceAll("(?i)\\bAND\\b", "E")
                .replaceAll("(?i)\\bOR\\b", "OU")
                .replaceAll("(?i)\\bNOT\\b", "NAO")
                .replaceAll("(?i)\\b(ZERO|ZEROS|ZEROES)\\b", "0")
                .replaceAll("(?i)\\b(SPACE|SPACES)\\b", "\"\"")
                .replaceAll("(?i)\\bTRUE\\b", "VERDADEIRO")
                .replaceAll("(?i)\\bFALSE\\b", "FALSO");

        // Converte identificadores COBOL (contendo letras, dígitos e hífens) para snake_case
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b[A-Za-z][A-Za-z0-9_-]*\\b").matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String token = m.group();
            String rep = switch (token) {
                case "E", "OU", "NAO", "VERDADEIRO", "FALSO" -> token;
                default -> toSnakeCase(token);
            };
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String toSnakeCase(String cobolName) {
        if (cobolName == null) return "var";
        return cobolName.toLowerCase().replace("-", "_").trim();
    }

    private static String toPascalCase(String cobolName) {
        if (cobolName == null || cobolName.isBlank()) return "Op";
        String[] parts = cobolName.split("[-_]");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isBlank()) continue;
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) {
                sb.append(p.substring(1).toLowerCase());
            }
        }
        return sb.toString();
    }
}
