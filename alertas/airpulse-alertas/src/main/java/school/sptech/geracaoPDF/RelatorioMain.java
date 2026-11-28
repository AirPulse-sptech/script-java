package school.sptech.geracaoPDF;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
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
        if (args.length > 2) {
            throw new IllegalArgumentException("Uso: RelatorioMain [segunda-feira AAAA-MM-DD] [arquivo.pdf]");
        }
        LocalDate hoje = LocalDate.now(RelatorioSemanal.FUSO);
        LocalDate inicio = args.length == 0
                ? hoje.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1)
                : LocalDate.parse(args[0]);
        if (inicio.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("Informe a segunda-feira da semana do relatório.");
        }
        Path destino = args.length == 2 ? Path.of(args[1])
                : Path.of("output", "pdf", "airpulse-incidentes-" + inicio + ".pdf");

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
    }
}
