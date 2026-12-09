package com.edgemon.edgemon.alert;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AlertPushTest {

    private static final String ALERT_TOPIC = "/topic/alerts";

    @LocalServerPort
    private int port;

    @Autowired
    private AlertService alertService;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private WebSocketStompClient stompClient;
    private StompSession session;
    private final BlockingQueue<Map<String, Object>> received = new LinkedBlockingQueue<>();

    private Device device;
    private Reading reading;

    @BeforeEach
    void setUp() throws Exception {
        device = deviceRepository.save(new Device("push-device", ApiKeyHasher.hash("test-key")));
        Instant now = Instant.now();
        reading = readingRepository.save(new Reading(1L, now, 3.0, 4.0, now, Duration.ofSeconds(10), device));

        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setMessageConverter(new JacksonJsonMessageConverter()); // 서버가 application/json으로 보냄
        session = connect("http://localhost:" + port);
        session.subscribe(ALERT_TOPIC, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return Map.class;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                received.add((Map<String, Object>) payload);
            }
        });
        waitUntilSubscribed();
    }

    @AfterEach
    void tearDown() {
        if (session != null && session.isConnected()) {
            session.disconnect();
        }
        stompClient.stop();
        alertRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("알림을 저장한 트랜잭션이 커밋되면 구독자에게 알림이 푸시된다")
    void givenSubscriber_whenAlertCommitted_thenPushesAlert() throws Exception {
        transactionTemplate.executeWithoutResult(status ->
                alertService.create(AlertType.ANOMALY, "Anomaly detected", device, reading));

        Map<String, Object> message = received.poll(3, TimeUnit.SECONDS);

        assertThat(message).isNotNull();
        assertThat(message.get("type")).isEqualTo("ANOMALY");
        assertThat(message.get("message")).isEqualTo("Anomaly detected");
        assertThat(message.get("deviceCode")).isEqualTo("push-device");
        assertThat(((Number) message.get("readingId")).longValue()).isEqualTo(reading.getId());
        assertThat(((Number) message.get("id")).longValue()).isPositive();
        assertThat(Instant.parse((String) message.get("createdAt"))).isNotNull(); // ISO-8601 문자열로 직렬화
    }

    @Test
    @DisplayName("알림을 저장한 트랜잭션이 롤백되면 푸시하지 않고 알림도 남지 않는다")
    void givenSubscriber_whenAlertRolledBack_thenDoesNotPush() throws Exception {
        transactionTemplate.executeWithoutResult(status -> {
            alertService.create(AlertType.ANOMALY, "Anomaly detected", device, reading);
            status.setRollbackOnly();
        });

        assertThat(received.poll(1, TimeUnit.SECONDS)).isNull();
        assertThat(alertRepository.count()).isZero();
    }

    @Test
    @DisplayName("트랜잭션 없이 알림을 만들면 예외가 나고 저장·푸시하지 않는다")
    void givenNoTransaction_whenCreateAlert_thenThrows() throws Exception {
        assertThatThrownBy(() -> alertService.create(AlertType.ANOMALY, "Anomaly detected", device, reading))
                .isInstanceOf(IllegalTransactionStateException.class);

        assertThat(received.poll(1, TimeUnit.SECONDS)).isNull();
        assertThat(alertRepository.count()).isZero();
    }

    @Test
    @DisplayName("다른 출처에서 WebSocket에 연결하면 거부된다")
    void givenForeignOrigin_whenConnect_thenRejected() {
        assertThatThrownBy(() -> connect("http://evil.example"))
                .isInstanceOf(ExecutionException.class);
    }

    private StompSession connect(String origin) throws Exception {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin(origin);

        return stompClient.connectAsync("ws://localhost:" + port + "/ws", headers, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    // SUBSCRIBE는 비동기로 브로커에 등록된다. 등록 전에 보낸 알림을 놓치지 않게 잠시 기다린다.
    private void waitUntilSubscribed() throws InterruptedException {
        Thread.sleep(300);
    }
}
