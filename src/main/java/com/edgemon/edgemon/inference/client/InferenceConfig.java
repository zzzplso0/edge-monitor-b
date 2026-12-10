package com.edgemon.edgemon.inference.client;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

@Configuration
public class InferenceConfig {

    @Bean
    public RestClient inferenceRestClient(InferenceProperties inferenceProperties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(inferenceProperties.connectTimeout())
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(inferenceProperties.readTimeout());

        return RestClient.builder()
                .baseUrl(inferenceProperties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }
}
