package com.knowflow.common.http;

import com.knowflow.common.config.KnowFlowProperties;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Builds RestClients for OpenAI-compatible providers. Optional HTTP proxy is required
 * on networks that cannot reach Google/OpenAI directly (common Clash/V2Ray setups).
 */
public final class OutboundHttp {

    private OutboundHttp() {
    }

    public static RestClient restClient(String baseUrl, String apiKey, KnowFlowProperties.HttpProxy proxy) {
        HttpClient.Builder http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20));
        if (proxy != null
                && StringUtils.hasText(proxy.getHost())
                && proxy.getPort() > 0
                && proxy.getPort() <= 65535) {
            http.proxy(ProxySelector.of(new InetSocketAddress(proxy.getHost().trim(), proxy.getPort())));
        }
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http.build());
        factory.setReadTimeout(Duration.ofSeconds(120));
        return RestClient.builder()
                .requestFactory(factory)
                .baseUrl(baseUrl.replaceAll("/+$", ""))
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
    }
}
