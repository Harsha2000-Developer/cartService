package com.ecommerce.cartservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Body for setting a product's quantity.
 *
 * @param quantity 1 to 100
 */
@Schema(name = "CartItemRequest")
public record CartItemRequest(@Schema(example = "2") @NotNull @Min(1) @Max(100) Integer quantity) {}
