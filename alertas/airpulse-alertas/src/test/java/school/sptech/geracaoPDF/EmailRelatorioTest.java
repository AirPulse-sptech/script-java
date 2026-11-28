package school.sptech.geracaoPDF;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EmailRelatorioTest {

    private static final LocalDate SEMANA = LocalDate.of(2026, 11, 23);
    private static final byte[] PDF = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path pasta;
    private HttpServer servidor;
    private EmailRelatorio email;
    private final AtomicReference<Pedido> recebido = new AtomicReference<>();
    private final AtomicInteger status = new AtomicInteger(200);

    @BeforeEach
    void iniciarResendFalso() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/emails", exchange -> {
            try (exchange) {
                var corpo = new ObjectMapper().readTree(exchange.getRequestBody());
                recebido.set(new Pedido(exchange.getRequestMethod(), exchange.getRequestHeaders(), corpo));
                String jsonResposta = status.get() == 403
                        ? "{\"name\":\"validation_error\",\"message\":\"re_teste destino@example.com\"}"
                        : "{\"id\":\"mensagem-1\"}";
                byte[] resposta = jsonResposta.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status.get(), resposta.length);
                exchange.getResponseBody().write(resposta);
            }
        });
        servidor.start();
        URI endpoint = URI.create("http://127.0.0.1:" + servidor.getAddress().getPort() + "/emails");
        email = new EmailRelatorio(endpoint, "re_teste", "onboarding@resend.dev", "destino@example.com");
    }

    @AfterEach
    void pararServidor() {
        servidor.stop(0);
    }

    @Test
    void enviaPdfEmBase64EPeriodoDaSemana() throws IOException {
        Path pdf = Files.write(pasta.resolve("airpulse-incidentes.pdf"), PDF);

        assertEquals("mensagem-1", email.enviar(pdf, SEMANA));
        Pedido pedido = recebido.get();
        assertEquals("POST", pedido.metodo());
        assertEquals("Bearer re_teste", pedido.headers().getFirst("Authorization"));
        assertEquals("AirPulse", pedido.headers().getFirst("User-Agent"));
        assertFalse(pedido.headers().getFirst("Idempotency-Key").isBlank());
        assertEquals("onboarding@resend.dev", pedido.json().path("from").asText());
        assertEquals("destino@example.com", pedido.json().path("to").get(0).asText());
        assertTrue(pedido.json().path("text").asText().contains("23/11/2026 a 29/11/2026"));
        var anexo = pedido.json().path("attachments").get(0);
        assertEquals(pdf.getFileName().toString(), anexo.path("filename").asText());
        assertEquals("application/pdf", anexo.path("content_type").asText());
        assertArrayEquals(PDF, anexo.path("content").binaryValue());
    }

    @Test
    void informaFalhaDaApiEPreservaPdf() throws IOException {
        status.set(403);
        Path pdf = Files.write(pasta.resolve("airpulse-incidentes.pdf"), PDF);

        IOException erro = assertThrows(IOException.class, () -> email.enviar(pdf, SEMANA));
        assertTrue(erro.getMessage().contains("HTTP 403"));
        assertTrue(erro.getMessage().contains("RELATORIO_EMAIL_PARA"));
        assertFalse(erro.getMessage().contains("re_teste"));
        assertFalse(erro.getMessage().contains("destino@example.com"));
        assertArrayEquals(PDF, Files.readAllBytes(pdf));
    }

    @Test
    void exigeUmUnicoEnderecoDeDestino() {
        assertThrows(IllegalArgumentException.class, () ->
                new EmailRelatorio("re_teste", "onboarding@resend.dev", "um@example.com,dois@example.com"));
    }

    private record Pedido(String metodo, Headers headers, JsonNode json) {
    }
}
