package school.sptech.geracaoPDF;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class EmailRelatorio {

    private static final URI RESEND_EMAILS = URI.create("https://api.resend.com/emails");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    private final URI endpoint;
    private final String apiKey;
    private final String remetente;
    private final String destinatario;

    EmailRelatorio(String apiKey, String de, String para) {
        this(RESEND_EMAILS, apiKey, de, para);
    }

    EmailRelatorio(URI endpoint, String apiKey, String de, String para) {
        if (!apiKey.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("RESEND_API_KEY tem um formato inválido.");
        }
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        remetente = endereco(de, "RELATORIO_EMAIL_DE");
        destinatario = endereco(para, "RELATORIO_EMAIL_PARA");
    }

    String enviar(Path pdf, LocalDate semana) throws IOException {
        String periodo = semana.format(DATA) + " a " + semana.plusDays(6).format(DATA);
        Map<String, String> anexo = Map.of(
                "filename", pdf.getFileName().toString(),
                "content_type", "application/pdf",
                "content", Base64.getEncoder().encodeToString(Files.readAllBytes(pdf)));
        String mensagem = JSON.writeValueAsString(Map.of(
                "from", remetente,
                "to", List.of(destinatario),
                "subject", "AirPulse | Relatório semanal de alertas",
                "text", "Segue em anexo o relatório de alertas do período de " + periodo + ".",
                "attachments", List.of(anexo)));
        HttpRequest pedido = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + apiKey)
                .header("User-Agent", "AirPulse")
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(mensagem))
                .build();

        HttpResponse<String> resposta;
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()) {
            resposta = http.send(pedido, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Envio por e-mail interrompido.", e);
        }
        if (resposta.statusCode() < 200 || resposta.statusCode() >= 300) {
            throw falhaResend(resposta);
        }

        JsonNode id = JSON.readTree(resposta.body()).path("id");
        if (!id.isTextual() || id.textValue().isBlank()) {
            throw new IOException("A resposta da Resend veio sem o ID do e-mail.");
        }
        return id.textValue();
    }

    private IOException falhaResend(HttpResponse<String> resposta) {
        String mensagem = "A Resend respondeu com HTTP " + resposta.statusCode() + ".";
        String codigo;
        try {
            JsonNode erro = JSON.readTree(resposta.body());
            codigo = erro == null ? "" : erro.path("name").asText();
        } catch (JsonProcessingException e) {
            return new IOException(mensagem);
        }

        String orientacao = switch (codigo) {
            case "invalid_permission", "restricted_api_key", "suspended_api_key", "missing_api_key" ->
                    " Confira se RESEND_API_KEY está ativa e tem permissão de envio.";
            case "validation_error" -> {
                if (resposta.statusCode() != 403) {
                    yield "";
                }
                yield remetente.endsWith("@resend.dev")
                        ? " Com remetente resend.dev, RELATORIO_EMAIL_PARA deve ser o e-mail da conta Resend."
                        : " Confira se RELATORIO_EMAIL_DE pertence a um domínio verificado na Resend.";
            }
            default -> "";
        };
        return new IOException(mensagem + orientacao);
    }

    private static String endereco(String valor, String variavel) {
        if (!valor.matches("[^\\s@,;<>\\p{Cntrl}]+@[^\\s@,;<>\\p{Cntrl}]+")) {
            throw new IllegalArgumentException(variavel + " deve conter um único endereço de e-mail.");
        }
        return valor;
    }
}
