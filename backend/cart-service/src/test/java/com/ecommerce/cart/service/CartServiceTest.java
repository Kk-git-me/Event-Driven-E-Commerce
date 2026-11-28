package com.ecommerce.cart.service;

import com.ecommerce.cart.domain.Cart;
import com.ecommerce.cart.domain.CartItem;
import com.ecommerce.cart.repository.CartRepository;
import com.ecommerce.cart.web.dto.AddCartItemRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock
    private CartRepository cartRepository;

    @InjectMocks
    private CartService cartService;

    private UUID buyerId;

    @BeforeEach
    void setUp() {
        buyerId = UUID.randomUUID();
    }

    @Test
    @DisplayName("Should add new item to cart and persist in repository")
    void shouldAddItemToCart() {
        UUID productId = UUID.randomUUID();
        when(cartRepository.findByBuyerId(buyerId)).thenReturn(Optional.empty());

        AddCartItemRequest request = new AddCartItemRequest(productId, 2);
        Cart updatedCart = cartService.addItem(buyerId, request);

        assertNotNull(updatedCart);
        assertEquals(buyerId, updatedCart.getBuyerId());
        assertTrue(updatedCart.getItems().containsKey(productId));
        assertEquals(2, updatedCart.getItems().get(productId).getQuantity());

        verify(cartRepository).save(eq(updatedCart), any());
    }

    @Test
    @DisplayName("Should increment quantity when adding existing item")
    void shouldIncrementExistingItemQuantity() {
        UUID productId = UUID.randomUUID();
        Cart existingCart = new Cart(buyerId);
        existingCart.getItems().put(productId, new CartItem(productId, 2));

        when(cartRepository.findByBuyerId(buyerId)).thenReturn(Optional.of(existingCart));

        cartService.addItem(buyerId, new AddCartItemRequest(productId, 3));

        assertEquals(5, existingCart.getItems().get(productId).getQuantity());
        verify(cartRepository).save(eq(existingCart), any());
    }

    @Test
    @DisplayName("Should remove item from cart")
    void shouldRemoveItem() {
        UUID productId = UUID.randomUUID();
        Cart cart = new Cart(buyerId);
        cart.getItems().put(productId, new CartItem(productId, 2));

        when(cartRepository.findByBuyerId(buyerId)).thenReturn(Optional.of(cart));

        Cart result = cartService.removeItem(buyerId, productId);
        assertFalse(result.getItems().containsKey(productId));
        verify(cartRepository).save(eq(cart), any());
    }

    @Test
    @DisplayName("Should clear cart for buyer")
    void shouldClearCart() {
        cartService.clearCart(buyerId);
        verify(cartRepository).deleteByBuyerId(buyerId);
    }
}
