package com.ecommerce.cartservice.event.incoming;

import com.ecommerce.cartservice.event.KafkaTopics;
import com.ecommerce.cartservice.event.incoming.IncomingEventPayloads.OrderConfirmed;
import com.ecommerce.cartservice.event.incoming.IncomingEventPayloads.ProductSnapshot;
import com.ecommerce.cartservice.event.incoming.IncomingEventPayloads.UserProfile;
import com.ecommerce.cartservice.service.CartService;
import com.ecommerce.cartservice.service.UserAndProductCopyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes the events the cart depends on. Each message is handled once: its ID goes into the
 * inbox in the same transaction as its effects. Event types the cart does not use are skipped.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CartEventListeners {

    private final IncomingEventReader parser;
    private final DuplicateEventFilter inbox;
    private final UserAndProductCopyService userAndProductCopyService;
    private final CartService cartService;

    /**
     * Records users who have a profile.
     *
     * @param record the Kafka record
     */
    @KafkaListener(id = "cart-users", topics = KafkaTopics.USERS)
    @Transactional
    public void onUser(ConsumerRecord<String, String> record) {
        IncomingEvent event = parser.envelope(record.value());
        if (!inbox.firstDelivery(event)) {
            return;
        }
        switch (event.type()) {
            case IncomingEventPayloads.USER_REGISTERED, IncomingEventPayloads.USER_UPDATED -> {
                UserProfile user = parser.data(event, UserProfile.class);
                userAndProductCopyService.saveUserCopy(user.userId(), user.name());
            }
            default -> skip(event, record);
        }
    }

    /**
     * Keeps product names, prices and availability current.
     *
     * @param record the Kafka record
     */
    @KafkaListener(id = "cart-products", topics = KafkaTopics.PRODUCTS)
    @Transactional
    public void onProduct(ConsumerRecord<String, String> record) {
        IncomingEvent event = parser.envelope(record.value());
        if (!inbox.firstDelivery(event)) {
            return;
        }
        switch (event.type()) {
            case IncomingEventPayloads.PRODUCT_CREATED, IncomingEventPayloads.PRODUCT_UPDATED -> {
                ProductSnapshot product = parser.data(event, ProductSnapshot.class);
                userAndProductCopyService.saveProductCopy(product.productId(), product.name(), product.price(), product.active(),
                        product.revision());
            }
            default -> skip(event, record);
        }
    }

    /**
     * Empties a cart once its order is confirmed.
     *
     * @param record the Kafka record
     */
    @KafkaListener(id = "cart-orders", topics = KafkaTopics.ORDERS)
    @Transactional
    public void onOrder(ConsumerRecord<String, String> record) {
        IncomingEvent event = parser.envelope(record.value());
        if (!inbox.firstDelivery(event)) {
            return;
        }
        if (IncomingEventPayloads.ORDER_CONFIRMED.equals(event.type())) {
            OrderConfirmed order = parser.data(event, OrderConfirmed.class);
            cartService.emptyCartAfterOrder(order.customerId(), order.cartRevision());
        } else {
            skip(event, record);
        }
    }

    private static void skip(IncomingEvent event, ConsumerRecord<String, String> record) {
        log.debug("Ignoring event type {} on {}", event.type(), record.topic());
    }
}
