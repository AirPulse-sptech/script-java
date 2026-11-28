package school.sptech.geracaoPDF;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import school.sptech.dto.AlertaGoldDto;

class RelatorioSemanalTest {

    private static final LocalDate INICIO = LocalDate.of(2026, 11, 23);

    @TempDir
    Path pasta;

    @Test
    void usaSemanaLocalEConsolidaAberturaEEncerramento() throws Exception {
        String abertura = "2026-11-23T03:00:00Z";
        String antesDaSemana = "2026-11-23T02:59:59Z";
        String fimDaSemana = "2026-11-30T02:59:59Z";
        String depoisDaSemana = "2026-11-30T03:00:00Z";
        List<AlertaGoldDto> eventos = List.of(
                evento("fmc-segunda", abertura, abertura, "ABERTURA", "ATENCAO", true, 80.0),
                evento("fmc-segunda", abertura, depoisDaSemana, "ENCERRAMENTO", "CRITICO", false, 95.0),
                evento("fmc-antes", antesDaSemana, antesDaSemana, "ABERTURA", "ATENCAO", true, 80.0),
                evento("fmc-domingo", fimDaSemana, fimDaSemana, "ABERTURA", "ATENCAO", true, null),
                evento("fmc-depois", depoisDaSemana, depoisDaSemana, "ABERTURA", "CRITICO", true, 90.0));

        String texto = gerarEExtrairTexto(eventos);

        assertTrue(texto.contains("2 alertas com abertura na semana"));
        assertTrue(texto.contains("1 com nível máximo crítico"), texto);
        assertTrue(texto.contains("1 com nível máximo de atenção"), texto);
        assertEquals(1, texto.split("fmc-segunda", -1).length - 1);
        assertTrue(texto.contains("23/11/2026 00:00"));
        assertTrue(texto.contains("29/11/2026 23:59"));
        assertTrue(texto.contains("fmc-domingo"));
        assertTrue(texto.contains("Encerrado"));
        assertTrue(texto.contains("Limiar: 80,0"));
        assertTrue(texto.contains("Limiar não informado"));
        assertFalse(texto.contains("fmc-antes"));
        assertFalse(texto.contains("fmc-depois"));
        assertFalse(texto.contains("95,0"));
    }

    @Test
    void geraPdfSemAlertasEIndicaRegistrosDescartados() throws Exception {
        String texto = gerarEExtrairTexto(List.of(
                evento("fmc-invalido", "sem-data", "2026-11-23T12:00:00Z", "ABERTURA", null, true, null)));

        assertTrue(texto.contains("0 alertas com abertura na semana"));
        assertTrue(texto.contains("Nenhum incidente aberto no período."));
        assertTrue(texto.contains("Alertas inválidos: 1"));
    }

    private String gerarEExtrairTexto(List<AlertaGoldDto> eventos) throws Exception {
        Path arquivo = pasta.resolve("relatorios").resolve("semana.pdf");
        new RelatorioSemanal().gerar(eventos, INICIO, INICIO.plusWeeks(1), arquivo);
        try (var pdf = Loader.loadPDF(arquivo.toFile())) {
            assertEquals(1, pdf.getNumberOfPages());
            return new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
        }
    }

    private static AlertaGoldDto evento(String fmc, String abertura, String data, String tipo,
                                       String nivel, boolean aberto, Double limiar) {
        return new AlertaGoldDto(fmc + ":cpu_pct", fmc, "PL-01", "cpu_pct", tipo, nivel, nivel,
                85.2, 85.2, limiar, abertura, data, aberto ? null : data, aberto, 1, 2, null, 3);
    }
}
