package school.sptech.geracaoPDF;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import school.sptech.dto.AlertaGoldDto;
import school.sptech.service.AlertaConsolidator;

public class RelatorioSemanal {

    static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

    public void gerar(List<AlertaGoldDto> eventos, LocalDate inicio, LocalDate dataGeracao, Path destino)
            throws IOException {
        LocalDate fim = inicio.plusDays(6);
        var consolidacao = AlertaConsolidator.consolidarComResumo(eventos);
        Map<String, AlertaGoldDto> aberturas = new HashMap<>();
        int eventosSemId = 0;
        for (AlertaGoldDto evento : eventos) {
            if (evento == null || evento.alertaId() == null || evento.alertaId().isBlank()) {
                eventosSemId++;
            } else if ("ABERTURA".equals(evento.tipoEvento())) {
                aberturas.putIfAbsent(evento.alertaId(), evento);
            }
        }

        int alertasDescartados = consolidacao.gruposInconsistentes() + consolidacao.timestampsInvalidos();
        List<Incidente> incidentes = new ArrayList<>();
        for (AlertaGoldDto alerta : consolidacao.consolidados()) {
            LocalDateTime abertura;
            try {
                if (alerta.tsAbertura() == null || alerta.tsAbertura().isBlank()) {
                    alertasDescartados++;
                    continue;
                }
                abertura = horarioLocal(alerta.tsAbertura());
            } catch (DateTimeParseException e) {
                alertasDescartados++;
                continue;
            }
            if (!abertura.toLocalDate().isBefore(inicio) && !abertura.toLocalDate().isAfter(fim)) {
                AlertaGoldDto eventoAbertura = aberturas.get(alerta.alertaId());
                Double uso = alerta.valorAberturaPct();
                if (uso == null && eventoAbertura != null) {
                    uso = eventoAbertura.valorAberturaPct();
                }
                incidentes.add(new Incidente(alerta, abertura, horarioLocal(alerta.tsEvento()), uso,
                        eventoAbertura == null ? null : eventoAbertura.limiarViolado()));
            }
        }
        incidentes.sort(Comparator.comparing(Incidente::abertura).reversed()
                .thenComparing(i -> i.alerta().alertaId()));

        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);

        Context contexto = new Context(Locale.forLanguageTag("pt-BR"));
        contexto.setVariable("inicioSemana", inicio);
        contexto.setVariable("fimSemana", fim);
        contexto.setVariable("dataGeracao", dataGeracao);
        contexto.setVariable("incidentes", incidentes);
        contexto.setVariable("totalCriticos", incidentes.stream().filter(i -> "CRITICO".equals(i.nivel())).count());
        contexto.setVariable("totalAtencao", incidentes.stream().filter(i -> "ATENCAO".equals(i.nivel())).count());
        contexto.setVariable("alertasDescartados", alertasDescartados);
        contexto.setVariable("eventosSemId", eventosSemId);
        try (InputStream logo = RelatorioSemanal.class.getResourceAsStream("/templates/airpulse-logo.png")) {
            if (logo == null) {
                throw new IOException("Logotipo AirPulse não encontrado nos recursos do projeto.");
            }
            contexto.setVariable("logoAirPulse", "data:image/png;base64," + Base64.getEncoder().encodeToString(logo.readAllBytes()));
        }

        String html = engine.process("relatorio-incidentes", contexto);
        Path arquivo = destino.toAbsolutePath();
        Path pasta = Files.createDirectories(arquivo.getParent());
        Path temporario = Files.createTempFile(pasta, "airpulse-", ".tmp");
        try {
            try (OutputStream saida = Files.newOutputStream(temporario)) {
                new PdfRendererBuilder().withHtmlContent(html, null).toStream(saida).run();
            }
            Files.move(temporario, arquivo, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporario);
        }
    }

    private static LocalDateTime horarioLocal(String timestamp) {
        return LocalDateTime.ofInstant(Instant.parse(timestamp.trim()), FUSO);
    }

    public record Incidente(AlertaGoldDto alerta, LocalDateTime abertura, LocalDateTime ultimoEvento,
                            Double usoAbertura, Double limiteAbertura) {

        public String nivel() {
            return alerta.maiorNivel() == null ? alerta.nivel() : alerta.maiorNivel();
        }

        public String status() {
            return switch (alerta.emAbertoAposEvento()) {
                case null -> "Indeterminado";
                case Boolean aberto -> aberto ? "Aberto" : "Encerrado";
            };
        }
    }
}
