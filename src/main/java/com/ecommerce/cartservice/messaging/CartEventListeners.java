package com.ecommerce.cartservice.messaging;

import com.ecommerce.cartservice.domain.CartService;
import com.ecommerce.cartservice.domain.DirectoryService;
import com.ecommerce.cartservice.events.Topics;
import com.ecommerce.cartservice.messaging.InboundMessages.OrderConfirmed;
import com.ecommerce.cartservice.messaging.InboundMessages.ProductSnapshot;
import com.ecommerce.cartservice.messaging.InboundMessages.UserProfile;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes the events the cart depends on. Each message is handled once: its ID goes into the
 * inbox in the same transaction as its effects. Event types the cart does not use are skipped.
 */
@Component
public class CartEventListeners {

    private static final Logger log = LoggerFactory.getLogger(CartEventListeners.class);

    private final EventParser parser;
    private final Inbox inbox;
    private final DirectoryService directory;
    private final CartService carts;

    /**
     * Creates the listeners.
     *
     * @param parser reads envelopes and payloads
     * @param inbox drops duplicates
     * @param directory user and product copies
     * @param carts cart rules
     */
    public CartEventListeners(EventParser parser, Inbox inbox, DirectoryService directory, CartService carts) {
        this.parser = parser;
        this.inbox = inbox;
        this.directory = directory;
        this.carts = carts;
    }

    /**
     * Records users who have a profile.
     *
     * @param record the Kafka record
     */
    @KafkaListener(id = "cart-users", topics = Topics.USERS)
    @Transactional
    public void onUser(ConsumerRecord<String, String> record) {
        IncomingEvent event = parser.envelope(record.value());
        if (!inbox.firstDelivery(event)) {
            return;
        }
        switch (event.type()) {
            case InboundMessages.USER_REGISTERED, InboundMessages.USER_UPDATED -> {
                UserProfile user = parser.data(event, UserProfile.class);
                directory.upsertUser(user.userId(), user.name());
            }
            default -> skip(event, record);
        }
    }

    /**
     * Keeps product names, prices and availability current.
     *
     * @param record the Kafka record
     */
    @KafkaListener(id = "cart-products", topics = Topics.PRODUCTS)
    @Transactional
    public void onProduct(ConsumerRecord<String, String> record) {
        IncomingEvent event = parser.envelope(record.value());
        if (!inbox.firstDelivery(event)) {
            return;
        }
        switch (event.type()) {
            case InboundMessages.PRODUCT_CREATED, InboundMessages.PRODUCT_UPDATED -> {
                ProductSnapshot product = parser.data(event, ProductSnapshot.class);
                directory.applyProduct(product.productId(), product.name(), product.price(), product.active(),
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
    @KafkaListener(id = "cart-orders", topics = Topics.ORDERS)
    @Transactional
    public void onOrder(ConsumerRecord<String, String> record) {
        IncomingEvent event = parser.envelope(record.value());
        if (!inbox.firstDelivery(event)) {
            return;
        }
        if (InboundMessages.ORDER_CONFIRMED.equals(event.type())) {
            OrderConfirmed order = parser.data(event, OrderConfirmed.class);
            carts.clearAfterOrder(order.customerId(), order.cartRevision());
        } else {
            skip(event, record);
        }
    }

    private static void skip(IncomingEvent event, ConsumerRecord<String, String> record) {
        log.debug("Ignoring event type {} on {}", event.type(), record.topic());
    }
}
