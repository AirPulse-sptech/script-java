package school.sptech.geracaoPDF;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import school.sptech.config.S3Provider;
import school.sptech.dto.AlertaGoldDto;
import school.sptech.service.GoldReader;
import school.sptech.service.S3AlertLister;
import school.sptech.util.AlertUtils;
import school.sptech.util.LogUtils;
import software.amazon.awssdk.services.s3.S3Client;

public class RelatorioMain {

    public static void main(String[] args) throws IOException {
        List<String> argumentos = Arrays.asList(args);
        boolean enviarEmail = !argumentos.isEmpty() && "--email".equals(argumentos.getFirst());
        if (enviarEmail) {
            argumentos = argumentos.subList(1, argumentos.size());
        }
        if (argumentos.size() > 2) {
            throw new IllegalArgumentException("Uso: RelatorioMain [--email] [segunda-feira AAAA-MM-DD] [arquivo.pdf]");
        }
        LocalDate hoje = LocalDate.now(RelatorioSemanal.FUSO);
        LocalDate inicio = argumentos.isEmpty()
                ? hoje.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1)
                : LocalDate.parse(argumentos.getFirst());
        if (inicio.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("Informe a segunda-feira da semana do relatório.");
        }
        Path destino = argumentos.size() == 2 ? Path.of(argumentos.get(1))
                : Path.of("output", "pdf", "airpulse-incidentes-" + inicio + ".pdf");

        EmailRelatorio email = enviarEmail
                ? new EmailRelatorio(AlertUtils.requiredEnv("RESEND_API_KEY"),
                        AlertUtils.envOrDefault("RELATORIO_EMAIL_DE", "onboarding@resend.dev"),
                        AlertUtils.requiredEnv("RELATORIO_EMAIL_PARA"))
                : null;
        String bucket = AlertUtils.requiredEnv("aws_s3_bucket").replaceFirst("^s3://", "");
        String prefixo = AlertUtils.envOrDefault("aws_s3_alertas_prefix", "03-gold/");
        List<AlertaGoldDto> eventos = new ArrayList<>();
        try (S3Client s3 = new S3Provider().getS3Client()) {
            List<String> chaves = new S3AlertLister(s3).listar(bucket, prefixo);
            LogUtils.info("Arquivos Gold encontrados: " + chaves.size());
            GoldReader leitor = new GoldReader(s3);
            for (String chave : chaves) {
                try {
                    eventos.addAll(leitor.ler(bucket, chave));
                } catch (IOException | RuntimeException e) {
                    throw new IOException("Falha ao ler s3://" + bucket + "/" + chave, e);
                }
            }
        }

        new RelatorioSemanal().gerar(eventos, inicio, hoje, destino);
        LogUtils.info("Relatório gerado em " + destino.toAbsolutePath());
        if (email != null) {
            try {
                String mensagemId = email.enviar(destino, inicio);
                LogUtils.info("E-mail aceito pela Resend. ID da mensagem: " + mensagemId);
            } catch (IOException e) {
                throw new IOException("O PDF foi salvo, mas o envio por e-mail não foi confirmado pela Resend.", e);
            }
        }
    }
}
