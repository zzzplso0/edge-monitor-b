package com.edgemon.edgemon.inference.client;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class InferenceClientTest {

    private static final String PREDICT_PATH = "/predict";
    private static final String NORMAL_RESPONSE = """
            {"isAnomaly": false, "score": -0.31, "modelVersion": "iforest-v1"}
            """;

    private static final WireMockServer modelServer = new WireMockServer(options().dynamicPort());

    static {
        modelServer.start();
    }

    @DynamicPropertySource
    static void inferenceProperties(DynamicPropertyRegistry registry) {
        registry.add("edgemon.inference.base-url", modelServer::baseUrl);
    }

    @AfterAll
    static void stopModelServer() {
        modelServer.stop();
    }

    @Autowired
    private InferenceClient inferenceClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private CircuitBreaker circuitBreaker;

    @BeforeEach
    void setUp() {
        modelServer.resetAll();
        circuitBreaker = circuitBreakerRegistry.circuitBreaker("inference");
        circuitBreaker.reset();
    }

    @Test
    @DisplayName("모델 서버가 정상 응답하면 판정 결과를 반환한다")
    void givenModelServerOk_whenPredict_thenReturnsResponse() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH))
                .withRequestBody(equalToJson("""
                        {"vibration": 1.0, "current": 4.0}
                        """))
                .willReturn(okJson(NORMAL_RESPONSE)));

        InferenceResponse response = inferenceClient.predict(1.0, 4.0);

        assertThat(response).isEqualTo(new InferenceResponse(false, -0.31, "iforest-v1"));
    }

    @Test
    @DisplayName("모델 서버가 500을 응답하면 InferenceException")
    void givenServerError_whenPredict_thenInferenceException() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH)).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> inferenceClient.predict(1.0, 4.0))
                .isInstanceOf(InferenceException.class)
                .hasCauseInstanceOf(HttpServerErrorException.class);
    }

    @Test
    @DisplayName("응답이 read 타임아웃(500ms)보다 늦으면 타임아웃 시간 안에 InferenceException")
    void givenSlowResponse_whenPredict_thenTimesOut() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH))
                .willReturn(okJson(NORMAL_RESPONSE).withFixedDelay(1_500)));

        long start = System.nanoTime();
        assertThatThrownBy(() -> inferenceClient.predict(1.0, 4.0))
                .isInstanceOf(InferenceException.class)
                .hasCauseInstanceOf(ResourceAccessException.class);
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        assertThat(elapsedMillis).isLessThan(1_000);
    }

    @Test
    @DisplayName("모델 서버가 연결을 끊으면 InferenceException")
    void givenConnectionReset_whenPredict_thenInferenceException() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> inferenceClient.predict(1.0, 4.0))
                .isInstanceOf(InferenceException.class)
                .hasCauseInstanceOf(ResourceAccessException.class);
    }

    @Test
    @DisplayName("500이 10번 연속되면 서킷이 열리고, 다음 호출은 모델 서버에 가지 않는다")
    void givenTenServerErrors_whenPredict_thenCircuitOpensAndSkipsServer() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH)).willReturn(aResponse().withStatus(500)));

        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> inferenceClient.predict(1.0, 4.0)).isInstanceOf(InferenceException.class);
        }

        assertThatThrownBy(() -> inferenceClient.predict(1.0, 4.0))
                .isInstanceOf(InferenceException.class)
                .hasCauseInstanceOf(CallNotPermittedException.class);
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        modelServer.verify(10, postRequestedFor(urlEqualTo(PREDICT_PATH)));
    }

    @Test
    @DisplayName("4xx는 모델 서버 장애로 세지 않아 10번 이상 나도 서킷이 열리지 않는다")
    void givenTenClientErrors_whenPredict_thenCircuitStaysClosed() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH)).willReturn(aResponse().withStatus(422)));

        for (int i = 0; i < 11; i++) {
            assertThatThrownBy(() -> inferenceClient.predict(1.0, 4.0)).isInstanceOf(InferenceException.class);
        }

        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        modelServer.verify(11, postRequestedFor(urlEqualTo(PREDICT_PATH)));
    }
}
