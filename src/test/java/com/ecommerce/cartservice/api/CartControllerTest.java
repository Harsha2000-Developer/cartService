package com.ecommerce.cartservice.api;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.cartservice.domain.CartService;
import com.ecommerce.cartservice.domain.CartView;
import com.ecommerce.cartservice.domain.ConflictException;
import com.ecommerce.cartservice.security.ProblemSecurityHandler;
import com.ecommerce.cartservice.security.SecurityConfig;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(CartController.class)
@Import({SecurityConfig.class, ProblemSecurityHandler.class})
class CartControllerTest {

    private static final UUID SELF = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final UUID LAMP = UUID.randomUUID();

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private CartService carts;
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void returnsCallersCartWithLinesAndTotal() throws Exception {
        when(carts.view(SELF)).thenReturn(cart(SELF));

        mvc.perform(get("/api/v1/carts/me").with(customer(SELF)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(3))
                .andExpect(jsonPath("$.items[0].name").value("Lamp"))
                .andExpect(jsonPath("$.items[0].lineTotal").value(49.98))
                .andExpect(jsonPath("$.total").value(49.98));
    }

    @Test
    void usersCanOnlyTouchTheirOwnCartButAdminsCanTouchAny() throws Exception {
        mvc.perform(get("/api/v1/carts/" + OTHER).with(customer(SELF))).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/carts/" + OTHER + "/items/" + LAMP).with(customer(SELF))
                .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}")).andExpect(status().isForbidden());

        when(carts.view(OTHER)).thenReturn(cart(OTHER));
        mvc.perform(get("/api/v1/carts/" + OTHER).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/carts/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void setsQuantityAndValidatesIt() throws Exception {
        when(carts.setItem(SELF, LAMP, 2)).thenReturn(cart(SELF));

        mvc.perform(put("/api/v1/carts/" + SELF + "/items/" + LAMP).with(customer(SELF))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].quantity").value(2));
        mvc.perform(put("/api/v1/carts/" + SELF + "/items/" + LAMP).with(customer(SELF))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":101}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("quantity"));
    }

    @Test
    void businessConflictsAre409() throws Exception {
        when(carts.setItem(SELF, LAMP, 1)).thenThrow(new ConflictException("PRODUCT_INACTIVE", "Product is no longer sold"));

        mvc.perform(put("/api/v1/carts/" + SELF + "/items/" + LAMP).with(customer(SELF))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_INACTIVE"));
    }

    @Test
    void removesItemsAndClears() throws Exception {
        when(carts.removeItem(SELF, LAMP)).thenReturn(new CartView(SELF, 4, List.of(), BigDecimal.ZERO, null));

        mvc.perform(delete("/api/v1/carts/" + SELF + "/items/" + LAMP).with(customer(SELF)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(delete("/api/v1/carts/" + SELF).with(customer(SELF))).andExpect(status().isNoContent());
        verify(carts).clear(SELF);
    }

    private static CartView cart(UUID user) {
        return new CartView(user, 3, List.of(new CartView.Line(LAMP, "Lamp", new BigDecimal("24.99"), 2,
                new BigDecimal("49.98"), true)), new BigDecimal("49.98"), null);
    }

    private static RequestPostProcessor customer(UUID id) {
        return jwt().jwt(token -> token.subject(id.toString())).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }
}
