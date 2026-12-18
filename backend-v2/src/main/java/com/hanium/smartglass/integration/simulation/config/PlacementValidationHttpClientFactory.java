package com.hanium.smartglass.integration.simulation.config;

import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.hanium.smartglass.integration.simulation.client.PlacementValidationRestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** No component/bean registration. Caller must close the returned client after its users stop. */
public final class PlacementValidationHttpClientFactory {
    private PlacementValidationHttpClientFactory() {}

    public static PlacementValidationRestClient create(URI baseUri, String serviceToken) {
        return create(baseUri, serviceToken, Duration.ofSeconds(5), Duration.ofSeconds(35));
    }

    public static PlacementValidationRestClient create(URI baseUri, String serviceToken,
            Duration connectTimeout, Duration readTimeout) {
        if (baseUri == null || !baseUri.isAbsolute() || baseUri.getHost() == null
                || !("http".equalsIgnoreCase(baseUri.getScheme())
                    || "https".equalsIgnoreCase(baseUri.getScheme()))
                || baseUri.getRawUserInfo() != null || baseUri.getRawQuery() != null
                || baseUri.getRawFragment() != null
                || !(baseUri.getRawPath().isEmpty() || baseUri.getRawPath().equals("/"))
                || baseUri.getPort() == 8226 || baseUri.getPort() == 0 || baseUri.getPort() > 65535) {
            throw new IllegalArgumentException("Invalid placement base URI configuration");
        }
        if (serviceToken == null || serviceToken.isBlank()
                || serviceToken.indexOf('\r') >= 0 || serviceToken.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("Invalid placement service token configuration");
        }
        validTimeout(connectTimeout);
        validTimeout(readTimeout);
        if (connectTimeout.compareTo(readTimeout) >= 0) {
            throw new IllegalArgumentException("Placement connect timeout must precede read timeout");
        }
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        HttpClient http = null;
        try {
            http = HttpClient.newBuilder().connectTimeout(connectTimeout)
                    .followRedirects(HttpClient.Redirect.NEVER).proxy(ProxySelector.of(null))
                    .executor(executor).build();
            var requests = new JdkClientHttpRequestFactory(http, executor);
            requests.setReadTimeout(readTimeout);
            requests.enableCompression(false);
            var rest = RestClient.builder().baseUrl(baseUri).requestFactory(requests).build();
            HttpClient ownedHttp = http;
            return new PlacementValidationRestClient(rest, serviceToken, readTimeout,
                    () -> shutdown(ownedHttp, executor));
        } catch (RuntimeException exception) {
            shutdown(http, executor);
            throw new IllegalArgumentException("Unable to construct placement transport");
        }
    }

    private static void validTimeout(Duration timeout) {
        if (timeout == null || timeout.compareTo(Duration.ofMillis(1)) < 0) {
            throw new IllegalArgumentException("Invalid placement timeout configuration");
        }
        try {
            timeout.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Invalid placement timeout configuration");
        }
    }

    private static void shutdown(HttpClient http, ExecutorService executor) {
        if (http != null) {
            http.shutdownNow();
        }
        executor.shutdownNow();
        try {
            boolean httpStopped = http == null || http.awaitTermination(Duration.ofSeconds(5));
            boolean executorStopped = executor.awaitTermination(5, TimeUnit.SECONDS);
            if (!httpStopped || !executorStopped) {
                throw new IllegalStateException("Placement transport shutdown incomplete");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
