package com.ecommerce.cartservice.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ecommerce.cartservice.events.CartEvents;
import com.ecommerce.cartservice.events.OutboxWriter;
import com.ecommerce.cartservice.events.Topics;
import com.ecommerce.cartservice.persistence.CartRepository;
import com.ecommerce.cartservice.persistence.KnownProductRepository;
import com.ecommerce.cartservice.persistence.KnownUserRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CartServiceTest {

    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID LAMP = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID CHAIR = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Mock
    private CartRepository carts;
    @Mock
    private KnownUserRepository users;
    @Mock
    private KnownProductRepository products;
    @Mock
    private OutboxWriter outbox;
    @InjectMocks
    private CartService service;

    @BeforeEach
    void setUp() {
        when(users.existsById(USER)).thenReturn(true);
        KnownProduct lamp = new KnownProduct(LAMP, "Lamp", new BigDecimal("24.99"), true, 0);
        KnownProduct chair = new KnownProduct(CHAIR, "Chair", new BigDecimal("80.00"), false, 2);
        when(products.findById(LAMP)).thenReturn(Optional.of(lamp));
        when(products.findById(CHAIR)).thenReturn(Optional.of(chair));
        when(products.findAllById(any())).thenReturn(List.of(lamp, chair));
        when(carts.lock(USER)).thenReturn(Optional.empty());
        when(carts.saveAndFlush(any())).thenAnswer(call -> {
            Cart cart = call.getArgument(0);
            ReflectionTestUtils.setField(cart, "revision", cart.getRevision() + 1);
            return cart;
        });
    }

    @Test
    void addingAnItemCreatesTheCartAndPublishesIt() {
        CartView view = service.setItem(USER, LAMP, 2);

        assertThat(view.revision()).isEqualTo(1);
        assertThat(view.lines()).singleElement().satisfies(line -> {
            assertThat(line.name()).isEqualTo("Lamp");
            assertThat(line.lineTotal()).isEqualByComparingTo("49.98");
        });
        assertThat(view.total()).isEqualByComparingTo("49.98");
        verify(outbox).append(Topics.CARTS, USER.toString(), CartEvents.CHANGED,
                new CartEvents.CartChanged(USER, 1, List.of(new CartEvents.Item(LAMP, 2))));
    }

    @Test
    void rejectsUnregisteredUsersUnknownAndInactiveProducts() {
        UUID stranger = UUID.randomUUID();
        assertThatThrownBy(() -> service.setItem(stranger, LAMP, 1)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("USER_NOT_REGISTERED");
        assertThatThrownBy(() -> service.setItem(USER, UUID.randomUUID(), 1)).isInstanceOf(NotFoundException.class)
                .extracting("code").isEqualTo("PRODUCT_NOT_FOUND");
        assertThatThrownBy(() -> service.setItem(USER, CHAIR, 1)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("PRODUCT_INACTIVE");
        verify(outbox, never()).append(anyString(), anyString(), anyString(), any());
    }

    @Test
    void cartIsLimitedTo50Products() {
        Cart full = new Cart(USER);
        for (int i = 0; i < Cart.MAX_LINES; i++) {
            full.setItem(UUID.randomUUID(), 1);
        }
        when(carts.lock(USER)).thenReturn(Optional.of(full));

        assertThatThrownBy(() -> service.setItem(USER, LAMP, 1)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("CART_FULL");
    }

    @Test
    void firstWriteRaceIsAConflict() {
        org.mockito.Mockito.doThrow(new DataIntegrityViolationException("pk")).when(carts).saveAndFlush(any());

        assertThatThrownBy(() -> service.setItem(USER, LAMP, 1)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("CONCURRENT_UPDATE");
    }

    @Test
    void viewShowsInactiveLinesButLeavesThemOutOfTheTotal() {
        Cart cart = new Cart(USER);
        cart.setItem(LAMP, 1);
        cart.setItem(CHAIR, 1);
        when(carts.findById(USER)).thenReturn(Optional.of(cart));

        CartView view = service.view(USER);

        assertThat(view.lines()).extracting(CartView.Line::available).containsExactly(true, false);
        assertThat(view.total()).isEqualByComparingTo("24.99");
    }

    @Test
    void emptyCartForNewUserAndUnknownProductLines() {
        assertThat(service.view(USER).lines()).isEmpty();

        Cart cart = new Cart(USER);
        UUID ghost = UUID.randomUUID();
        cart.setItem(ghost, 1);
        when(carts.findById(USER)).thenReturn(Optional.of(cart));
        assertThat(service.view(USER).lines()).singleElement().satisfies(line -> {
            assertThat(line.available()).isFalse();
            assertThat(line.name()).isNull();
        });
    }

    @Test
    void removingAndClearingPublishOnlyRealChanges() {
        service.removeItem(USER, LAMP);
        service.clear(USER);
        verify(outbox, never()).append(anyString(), anyString(), anyString(), any());

        Cart cart = new Cart(USER);
        cart.setItem(LAMP, 1);
        cart.setItem(CHAIR, 1);
        when(carts.lock(USER)).thenReturn(Optional.of(cart));
        service.removeItem(USER, LAMP);
        service.clear(USER);
        assertThat(cart.getItems()).isEmpty();
        verify(outbox, org.mockito.Mockito.times(2)).append(anyString(), anyString(), anyString(), any());
    }

    @Test
    void orderConfirmationClearsOnlyTheRevisionThatWasBought() {
        Cart cart = new Cart(USER);
        cart.setItem(LAMP, 1);
        ReflectionTestUtils.setField(cart, "revision", 5L);
        when(carts.lock(USER)).thenReturn(Optional.of(cart));

        service.clearAfterOrder(USER, 4);
        assertThat(cart.getItems()).isNotEmpty();

        service.clearAfterOrder(USER, 5);
        assertThat(cart.getItems()).isEmpty();
        verify(outbox).append(anyString(), anyString(), anyString(), any());
    }

    @Test
    void directoryKeepsNewestProductAndRenamesUsers() {
        DirectoryService directory = new DirectoryService(users, products);
        KnownProduct lamp = products.findById(LAMP).orElseThrow();

        directory.applyProduct(LAMP, "Old", BigDecimal.ONE, false, 0);
        assertThat(lamp.getName()).isEqualTo("Lamp");
        directory.applyProduct(LAMP, "Lamp v2", BigDecimal.TEN, true, 1);
        assertThat(lamp.getPrice()).isEqualByComparingTo("10");

        UUID newProduct = UUID.randomUUID();
        when(products.findById(newProduct)).thenReturn(Optional.empty());
        directory.applyProduct(newProduct, "New", BigDecimal.ONE, true, 0);
        verify(products).save(any(KnownProduct.class));

        KnownUser user = new KnownUser(USER, "Ada");
        when(users.findById(USER)).thenReturn(Optional.of(user));
        directory.upsertUser(USER, "Ada King");
        assertThat(user.getName()).isEqualTo("Ada King");
        when(users.findById(UUID.fromString("00000000-0000-0000-0000-0000000000b2"))).thenReturn(Optional.empty());
        directory.upsertUser(UUID.fromString("00000000-0000-0000-0000-0000000000b2"), "Bob");
        verify(users).save(any(KnownUser.class));
    }
}
