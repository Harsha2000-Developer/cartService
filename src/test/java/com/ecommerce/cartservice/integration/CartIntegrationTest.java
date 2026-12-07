package com.ecommerce.cartservice.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.cartservice.event.KafkaTopics;
import com.ecommerce.cartservice.event.outgoing.CartEvents;
import com.ecommerce.cartservice.repository.ProductCopyRepository;
import com.ecommerce.cartservice.repository.UserCopyRepository;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The cart against real Postgres and Kafka: user and product events build the local copies, cart
 * changes are published on {@code carts.v1}, and an order confirmation empties the cart it bought.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CartIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private KafkaAdmin kafkaAdmin;
    @Autowired
    private UserCopyRepository userCopyRepository;
    @Autowired
    private ProductCopyRepository productCopyRepository;
    @Autowired
    private JsonMapper json;
    @MockitoBean
    private JwtDecoder jwtDecoder;

    private final ConcurrentLinkedQueue<ConsumerRecord<String, String>> received = new ConcurrentLinkedQueue<>();
    private Thread poller;
    private volatile boolean polling = true;

    @BeforeAll
    void startReading() {
        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaAdmin.getConfigurationProperties().get("bootstrap.servers"),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"), new StringDeserializer(), new StringDeserializer());
        consumer.subscribe(List.of(KafkaTopics.CARTS));
        poller = Thread.ofVirtual().start(() -> {
            while (polling) {
                consumer.poll(Duration.ofMillis(200)).forEach(received::add);
            }
            consumer.close();
        });
    }

    @AfterAll
    void stopReading() throws InterruptedException {
        polling = false;
        poller.join(5000);
    }

    @Test
    void cartFollowsUsersProductsAndOrders() throws Exception {
        UUID user = UUID.randomUUID();
        UUID lamp = UUID.randomUUID();
        publish(KafkaTopics.USERS, user, "com.ecommerce.users.UserRegistered",
                "{\"userId\":\"%s\",\"name\":\"Ada\"}".formatted(user));
        publish(KafkaTopics.PRODUCTS, lamp, "com.ecommerce.products.ProductCreated",
                "{\"productId\":\"%s\",\"name\":\"Lamp\",\"price\":24.99,\"active\":true,\"revision\":0}".formatted(lamp));
        await().atMost(Duration.ofSeconds(20)).until(() -> userCopyRepository.existsById(user) && productCopyRepository.existsById(lamp));

        String body = mvc.perform(put("/api/v1/carts/" + user + "/items/" + lamp).with(customer(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(49.98))
                .andReturn().getResponse().getContentAsString();
        long revision = json.readTree(body).get("revision").asLong();

        JsonNode changed = await().atMost(Duration.ofSeconds(20)).until(() -> latestCartEvent(user), java.util.Objects::nonNull);
        assertThat(changed.get("type").asString()).isEqualTo(CartEvents.CHANGED);
        assertThat(changed.get("data").get("revision").asLong()).isEqualTo(revision);
        assertThat(changed.get("data").get("items").get(0).get("quantity").asInt()).isEqualTo(2);

        // A price change shows up in the cart.
        publish(KafkaTopics.PRODUCTS, lamp, "com.ecommerce.products.ProductUpdated",
                "{\"productId\":\"%s\",\"name\":\"Lamp\",\"price\":20.00,\"active\":true,\"revision\":1}".formatted(lamp));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> mvc.perform(get("/api/v1/carts/me").with(customer(user)))
                .andExpect(jsonPath("$.total").value(40.0)));

        // A confirmation for an older revision keeps the cart; the bought revision empties it.
        publish(KafkaTopics.ORDERS, UUID.randomUUID(), "com.ecommerce.orders.OrderConfirmed",
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"cartRevision\":%d}".formatted(UUID.randomUUID(), user, revision - 1));
        publish(KafkaTopics.ORDERS, UUID.randomUUID(), "com.ecommerce.orders.OrderConfirmed",
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"cartRevision\":%d}".formatted(UUID.randomUUID(), user, revision));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> mvc.perform(get("/api/v1/carts/me").with(customer(user)))
                .andExpect(jsonPath("$.items").isEmpty()));
    }

    @Test
    void usersWithoutAProfileCannotAddItems() throws Exception {
        UUID stranger = UUID.randomUUID();
        mvc.perform(put("/api/v1/carts/" + stranger + "/items/" + UUID.randomUUID()).with(customer(stranger))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USER_NOT_REGISTERED"));
    }

    private JsonNode latestCartEvent(UUID user) {
        return received.stream().filter(record -> user.toString().equals(record.key()))
                .reduce((first, second) -> second).map(record -> json.readTree(record.value())).orElse(null);
    }

    private void publish(String topic, UUID key, String type, String data) {
        kafka.send(topic, key.toString(), """
                {"id":"%s","type":"%s","source":"/test","subject":"%s","time":"2026-12-05T12:00:00Z",
                 "dataVersion":1,"data":%s}""".formatted(UUID.randomUUID(), type, key, data)).join();
    }

    private static RequestPostProcessor customer(UUID id) {
        return jwt().jwt(token -> token.subject(id.toString())).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }
}
