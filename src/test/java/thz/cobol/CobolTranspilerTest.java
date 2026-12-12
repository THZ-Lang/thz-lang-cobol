package thz.cobol;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import thz.cobol.model.CobolProgram;
import thz.cobol.model.CopybookAst;
import thz.cobol.parser.CobolProcedureParser;
import thz.cobol.parser.CopybookParser;
import thz.cobol.transpiler.CobolToThzTranspiler;
import thz.cobol.transpiler.CopybookToThzTranspiler;
import thz.lang.ast.ProgramaAst;
import thz.lang.lexico.ThzLexer;
import thz.lang.sintatico.ThzParser;

import static org.junit.jupiter.api.Assertions.*;

class CobolTranspilerTest {

    @Test
    @DisplayName("Deve transpilar Copybook para ESTRUTURA THZ-LANG com tipos mapeados")
    void testTranspilarCopybookParaEstruturaThz() {
        String copybook = """
            01  FOLHA-PAGAMENTO.
                05  FUNC-ID          PIC 9(6).
                05  FUNC-NOME        PIC X(40).
                05  SALARIO-BASE     PIC S9(9)V99 COMP-3.
                05  DESCONTO-INSS    PIC S9(7)V99 COMP-3.
            """;

        CopybookAst ast = CopybookParser.parse("FOLHA-PAGAMENTO", copybook);
        String thzCode = CopybookToThzTranspiler.transpile(ast);

        assertNotNull(thzCode);
        assertTrue(thzCode.contains("ESTRUTURA FolhaPagamento"));
        assertTrue(thzCode.contains("func_id : INTEIRO32"));
        assertTrue(thzCode.contains("func_nome : TEXTO"));
        assertTrue(thzCode.contains("salario_base : DECIMAL"));
        assertTrue(thzCode.contains("desconto_inss : DECIMAL"));
        assertTrue(thzCode.contains("FIM_ESTRUTURA"));
    }

    @Test
    @DisplayName("Deve transpilar lógica de PROCEDURE DIVISION para REGRA_NEGOCIO e OPERACAO THZ")
    void testTranspilarProcedureDivisionParaThz() {
        String cobolCode = """
            IDENTIFICATION DIVISION.
            PROGRAM-ID. CALC-JUROS.
            DATA DIVISION.
            WORKING-STORAGE SECTION.
            01  DADOS-CALCULO.
                05  VALOR-PRINCIPAL   PIC S9(9)V99 COMP-3.
                05  TAXA-MENSAL       PIC S9(3)V99 COMP-3.
                05  TOTAL-JUROS       PIC S9(9)V99 COMP-3.
            PROCEDURE DIVISION.
            CALCULAR.
                MOVE 1000.00 TO VALOR-PRINCIPAL.
                MOVE 5.00 TO TAXA-MENSAL.
                COMPUTE TOTAL-JUROS = VALOR-PRINCIPAL * (TAXA-MENSAL / 100).
                DISPLAY "Total Juros Calculado: " TOTAL-JUROS.
                GOBACK.
            """;

        CobolProgram program = CobolProcedureParser.parseProgram(cobolCode);
        String thzCode = CobolToThzTranspiler.transpile(program);

        assertNotNull(thzCode);
        assertTrue(thzCode.contains("PROGRAMA CalcJuros"));
        assertTrue(thzCode.contains("REGRA_NEGOCIO RegraCalcJuros"));
        assertTrue(thzCode.contains("OPERACAO Calcular() : LOGICO"));
        assertTrue(thzCode.contains("valor_principal <- 1000.00"));
        assertTrue(thzCode.contains("taxa_mensal <- 5.00"));
        assertTrue(thzCode.contains("total_juros <-"));
        assertTrue(thzCode.contains("EXIBA \"Total Juros Calculado: \""));
        assertTrue(thzCode.contains("RETORNE VERDADEIRO"));

        ProgramaAst ast = new ThzParser(new ThzLexer(thzCode).tokenize()).parse();
        assertNotNull(ast);
    }

    @Test
    @DisplayName("Deve traduzir expressões COBOL preservando literais e operadores compostos")
    void testTranslateExpression() {
        String cobolCode = """
            IDENTIFICATION DIVISION.
            PROGRAM-ID. EXPR-TEST.
            DATA DIVISION.
            WORKING-STORAGE SECTION.
            01  WS-SALDO     PIC S9(7)V99 COMP-3.
            01  WS-LIMITE    PIC S9(7)V99 COMP-3.
            01  WS-STATUS    PIC X(10).
            PROCEDURE DIVISION.
            VALIDAR.
                IF WS-SALDO >= 100 AND WS-LIMITE <= 5000 OR NOT WS-STATUS = "A=B"
                    MOVE "OK" TO WS-STATUS
                ELSE
                    MOVE "NEGADO" TO WS-STATUS
                END-IF.
                GOBACK.
            """;

        CobolProgram program = CobolProcedureParser.parseProgram(cobolCode);
        String thzCode = CobolToThzTranspiler.transpile(program);

        assertTrue(thzCode.contains("SE ws_saldo >= 100 E ws_limite <= 5000 OU NAO ws_status == \"A=B\" ENTAO"));
        assertTrue(thzCode.contains("ws_status <- \"OK\""));
        assertTrue(thzCode.contains("SENAO"));
        assertTrue(thzCode.contains("ws_status <- \"NEGADO\""));
        assertTrue(thzCode.contains("FIM_SE"));

        ProgramaAst ast = new ThzParser(new ThzLexer(thzCode).tokenize()).parse();
        assertNotNull(ast);
    }

    @Test
    @DisplayName("Deve transpilar MULTIPLY, DIVIDE (INTO/BY/GIVING/REMAINDER) e validar no ThzParser")
    void testTranspilarMultiplyEDivide() {
        String cobolCode = """
            IDENTIFICATION DIVISION.
            PROGRAM-ID. ARIT-TEST.
            DATA DIVISION.
            WORKING-STORAGE SECTION.
            01  WS-A      PIC 9(5).
            01  WS-B      PIC 9(5).
            01  WS-PROD   PIC 9(9).
            01  WS-QUOT   PIC 9(5).
            01  WS-RESTO  PIC 9(5).
            PROCEDURE DIVISION.
            CALC.
                MULTIPLY 3 BY WS-A GIVING WS-PROD.
                DIVIDE 2 INTO WS-B.
                DIVIDE WS-A BY 4 GIVING WS-QUOT REMAINDER WS-RESTO.
                GOBACK.
            """;

        CobolProgram program = CobolProcedureParser.parseProgram(cobolCode);
        String thzCode = CobolToThzTranspiler.transpile(program);

        assertTrue(thzCode.contains("ws_prod <- ws_a * 3"));
        assertTrue(thzCode.contains("ws_b <- ws_b / 2"));
        assertTrue(thzCode.contains("ws_quot <- ws_a / 4"));
        assertTrue(thzCode.contains("ws_resto <- ws_a % 4"));

        ProgramaAst ast = new ThzParser(new ThzLexer(thzCode).tokenize()).parse();
        assertNotNull(ast);
    }

    @Test
    @DisplayName("Deve transpilar EVALUATE (variável e TRUE) e PERFORM VARYING e validar no ThzParser")
    void testTranspilarEvaluateEPerformVarying() {
        String cobolCode = """
            IDENTIFICATION DIVISION.
            PROGRAM-ID. FLUXO-TEST.
            DATA DIVISION.
            WORKING-STORAGE SECTION.
            01  WS-COD    PIC 9(2).
            01  WS-IDX    PIC 9(3).
            01  WS-RES    PIC X(10).
            PROCEDURE DIVISION.
            PRINCIPAL.
                EVALUATE WS-COD
                    WHEN 1
                        MOVE "UM" TO WS-RES
                    WHEN 2
                        MOVE "DOIS" TO WS-RES
                    WHEN OTHER
                        MOVE "OUTRO" TO WS-RES
                END-EVALUATE.
                EVALUATE TRUE
                    WHEN WS-IDX >= 10
                        MOVE "ALTO" TO WS-RES
                    WHEN OTHER
                        MOVE "BAIXO" TO WS-RES
                END-EVALUATE.
                PERFORM PROCESSAR-ITEM VARYING WS-IDX FROM 1 BY 2 UNTIL WS-IDX > 10.
                GOBACK.
            PROCESSAR-ITEM.
                DISPLAY WS-IDX.
            """;

        CobolProgram program = CobolProcedureParser.parseProgram(cobolCode);
        String thzCode = CobolToThzTranspiler.transpile(program);

        assertTrue(thzCode.contains("SE ws_cod == 1 ENTAO"));
        assertTrue(thzCode.contains("SE ws_cod == 2 ENTAO"));
        assertTrue(thzCode.contains("SE ws_idx >= 10 ENTAO"));
        assertTrue(thzCode.contains("ws_idx <- 1"));
        assertTrue(thzCode.contains("ENQUANTO NAO (ws_idx > 10) FACA"));
        assertTrue(thzCode.contains("ProcessarItem()"));
        assertTrue(thzCode.contains("ws_idx <- ws_idx + 2"));
        assertTrue(thzCode.contains("FIM_ENQUANTO"));

        ProgramaAst ast = new ThzParser(new ThzLexer(thzCode).tokenize()).parse();
        assertNotNull(ast);
    }
}
