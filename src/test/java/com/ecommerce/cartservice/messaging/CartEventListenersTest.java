package com.ecommerce.cartservice.messaging;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ecommerce.cartservice.domain.CartService;
import com.ecommerce.cartservice.domain.DirectoryService;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CartEventListenersTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID PRODUCT = UUID.randomUUID();

    private final EventParser parser = new EventParser(JsonMapper.builder().findAndAddModules().build(),
            Validation.buildDefaultValidatorFactory().getValidator());
    private final Inbox inbox = mock(Inbox.class);
    private final DirectoryService directory = mock(DirectoryService.class);
    private final CartService carts = mock(CartService.class);
    private final CartEventListeners listeners = new CartEventListeners(parser, inbox, directory, carts);

    @Test
    void routesEventsToTheirHandlers() {
        when(inbox.firstDelivery(any())).thenReturn(true);

        listeners.onUser(record(InboundMessages.USER_REGISTERED, "{\"userId\":\"%s\",\"name\":\"Ada\"}".formatted(USER)));
        listeners.onProduct(record(InboundMessages.PRODUCT_UPDATED,
                "{\"productId\":\"%s\",\"name\":\"Lamp\",\"price\":19.99,\"active\":true,\"revision\":2}".formatted(PRODUCT)));
        listeners.onOrder(record(InboundMessages.ORDER_CONFIRMED,
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"cartRevision\":7,\"total\":19.99}".formatted(UUID.randomUUID(), USER)));

        verify(directory).upsertUser(USER, "Ada");
        verify(directory).applyProduct(PRODUCT, "Lamp", new BigDecimal("19.99"), true, 2);
        verify(carts).clearAfterOrder(USER, 7);
    }

    @Test
    void ignoresOtherTypesAndDuplicates() {
        when(inbox.firstDelivery(any())).thenReturn(true);
        listeners.onUser(record("com.ecommerce.users.UserDeleted", "{}"));
        listeners.onProduct(record("com.ecommerce.products.Other", "{}"));
        listeners.onOrder(record("com.ecommerce.orders.OrderPlaced", "{}"));

        when(inbox.firstDelivery(any())).thenReturn(false);
        listeners.onUser(record(InboundMessages.USER_REGISTERED, "{}"));
        listeners.onProduct(record(InboundMessages.PRODUCT_CREATED, "{}"));
        listeners.onOrder(record(InboundMessages.ORDER_CONFIRMED, "{}"));

        verifyNoInteractions(directory, carts);
    }

    @Test
    void invalidPayloadsAreNotRetried() {
        when(inbox.firstDelivery(any())).thenReturn(true);

        assertThatThrownBy(() -> listeners.onProduct(record(InboundMessages.PRODUCT_CREATED,
                "{\"productId\":\"%s\",\"name\":\"\",\"price\":0,\"active\":true,\"revision\":0}".formatted(PRODUCT))))
                .isInstanceOf(NonRetryableEventException.class);
    }

    private static ConsumerRecord<String, String> record(String type, String data) {
        return new ConsumerRecord<>("topic", 0, 0, "key", """
                {"id":"%s","type":"%s","source":"/test","subject":"s","time":"2026-12-05T12:00:00Z",
                 "dataVersion":1,"data":%s}""".formatted(UUID.randomUUID(), type, data));
    }
}
