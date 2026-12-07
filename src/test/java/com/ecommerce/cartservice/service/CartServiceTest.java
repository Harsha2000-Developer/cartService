package com.ecommerce.cartservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ecommerce.cartservice.event.KafkaTopics;
import com.ecommerce.cartservice.event.outgoing.CartEvents;
import com.ecommerce.cartservice.event.outgoing.EventPublisher;
import com.ecommerce.cartservice.exception.ConflictException;
import com.ecommerce.cartservice.exception.NotFoundException;
import com.ecommerce.cartservice.model.Cart;
import com.ecommerce.cartservice.model.CartView;
import com.ecommerce.cartservice.model.ProductCopy;
import com.ecommerce.cartservice.model.UserCopy;
import com.ecommerce.cartservice.repository.CartRepository;
import com.ecommerce.cartservice.repository.ProductCopyRepository;
import com.ecommerce.cartservice.repository.UserCopyRepository;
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
    private CartRepository cartRepository;
    @Mock
    private UserCopyRepository userCopyRepository;
    @Mock
    private ProductCopyRepository productCopyRepository;
    @Mock
    private EventPublisher eventPublisher;
    @InjectMocks
    private CartService cartService;

    @BeforeEach
    void setUp() {
        when(userCopyRepository.existsById(USER)).thenReturn(true);
        ProductCopy lamp = new ProductCopy(LAMP, "Lamp", new BigDecimal("24.99"), true, 0);
        ProductCopy chair = new ProductCopy(CHAIR, "Chair", new BigDecimal("80.00"), false, 2);
        when(productCopyRepository.findById(LAMP)).thenReturn(Optional.of(lamp));
        when(productCopyRepository.findById(CHAIR)).thenReturn(Optional.of(chair));
        when(productCopyRepository.findAllById(any())).thenReturn(List.of(lamp, chair));
        when(cartRepository.lock(USER)).thenReturn(Optional.empty());
        when(cartRepository.saveAndFlush(any())).thenAnswer(call -> {
            Cart cart = call.getArgument(0);
            ReflectionTestUtils.setField(cart, "revision", cart.getRevision() + 1);
            return cart;
        });
    }

    @Test
    void addingAnItemCreatesTheCartAndPublishesIt() {
        CartView view = cartService.setItemQuantity(USER, LAMP, 2);

        assertThat(view.revision()).isEqualTo(1);
        assertThat(view.lines()).singleElement().satisfies(line -> {
            assertThat(line.name()).isEqualTo("Lamp");
            assertThat(line.lineTotal()).isEqualByComparingTo("49.98");
        });
        assertThat(view.total()).isEqualByComparingTo("49.98");
        verify(eventPublisher).publish(KafkaTopics.CARTS, USER.toString(), CartEvents.CHANGED,
                new CartEvents.CartChanged(USER, 1, List.of(new CartEvents.Item(LAMP, 2))));
    }

    @Test
    void rejectsUnregisteredUsersUnknownAndInactiveProducts() {
        UUID stranger = UUID.randomUUID();
        assertThatThrownBy(() -> cartService.setItemQuantity(stranger, LAMP, 1)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("USER_NOT_REGISTERED");
        assertThatThrownBy(() -> cartService.setItemQuantity(USER, UUID.randomUUID(), 1)).isInstanceOf(NotFoundException.class)
                .extracting("code").isEqualTo("PRODUCT_NOT_FOUND");
        assertThatThrownBy(() -> cartService.setItemQuantity(USER, CHAIR, 1)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("PRODUCT_INACTIVE");
        verify(eventPublisher, never()).publish(anyString(), anyString(), anyString(), any());
    }

    @Test
    void cartIsLimitedTo50Products() {
        Cart full = new Cart(USER);
        for (int i = 0; i < Cart.MAX_LINES; i++) {
            full.setItem(UUID.randomUUID(), 1);
        }
        when(cartRepository.lock(USER)).thenReturn(Optional.of(full));

        assertThatThrownBy(() -> cartService.setItemQuantity(USER, LAMP, 1)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("CART_FULL");
    }

    @Test
    void firstWriteRaceIsAConflict() {
        org.mockito.Mockito.doThrow(new DataIntegrityViolationException("pk")).when(cartRepository).saveAndFlush(any());

        assertThatThrownBy(() -> cartService.setItemQuantity(USER, LAMP, 1)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("CONCURRENT_UPDATE");
    }

    @Test
    void viewShowsInactiveLinesButLeavesThemOutOfTheTotal() {
        Cart cart = new Cart(USER);
        cart.setItem(LAMP, 1);
        cart.setItem(CHAIR, 1);
        when(cartRepository.findById(USER)).thenReturn(Optional.of(cart));

        CartView view = cartService.getCart(USER);

        assertThat(view.lines()).extracting(CartView.Line::available).containsExactly(true, false);
        assertThat(view.total()).isEqualByComparingTo("24.99");
    }

    @Test
    void emptyCartForNewUserAndUnknownProductLines() {
        assertThat(cartService.getCart(USER).lines()).isEmpty();

        Cart cart = new Cart(USER);
        UUID ghost = UUID.randomUUID();
        cart.setItem(ghost, 1);
        when(cartRepository.findById(USER)).thenReturn(Optional.of(cart));
        assertThat(cartService.getCart(USER).lines()).singleElement().satisfies(line -> {
            assertThat(line.available()).isFalse();
            assertThat(line.name()).isNull();
        });
    }

    @Test
    void removingAndClearingPublishOnlyRealChanges() {
        cartService.removeItem(USER, LAMP);
        cartService.emptyCart(USER);
        verify(eventPublisher, never()).publish(anyString(), anyString(), anyString(), any());

        Cart cart = new Cart(USER);
        cart.setItem(LAMP, 1);
        cart.setItem(CHAIR, 1);
        when(cartRepository.lock(USER)).thenReturn(Optional.of(cart));
        cartService.removeItem(USER, LAMP);
        cartService.emptyCart(USER);
        assertThat(cart.getItems()).isEmpty();
        verify(eventPublisher, org.mockito.Mockito.times(2)).publish(anyString(), anyString(), anyString(), any());
    }

    @Test
    void orderConfirmationClearsOnlyTheRevisionThatWasBought() {
        Cart cart = new Cart(USER);
        cart.setItem(LAMP, 1);
        ReflectionTestUtils.setField(cart, "revision", 5L);
        when(cartRepository.lock(USER)).thenReturn(Optional.of(cart));

        cartService.emptyCartAfterOrder(USER, 4);
        assertThat(cart.getItems()).isNotEmpty();

        cartService.emptyCartAfterOrder(USER, 5);
        assertThat(cart.getItems()).isEmpty();
        verify(eventPublisher).publish(anyString(), anyString(), anyString(), any());
    }

    @Test
    void directoryKeepsNewestProductAndRenamesUsers() {
        UserAndProductCopyService userAndProductCopyService = new UserAndProductCopyService(userCopyRepository, productCopyRepository);
        ProductCopy lamp = productCopyRepository.findById(LAMP).orElseThrow();

        userAndProductCopyService.saveProductCopy(LAMP, "Old", BigDecimal.ONE, false, 0);
        assertThat(lamp.getName()).isEqualTo("Lamp");
        userAndProductCopyService.saveProductCopy(LAMP, "Lamp v2", BigDecimal.TEN, true, 1);
        assertThat(lamp.getPrice()).isEqualByComparingTo("10");

        UUID newProduct = UUID.randomUUID();
        when(productCopyRepository.findById(newProduct)).thenReturn(Optional.empty());
        userAndProductCopyService.saveProductCopy(newProduct, "New", BigDecimal.ONE, true, 0);
        verify(productCopyRepository).save(any(ProductCopy.class));

        UserCopy user = new UserCopy(USER, "Ada");
        when(userCopyRepository.findById(USER)).thenReturn(Optional.of(user));
        userAndProductCopyService.saveUserCopy(USER, "Ada King");
        assertThat(user.getName()).isEqualTo("Ada King");
        when(userCopyRepository.findById(UUID.fromString("00000000-0000-0000-0000-0000000000b2"))).thenReturn(Optional.empty());
        userAndProductCopyService.saveUserCopy(UUID.fromString("00000000-0000-0000-0000-0000000000b2"), "Bob");
        verify(userCopyRepository).save(any(UserCopy.class));
    }
}
