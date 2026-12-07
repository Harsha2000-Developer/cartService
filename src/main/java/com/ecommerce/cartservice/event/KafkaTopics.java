package com.ecommerce.cartservice.event;

/** Kafka topic names used by this service. */
public final class KafkaTopics {

    /** User profile events. Consumed to know who has a profile. */
    public static final String USERS = "users.v1";
    /** Product snapshots. Consumed for names, prices and availability. */
    public static final String PRODUCTS = "products.v1";
    /** Order events. Consumed to empty a cart after checkout. */
    public static final String ORDERS = "orders.v1";
    /** Cart snapshots, keyed by user ID. Published. */
    public static final String CARTS = "carts.v1";

    private KafkaTopics() {}

    /**
     * Name of the dead-letter topic for a consumed topic.
     *
     * @param topic consumed topic
     * @param service this service's name
     * @return for example {@code orders.v1.cartservice.dlt}
     */
    public static String deadLetter(String topic, String service) {
        return topic + "." + service + ".dlt";
    }
}
