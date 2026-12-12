package thz.cobol.parser;

import thz.cobol.model.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CobolProcedureParser — Analisador da PROCEDURE DIVISION e orquestrador de programas COBOL.
 */
public final class CobolProcedureParser {

    private static final Pattern PROGRAM_ID_PATTERN = Pattern.compile("PROGRAM-ID\\.\\s*([A-Z0-9_-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PARAGRAPH_PATTERN = Pattern.compile("^([A-Z0-9_-]+)\\.\\s*$", Pattern.CASE_INSENSITIVE);

    /** Tokenizador único, usado tanto para análise quanto para cálculo de posições. */
    private static final Pattern COBOL_TOKEN_PATTERN =
            Pattern.compile("\"[^\"]*\"|'[^']*'|[A-Z0-9_()=<>+-]+|\\S", Pattern.CASE_INSENSITIVE);

    /** Palavras reservadas que nunca devem ser tratadas como nome de parágrafo. */
    private static final Set<String> RESERVED_PARAGRAPH_NAMES = Set.of(
            "IF", "THEN", "ELSE", "END-IF",
            "EVALUATE", "WHEN", "OTHER", "END-EVALUATE",
            "PERFORM", "MOVE", "COMPUTE", "ADD", "SUBTRACT", "MULTIPLY", "DIVIDE",
            "DISPLAY", "CALL", "GOBACK", "STOP");

    private static final Pattern MOVE_PATTERN = Pattern.compile("^MOVE\\s+(.+?)\\s+TO\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPUTE_PATTERN = Pattern.compile("^COMPUTE\\s+([A-Z0-9_-]+)\\s*=\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ADD_PATTERN = Pattern.compile("^ADD\\s+(.+?)\\s+TO\\s+(.+?)(?:\\s+GIVING\\s+(.+))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SUBTRACT_PATTERN = Pattern.compile("^SUBTRACT\\s+(.+?)\\s+FROM\\s+(.+?)(?:\\s+GIVING\\s+(.+))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MULTIPLY_PATTERN = Pattern.compile("^MULTIPLY\\s+(.+?)\\s+BY\\s+(.+?)(?:\\s+GIVING\\s+(.+))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIVIDE_INTO_PATTERN = Pattern.compile("^DIVIDE\\s+(.+?)\\s+INTO\\s+(.+?)(?:\\s+GIVING\\s+(.+?))?(?:\\s+REMAINDER\\s+(.+))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIVIDE_BY_PATTERN = Pattern.compile("^DIVIDE\\s+(.+?)\\s+BY\\s+(.+?)(?:\\s+GIVING\\s+(.+?))?(?:\\s+REMAINDER\\s+(.+))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PERFORM_VARYING_PATTERN = Pattern.compile("^PERFORM\\s+([A-Z0-9_-]+)\\s+VARYING\\s+([A-Z0-9_-]+)\\s+FROM\\s+(.+?)\\s+BY\\s+(.+?)\\s+UNTIL\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PERFORM_PATTERN = Pattern.compile("^PERFORM\\s+([A-Z0-9_-]+)(?:\\s+(\\d+)\\s+TIMES)?(?:\\s+UNTIL\\s+(.+))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DISPLAY_PATTERN = Pattern.compile("^DISPLAY\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CALL_PATTERN = Pattern.compile("^CALL\\s+(?:'([^']*)'|\"([^\"]*)\"|([A-Z0-9_-]+))(?:\\s+USING\\s+(.+))?$", Pattern.CASE_INSENSITIVE);

    /**
     * Faz o parsing completo de um programa COBOL (Data e Procedure Division).
     */
    public static CobolProgram parseProgram(String sourceCode) {
        Objects.requireNonNull(sourceCode, "Código-fonte COBOL não pode ser nulo");

        String programId = "PROGRAMA_COBOL";
        Matcher pidM = PROGRAM_ID_PATTERN.matcher(sourceCode);
        if (pidM.find()) {
            programId = pidM.group(1).toUpperCase();
        }

        // Separa seções DATA DIVISION e PROCEDURE DIVISION
        String dataPart = "";
        String procPart;

        int dataIdx = indexOfIgnoreCase(sourceCode, "DATA DIVISION.");
        int procIdx = indexOfIgnoreCase(sourceCode, "PROCEDURE DIVISION");

        if (dataIdx >= 0 && procIdx > dataIdx) {
            dataPart = sourceCode.substring(dataIdx + "DATA DIVISION.".length(), procIdx);
            procPart = sourceCode.substring(procIdx);
        } else if (procIdx >= 0) {
            procPart = sourceCode.substring(procIdx);
        } else {
            procPart = sourceCode;
        }

        // Analisa DATA DIVISION se presente
        List<CobolField> workingStorage = List.of();
        List<CobolField> linkageSection = List.of();
        List<CobolScreenItem> screenSection = List.of();

        if (!dataPart.isBlank()) {
            record SecaoEncontrada(String nome, int start, int headerLen) {}
            List<SecaoEncontrada> secoes = new ArrayList<>();

            int wsIdx = indexOfIgnoreCase(dataPart, "WORKING-STORAGE SECTION.");
            if (wsIdx >= 0) secoes.add(new SecaoEncontrada("WS", wsIdx, "WORKING-STORAGE SECTION.".length()));

            int lkIdx = indexOfIgnoreCase(dataPart, "LINKAGE SECTION.");
            if (lkIdx >= 0) secoes.add(new SecaoEncontrada("LK", lkIdx, "LINKAGE SECTION.".length()));

            int scIdx = indexOfIgnoreCase(dataPart, "SCREEN SECTION.");
            if (scIdx >= 0) secoes.add(new SecaoEncontrada("SC", scIdx, "SCREEN SECTION.".length()));

            secoes.sort(Comparator.comparingInt(SecaoEncontrada::start));

            if (secoes.isEmpty()) {
                workingStorage = CopybookParser.parse(programId + "_DATA", dataPart).getRootFields();
            } else {
                for (int i = 0; i < secoes.size(); i++) {
                    SecaoEncontrada atual = secoes.get(i);
                    int inicioConteudo = atual.start + atual.headerLen;
                    int fimConteudo = (i + 1 < secoes.size()) ? secoes.get(i + 1).start : dataPart.length();
                    String conteudo = dataPart.substring(inicioConteudo, fimConteudo);

                    switch (atual.nome) {
                        case "WS" -> workingStorage = CopybookParser.parse(programId + "_WS", conteudo).getRootFields();
                        case "LK" -> linkageSection = CopybookParser.parse(programId + "_LK", conteudo).getRootFields();
                        case "SC" -> screenSection = parseScreenSection(conteudo);
                    }
                }
            }
        }

        // Remove cabeçalho 'PROCEDURE DIVISION ... .'
        if (procIdx >= 0) {
            int dotIdx = procPart.indexOf('.');
            if (dotIdx >= 0) {
                procPart = procPart.substring(dotIdx + 1);
            }
        }

        List<CobolParagraph> paragraphs = parseParagraphs(procPart);
        return new CobolProgram(programId, workingStorage, linkageSection, paragraphs, screenSection);
    }

    private static List<CobolScreenItem> parseScreenSection(String scContent) {
        if (scContent == null || scContent.isBlank()) return List.of();
        List<CobolScreenItem> roots = new ArrayList<>();
        CobolScreenItem.Builder currentRoot = null;
        List<CobolScreenItem> currentChildren = new ArrayList<>();

        // Normaliza linhas e divide por declarações de nível (ex: 01 ..., 05 ...)
        String[] lines = scContent.split("\\R");
        StringBuilder currentStmt = new StringBuilder();

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("*")) continue;

            if (trimmed.matches("^\\d{2}\\b.*")) {
                if (!currentStmt.isEmpty()) {
                    processScreenStatement(currentStmt.toString(), roots, currentChildren);
                    currentStmt.setLength(0);
                }
            }
            if (!currentStmt.isEmpty()) currentStmt.append(" ");
            currentStmt.append(trimmed);
        }
        if (!currentStmt.isEmpty()) {
            processScreenStatement(currentStmt.toString(), roots, currentChildren);
        }

        // Consolida último root se houver
        if (!currentChildren.isEmpty() && !roots.isEmpty()) {
            int lastIdx = roots.size() - 1;
            CobolScreenItem last = roots.get(lastIdx);
            roots.set(lastIdx, new CobolScreenItem(
                    last.name(), last.level(), last.line(), last.column(), last.value(),
                    last.foregroundColor(), last.backgroundColor(),
                    last.highlight(), last.reverseVideo(), last.blink(), last.blankScreen(),
                    last.fromField(), last.toField(), last.usingField(),
                    List.copyOf(currentChildren)
            ));
        }

        return List.copyOf(roots);
    }

    private static void processScreenStatement(String stmt, List<CobolScreenItem> roots, List<CobolScreenItem> currentChildren) {
        String clean = stmt.trim();
        if (clean.endsWith(".")) clean = clean.substring(0, clean.length() - 1).trim();

        Matcher levelM = Pattern.compile("^(\\d{2})(?:\\s+([A-Z0-9_-]+))?", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (!levelM.find()) return;

        int level = Integer.parseInt(levelM.group(1));
        String name = levelM.group(2) != null ? levelM.group(2).toUpperCase() : "";

        CobolScreenItem.Builder builder = CobolScreenItem.builder(name, level);

        if (Pattern.compile("\\bBLANK\\s+SCREEN\\b", Pattern.CASE_INSENSITIVE).matcher(clean).find()) {
            builder.blankScreen(true);
        }
        if (Pattern.compile("\\bHIGHLIGHT\\b", Pattern.CASE_INSENSITIVE).matcher(clean).find()) {
            builder.highlight(true);
        }
        if (Pattern.compile("\\bREVERSE-VIDEO\\b", Pattern.CASE_INSENSITIVE).matcher(clean).find()) {
            builder.reverseVideo(true);
        }
        if (Pattern.compile("\\bBLINK\\b", Pattern.CASE_INSENSITIVE).matcher(clean).find()) {
            builder.blink(true);
        }

        Matcher lineM = Pattern.compile("\\bLINE(?:\\s+IS)?\\s+(\\d+)", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (lineM.find()) builder.line(Integer.parseInt(lineM.group(1)));

        Matcher colM = Pattern.compile("\\b(?:COL|COLUMN)(?:\\s+IS)?\\s+(\\d+)", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (colM.find()) builder.column(Integer.parseInt(colM.group(1)));

        Matcher fgM = Pattern.compile("\\bFOREGROUND-COLOU?R(?:\\s+IS)?\\s+(\\d+)", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (fgM.find()) builder.foregroundColor(Integer.parseInt(fgM.group(1)));

        Matcher bgM = Pattern.compile("\\bBACKGROUND-COLOU?R(?:\\s+IS)?\\s+(\\d+)", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (bgM.find()) builder.backgroundColor(Integer.parseInt(bgM.group(1)));

        Matcher valM = Pattern.compile("\\bVALUE(?:\\s+IS)?\\s+(\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (valM.find()) {
            String v = valM.group(2) != null ? valM.group(2) : valM.group(3);
            builder.value(v);
        }

        Matcher fromM = Pattern.compile("\\bFROM\\s+([A-Z0-9_-]+)", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (fromM.find()) builder.fromField(fromM.group(1).toUpperCase());

        Matcher toM = Pattern.compile("\\bTO\\s+([A-Z0-9_-]+)", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (toM.find()) builder.toField(toM.group(1).toUpperCase());

        Matcher usingM = Pattern.compile("\\bUSING\\s+([A-Z0-9_-]+)", Pattern.CASE_INSENSITIVE).matcher(clean);
        if (usingM.find()) builder.usingField(usingM.group(1).toUpperCase());

        CobolScreenItem item = builder.build();

        if (level == 1) {
            // Se já tínhamos um root anterior com filhos, consolida-o
            if (!currentChildren.isEmpty() && !roots.isEmpty()) {
                int lastIdx = roots.size() - 1;
                CobolScreenItem last = roots.get(lastIdx);
                roots.set(lastIdx, new CobolScreenItem(
                        last.name(), last.level(), last.line(), last.column(), last.value(),
                        last.foregroundColor(), last.backgroundColor(),
                        last.highlight(), last.reverseVideo(), last.blink(), last.blankScreen(),
                        last.fromField(), last.toField(), last.usingField(),
                        List.copyOf(currentChildren)
                ));
                currentChildren.clear();
            }
            roots.add(item);
        } else {
            currentChildren.add(item);
        }
    }

    private static List<CobolParagraph> parseParagraphs(String procCode) {
        List<CobolParagraph> paragraphs = new ArrayList<>();
        String currentParName = "MAIN_LOGIC";
        List<CobolStatement> currentStmts = new ArrayList<>();
        StringBuilder pendingSentence = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(new StringReader(procCode))) {
            String rawLine;
            while ((rawLine = reader.readLine()) != null) {
                String line = rawLine.trim();
                if (line.isBlank() || line.startsWith("*") || line.startsWith("/>")) continue;

                Matcher parM = PARAGRAPH_PATTERN.matcher(line);
                if (parM.matches() && !RESERVED_PARAGRAPH_NAMES.contains(parM.group(1).toUpperCase())) {
                    if (pendingSentence.length() > 0) {
                        for (String s : splitSentences(pendingSentence.toString(), null)) {
                            CobolStatement stmt = parseStatement(s.trim());
                            if (stmt != null) currentStmts.add(stmt);
                        }
                        pendingSentence.setLength(0);
                    }
                    if (!currentStmts.isEmpty()) {
                        paragraphs.add(new CobolParagraph(currentParName, currentStmts));
                        currentStmts = new ArrayList<>();
                    }
                    currentParName = parM.group(1).toUpperCase();
                    continue;
                }

                if (pendingSentence.length() > 0) {
                    pendingSentence.append(" ");
                }
                pendingSentence.append(line);

                // Não quebra sentenças enquanto bloco estruturado estiver aberto.
                if (isStructuredBlockOpen(pendingSentence.toString())) {
                    continue;
                }

                List<String> sentences = splitSentences(pendingSentence.toString(), pendingSentence);
                for (String s : sentences) {
                    s = s.trim();
                    if (!s.isBlank()) {
                        CobolStatement stmt = parseStatement(s);
                        if (stmt != null) {
                            currentStmts.add(stmt);
                        }
                    }
                }
            }

            if (pendingSentence.length() > 0) {
                for (String s : splitSentences(pendingSentence.toString(), null)) {
                    s = s.trim();
                    if (!s.isBlank()) {
                        CobolStatement stmt = parseStatement(s);
                        if (stmt != null) {
                            currentStmts.add(stmt);
                        }
                    }
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Erro ao processar parágrafos COBOL", e);
        }

        if (!currentStmts.isEmpty()) {
            paragraphs.add(new CobolParagraph(currentParName, currentStmts));
        }

        return paragraphs;
    }
    private static List<String> splitSentences(String text) {
        return splitSentences(text, null);
    }

    private static List<String> splitSentences(String line, StringBuilder leftover) {
        List<String> sentences = new ArrayList<>();
        boolean inDoubleQuote = false;
        boolean inSingleQuote = false;

        int start = 0;
        int ifDepth = 0;
        int evalDepth = 0;
        StringBuilder word = new StringBuilder();

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (c == '"' && !inSingleQuote) {
                word.setLength(0); // palavras antes de aspas não alteram a profundidade
                inDoubleQuote = !inDoubleQuote;
                continue;
            }
            if (c == '\'' && !inDoubleQuote) {
                word.setLength(0);
                inSingleQuote = !inSingleQuote;
                continue;
            }
            if (inDoubleQuote || inSingleQuote) {
                continue;
            }

            // Identificadores COBOL podem conter letras, dígitos, '_' e '-'.
            if (Character.isLetterOrDigit(c) || c == '_' || c == '-') {
                word.append(c);
                continue;
            }

            if (word.length() > 0) {
                String w = word.toString().toUpperCase();
                if (w.equals("IF")) {
                    ifDepth++;
                } else if (w.equals("END-IF")) {
                    if (ifDepth > 0) ifDepth--;
                } else if (w.equals("EVALUATE")) {
                    evalDepth++;
                } else if (w.equals("END-EVALUATE")) {
                    if (evalDepth > 0) evalDepth--;
                }
                word.setLength(0);
            }

            if (c == '.') {
                boolean isEndOfSentence = (i + 1 == line.length()) || Character.isWhitespace(line.charAt(i + 1));
                // Só encerra a sentença quando não há bloco IF/EVALUATE aberto.
                if (isEndOfSentence && ifDepth == 0 && evalDepth == 0) {
                    String s = line.substring(start, i).trim();
                    if (!s.isBlank()) {
                        sentences.add(s);
                    }
                    start = i + 1;
                }
            }
        }

        // Finaliza eventual palavra no fim do texto (ela pode abrir/fechar bloco).
        if (word.length() > 0) {
            String w = word.toString().toUpperCase();
            if (w.equals("IF")) ifDepth++;
            else if (w.equals("END-IF")) { if (ifDepth > 0) ifDepth--; }
            else if (w.equals("EVALUATE")) evalDepth++;
            else if (w.equals("END-EVALUATE")) { if (evalDepth > 0) evalDepth--; }
        }

        String rem = line.substring(start).trim();
        if (leftover != null) {
            leftover.setLength(0);
            leftover.append(rem);
        } else if (!rem.isBlank()) {
            sentences.add(rem);
        }
        return sentences;
    }

    public static CobolStatement parseStatement(String text) {
        String s = text.trim();
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1).trim();
        if (s.isBlank()) return null;

        // Blocos estruturados
        if (s.toUpperCase().startsWith("IF ")) {
            return parseIfStatement(s);
        }
        if (s.toUpperCase().startsWith("EVALUATE ")) {
            return parseEvaluateStatement(s);
        }

        if (s.equalsIgnoreCase("GOBACK") || s.equalsIgnoreCase("STOP RUN")) {
            return new CobolStatement.Goback();
        }

        Matcher mm = MOVE_PATTERN.matcher(s);
        if (mm.matches()) {
            return new CobolStatement.Move(mm.group(1).trim(), mm.group(2).trim());
        }

        Matcher cm = COMPUTE_PATTERN.matcher(s);
        if (cm.matches()) {
            return new CobolStatement.Compute(cm.group(1).trim(), cm.group(2).trim());
        }

        Matcher am = ADD_PATTERN.matcher(s);
        if (am.matches()) {
            return new CobolStatement.Add(am.group(1).trim(), am.group(2).trim(), am.group(3) != null ? am.group(3).trim() : null);
        }

        Matcher sm = SUBTRACT_PATTERN.matcher(s);
        if (sm.matches()) {
            return new CobolStatement.Subtract(sm.group(1).trim(), sm.group(2).trim(), sm.group(3) != null ? sm.group(3).trim() : null);
        }

        Matcher multM = MULTIPLY_PATTERN.matcher(s);
        if (multM.matches()) {
            return new CobolStatement.Multiply(multM.group(1).trim(), multM.group(2).trim(), multM.group(3) != null ? multM.group(3).trim() : null);
        }

        Matcher divIntoM = DIVIDE_INTO_PATTERN.matcher(s);
        if (divIntoM.matches()) {
            return new CobolStatement.Divide(
                    divIntoM.group(1).trim(),
                    divIntoM.group(2).trim(),
                    true,
                    divIntoM.group(3) != null ? divIntoM.group(3).trim() : null,
                    divIntoM.group(4) != null ? divIntoM.group(4).trim() : null);
        }

        Matcher divByM = DIVIDE_BY_PATTERN.matcher(s);
        if (divByM.matches()) {
            return new CobolStatement.Divide(
                    divByM.group(1).trim(),
                    divByM.group(2).trim(),
                    false,
                    divByM.group(3) != null ? divByM.group(3).trim() : null,
                    divByM.group(4) != null ? divByM.group(4).trim() : null);
        }

        Matcher pvM = PERFORM_VARYING_PATTERN.matcher(s);
        if (pvM.matches()) {
            return new CobolStatement.PerformVarying(
                    pvM.group(1).trim(),
                    pvM.group(2).trim(),
                    pvM.group(3).trim(),
                    pvM.group(4).trim(),
                    pvM.group(5).trim());
        }

        Matcher pm = PERFORM_PATTERN.matcher(s);
        if (pm.matches()) {
            Integer times = pm.group(2) != null ? Integer.valueOf(pm.group(2)) : null;
            return new CobolStatement.Perform(pm.group(1).trim(), times, pm.group(3) != null ? pm.group(3).trim() : null);
        }

        Matcher dm = DISPLAY_PATTERN.matcher(s);
        if (dm.matches()) {
            List<String> items = new ArrayList<>();
            Matcher itemM = Pattern.compile("\"[^\"]*\"|'[^']*'|[^\\s\"']+").matcher(dm.group(1));
            while (itemM.find()) {
                items.add(itemM.group());
            }
            return new CobolStatement.Display(items);
        }

        Matcher callM = CALL_PATTERN.matcher(s);
        if (callM.matches()) {
            String prog = callM.group(1) != null ? callM.group(1) : (callM.group(2) != null ? callM.group(2) : callM.group(3));
            List<String> params = List.of();
            if (callM.group(4) != null) {
                params = Arrays.stream(callM.group(4).split("\\s+")).map(String::trim).toList();
            }
            return new CobolStatement.Call(prog, params);
        }

        return null;
    }

    private static CobolStatement parseIfStatement(String s) {
        // Remove prefixo IF
        String body = s.substring(2).trim();
        int depth = 0;
        int elsePos = -1;
        int endIfPos = -1;
        List<String> tokens = tokenizeCobol(body);
        // localizar ELSE (depth 0) e END-IF final
        for (int i = 0; i < tokens.size(); i++) {
            String t = normalizeToken(tokens.get(i));
            if (t.equals("IF")) depth++;
            else if (t.equals("END-IF")) {
                if (depth == 0) { endIfPos = tokenIndexToCharPos(body, tokens, i); break; }
                depth--;
            } else if (t.equals("ELSE") && depth == 0 && elsePos < 0) {
                elsePos = tokenIndexToCharPos(body, tokens, i);
            }
        }
        String condAndThen;
        String elsePart = null;
        if (endIfPos >= 0) {
            String beforeEnd = body.substring(0, endIfPos).trim();
            if (elsePos >= 0 && elsePos < endIfPos) {
                condAndThen = body.substring(0, elsePos).trim();
                elsePart = body.substring(elsePos + 4, endIfPos).trim(); // after ELSE
            } else {
                condAndThen = beforeEnd;
            }
        } else {
            // sem END-IF explícito; tenta dividir por ELSE no nível 0
            if (elsePos >= 0) {
                condAndThen = body.substring(0, elsePos).trim();
                elsePart = body.substring(elsePos + 4).trim();
            } else {
                condAndThen = body;
            }
        }

        // separa condição do THEN/bloco
        String condition;
        String thenPart;
        int thenIdx = indexOfKeywordAtLevel0(condAndThen, "THEN");
        if (thenIdx >= 0) {
            condition = condAndThen.substring(0, thenIdx).trim();
            thenPart = condAndThen.substring(thenIdx + 4).trim();
        } else {
            // heurística: condição até primeiro comando reconhecido
            SplitCond sc = splitConditionAndStatements(condAndThen);
            condition = sc.condition;
            thenPart = sc.statementsText;
        }

        List<CobolStatement> thenStmts = parseStatementList(thenPart);
        List<CobolStatement> elseStmts = parseStatementList(elsePart);
        return new CobolStatement.IfStatement(condition.trim(), thenStmts, elseStmts);
    }

    private static CobolStatement parseEvaluateStatement(String s) {
        String body = s.substring("EVALUATE".length()).trim();
        // subject = até primeiro WHEN no nível 0
        int whenPos = indexOfKeywordAtLevel0(body, "WHEN");
        String subject;
        String rest;
        if (whenPos >= 0) {
            subject = body.substring(0, whenPos).trim();
            rest = body.substring(whenPos).trim();
        } else {
            subject = body;
            rest = "";
        }
        // remove END-EVALUATE final
        String upperRest = rest.toUpperCase();
        int endEval = upperRest.lastIndexOf("END-EVALUATE");
        if (endEval >= 0) {
            rest = rest.substring(0, endEval).trim();
        }

        List<CobolStatement.WhenBranch> whens = new ArrayList<>();
        List<CobolStatement> other = new ArrayList<>();
        List<String> tokens = tokenizeCobol(rest);
        int i = 0;
        while (i < tokens.size()) {
            if (!normalizeToken(tokens.get(i)).equals("WHEN")) { i++; continue; }
            int start = tokenIndexToCharPos(rest, tokens, i) + 4; // after WHEN
            // find next WHEN at level 0 or end
            int j = i + 1;
            int depthIf = 0;
            int depthEval = 0;
            int nextWhen = -1;
            while (j < tokens.size()) {
                String t = normalizeToken(tokens.get(j));
                if (t.equals("IF")) depthIf++;
                else if (t.equals("END-IF") && depthIf > 0) depthIf--;
                else if (t.equals("EVALUATE")) depthEval++;
                else if (t.equals("END-EVALUATE") && depthEval > 0) depthEval--;
                else if (t.equals("WHEN") && depthIf == 0 && depthEval == 0) { nextWhen = tokenIndexToCharPos(rest, tokens, j); break; }
                j++;
            }
            String segment = (nextWhen >= 0 ? rest.substring(start, nextWhen) : rest.substring(start)).trim();
            // WHEN OTHER ... (OTHER precisa ser palavra isolada, não prefixo de identificador)
            Matcher otherM = Pattern.compile("^OTHER(?=[\\s.]|$)", Pattern.CASE_INSENSITIVE).matcher(segment);
            if (otherM.find()) {
                String otherText = segment.substring(otherM.end()).trim();
                other = parseStatementList(otherText);
            } else {
                SplitCond sc = splitConditionAndStatements(segment);
                String cond = sc.condition;
                String stmtsText = sc.statementsText;
                if (cond.isBlank() && !stmtsText.isBlank()) {
                    // fallback: first token as condition
                    cond = stmtsText;
                    stmtsText = "";
                }
                whens.add(new CobolStatement.WhenBranch(cond.trim(), parseStatementList(stmtsText)));
            }
            if (nextWhen < 0) break;
            // move i to token index of next WHEN
            i = j;
        }

        return new CobolStatement.Evaluate(subject.trim(), whens, other);
    }

    private static List<CobolStatement> parseStatementList(String text) {
        if (text == null || text.isBlank()) return List.of();
        List<CobolStatement> out = new ArrayList<>();
        // split on periods and also on statement boundaries for simple commands
        List<String> parts = splitSentences(text, null);
        if (parts.isEmpty() && !text.isBlank()) parts = List.of(text.trim());
        // if splitSentences returned nothing but text has no period, try to parse as one/inline statements
        if (parts.isEmpty()) {
            parts = splitInlineStatements(text.trim());
        } else {
            // also split parts that may contain multiple statements without periods (best effort)
            List<String> expanded = new ArrayList<>();
            for (String p : parts) {
                expanded.addAll(splitInlineStatements(p.trim()));
            }
            parts = expanded;
        }
        for (String p : parts) {
            String t = p.trim();
            if (t.isBlank()) continue;
            CobolStatement st = parseStatement(t);
            if (st != null) out.add(st);
        }
        return out;
    }

    private static List<String> splitInlineStatements(String text) {
        if (text == null || text.isBlank()) return List.of();
        // Divide comandos encadeados sem ponto final. O rastreamento de profundidade
        // começa no primeiro token (inclusive quando é IF/EVALUATE), de modo que um
        // bloco aninhado não seja quebrado e comandos após o END-IF/END-EVALUATE sim.
        List<String> tokens = tokenizeCobol(text);
        List<Integer> boundaries = new ArrayList<>();
        boundaries.add(0);
        int depthIf = 0;
        int depthEval = 0;
        for (int i = 0; i < tokens.size(); i++) {
            String t = normalizeToken(tokens.get(i));
            String prev = i > 0 ? normalizeToken(tokens.get(i - 1)) : "";

            // Abertura de bloco: o novo comando começa *antes* de incrementar a profundidade.
            if (i > 0 && depthIf == 0 && depthEval == 0
                    && isStatementStart(t) && !isContinuationKeyword(t, prev)) {
                boundaries.add(tokenIndexToCharPos(text, tokens, i));
            }

            if (t.equals("IF")) {
                depthIf++;
            } else if (t.equals("END-IF")) {
                if (depthIf > 0) depthIf--;
            } else if (t.equals("EVALUATE")) {
                depthEval++;
            } else if (t.equals("END-EVALUATE")) {
                if (depthEval > 0) depthEval--;
            }
        }
        if (boundaries.size() == 1) return List.of(text.trim());
        List<String> res = new ArrayList<>();
        for (int b = 0; b < boundaries.size(); b++) {
            int from = boundaries.get(b);
            int to = (b + 1 < boundaries.size()) ? boundaries.get(b + 1) : text.length();
            String part = text.substring(from, to).trim();
            if (!part.isBlank()) res.add(part);
        }
        return res;
    }

    private static boolean isStatementStart(String tokenUpper) {
        return switch (tokenUpper) {
            case "MOVE", "COMPUTE", "ADD", "SUBTRACT", "MULTIPLY", "DIVIDE", "PERFORM", "DISPLAY", "CALL", "IF", "EVALUATE", "GOBACK", "STOP" -> true;
            default -> false;
        };
    }

    private static boolean isContinuationKeyword(String tokenUpper, String prevUpper) {
        // avoid splitting "STOP RUN"
        return tokenUpper.equals("RUN") && prevUpper.equals("STOP");
    }

    private static boolean isStructuredBlockOpen(String text) {
        List<String> tokens = tokenizeCobol(text);
        int ifDepth = 0;
        int evalDepth = 0;
        for (String tok : tokens) {
            String t = normalizeToken(tok);
            if (t.equals("IF")) ifDepth++;
            else if (t.equals("END-IF") && ifDepth > 0) ifDepth--;
            else if (t.equals("EVALUATE")) evalDepth++;
            else if (t.equals("END-EVALUATE") && evalDepth > 0) evalDepth--;
        }
        return ifDepth > 0 || evalDepth > 0;
    }

    private static String normalizeToken(String tok) {
        if (tok == null) return "";
        String t = tok.trim().toUpperCase();
        while (t.endsWith(".")) t = t.substring(0, t.length() - 1);
        return t;
    }

    private static List<String> tokenizeCobol(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null) return tokens;
        Matcher m = COBOL_TOKEN_PATTERN.matcher(text);
        while (m.find()) tokens.add(m.group());
        return tokens;
    }

    private static int tokenIndexToCharPos(String text, List<String> tokens, int tokenIndex) {
        if (tokenIndex <= 0) return 0;
        int count = 0;
        Matcher m = COBOL_TOKEN_PATTERN.matcher(text);
        while (m.find()) {
            if (count == tokenIndex) return m.start();
            count++;
        }
        return text.length();
    }

    private static int indexOfKeywordAtLevel0(String text, String keyword) {
        List<String> tokens = tokenizeCobol(text);
        int depthIf = 0;
        int depthEval = 0;
        for (int i = 0; i < tokens.size(); i++) {
            String t = normalizeToken(tokens.get(i));
            if (t.equals("IF")) depthIf++;
            else if (t.equals("END-IF") && depthIf > 0) depthIf--;
            else if (t.equals("EVALUATE")) depthEval++;
            else if (t.equals("END-EVALUATE") && depthEval > 0) depthEval--;
            else if (t.equals(keyword.toUpperCase()) && depthIf == 0 && depthEval == 0) {
                return tokenIndexToCharPos(text, tokens, i);
            }
        }
        return -1;
    }

    private static final class SplitCond {
        final String condition;
        final String statementsText;
        SplitCond(String condition, String statementsText) { this.condition = condition; this.statementsText = statementsText; }
    }

    private static SplitCond splitConditionAndStatements(String text) {
        String t = text.trim();
        if (t.isEmpty()) return new SplitCond("", "");
        List<String> tokens = tokenizeCobol(t);
        for (int i = 0; i < tokens.size(); i++) {
            String tok = tokens.get(i).toUpperCase();
            if (isStatementStart(tok)) {
                // allow numeric literals/signs not as statement; statementStart covers keywords
                int pos = tokenIndexToCharPos(t, tokens, i);
                String cond = t.substring(0, pos).trim();
                String rest = t.substring(pos).trim();
                if (!cond.isEmpty()) return new SplitCond(cond, rest);
            }
        }
        return new SplitCond(t, "");
    }
    private static int indexOfIgnoreCase(String str, String search) {
        return str.toLowerCase().indexOf(search.toLowerCase());
    }
}
