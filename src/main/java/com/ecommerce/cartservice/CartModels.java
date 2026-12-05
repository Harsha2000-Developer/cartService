package com.ecommerce.cartservice;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.UUID;

final class CartModels {
    private CartModels() {}

    record ItemInput(@Positive @Max(10_000) int quantity) {}
    record Product(@NotNull Boolean active) {}
    record Line(UUID productId, int quantity) {}
    record Cart(UUID userId, UUID revision, List<Line> items) {}
}
