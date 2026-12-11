package com.example;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.Monolith.AppConfig;
import com.example.Monolith.BaseProduct;
import com.example.Monolith.FraudCheckValidator;
import com.example.Monolith.GiftWrapDecorator;
import com.example.Monolith.NonEmptyOrderValidator;
import com.example.Monolith.Order;
import com.example.Monolith.OrderItem;
import com.example.Monolith.OrderObserver;
import com.example.Monolith.OrderProcessingFacade;
import com.example.Monolith.OrderReceipt;
import com.example.Monolith.PaymentGateway;
import com.example.Monolith.RegularPricing;
import com.example.Monolith.StripePaymentAdapter;
import com.example.Monolith.ValidationHandler;
import com.example.Monolith.VipPricing;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;


public class MonolithTest 
{

    private ValidationHandler validationChain;
    private List<String> notifiedEvents;
    private OrderObserver spyObserver;
    private OrderProcessingFacade facade;

    @BeforeEach
    void setUp() 
    {
        validationChain = new NonEmptyOrderValidator();
        validationChain.setNext(new FraudCheckValidator());

        // Set up a test spy for the Observer pattern
        notifiedEvents = new ArrayList<>();
        spyObserver = (order, totalCharged) ->
                notifiedEvents.add(order.orderId + ":" + String.format("%.2f", totalCharged));

        // Wire the refactored Facade with Dependency Injection
        facade = new OrderProcessingFacade(
                validationChain,
                new StripePaymentAdapter(),
                List.of(spyObserver),
                AppConfig.getInstance()
        );
    }

    @Test
    @DisplayName("Facade: Full checkout with VIP pricing, gift wrap, and express shipping")
    void testPlaceOrderSuccessVip() 
    {
        Order order = new Order.Builder("ORD-1001")
                .email("alex@example.com")
                .addItem(new GiftWrapDecorator(new BaseProduct("Mechanical Keyboard", 120.00)))
                .addItem(new BaseProduct("USB-C Cable", 15.00))
                .express(true)
                .build();

        OrderReceipt receipt = facade.placeOrder(order, new VipPricing());

        // Calculation: (125 + 15) * 0.85 = 119.00; * 1.08 tax = 128.52; + 15.00 shipping = 143.52
        assertTrue(receipt.confirmed());
        assertEquals("ORD-1001", receipt.orderId());
        assertEquals(143.52, receipt.totalCharged(), 0.001);
        assertEquals(List.of("ORD-1001:143.52"), notifiedEvents);
    }

    @Test
    @DisplayName("Facade: Regular pricing without express shipping")
    void testPlaceOrderSuccessRegular() 
    {
        Order order = new Order.Builder("ORD-1002")
                .email("sam@example.com")
                .addItem(new BaseProduct("Mouse", 50.00))
                .express(false)
                .build();

        OrderReceipt receipt = facade.placeOrder(order, new RegularPricing());

        // Calculation: 50.00 * 1.08 tax = 54.00
        assertEquals(54.00, receipt.totalCharged(), 0.001);
        assertEquals(1, notifiedEvents.size());
    }

    @Test
    @DisplayName("Chain of Responsibility: Throws IllegalStateException when order has no items")
    void testEmptyOrderValidationFails() 
    {
        Order emptyOrder = new Order.Builder("ORD-EMPTY")
                .email("Doe@example.com")
                .build();

        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> facade.placeOrder(emptyOrder, new RegularPricing())
        );

        assertEquals("Order has no items.", ex.getMessage());
        assertTrue(notifiedEvents.isEmpty(), "Observers should not be notified on failed validation");
    }

    @Test
    @DisplayName("Chain of Responsibility: Throws SecurityException for blocked fraud domain")
    void testFraudCheckValidationFails() 
    {
        Order fraudOrder = new Order.Builder("ORD-FRAUD")
                .email("attacker@fraud.test")
                .addItem(new BaseProduct("Laptop", 1000.00))
                .build();

        SecurityException ex = assertThrows(
                SecurityException.class,
                () -> facade.placeOrder(fraudOrder, new RegularPricing())
        );

        assertEquals("Blocked email.", ex.getMessage());
        assertTrue(notifiedEvents.isEmpty());
    }

    @Test
    @DisplayName("Facade & Adapter: Throws RuntimeException and skips observers when payment fails")
    void testPaymentFailureAbortsCheckout() 
    {
        PaymentGateway failingGateway = (orderId, amount) -> false;

        OrderProcessingFacade failingFacade = new OrderProcessingFacade(
                validationChain,
                failingGateway,
                List.of(spyObserver),
                AppConfig.getInstance()
        );

        Order order = new Order.Builder("ORD-FAIL")
                .email("alex@example.com")
                .addItem(new BaseProduct("Monitor", 200.00))
                .build();

        RuntimeException ex = assertThrows(
                RuntimeException.class,
                () -> failingFacade.placeOrder(order, new RegularPricing())
        );

        assertTrue(ex.getMessage().contains("ORD-FAIL"));
        assertTrue(notifiedEvents.isEmpty());
    }

    @Test
    @DisplayName("Decorator: Stacks multiple gift wraps accurately")
    void testGiftWrapDecoratorStacking() 
    {
        OrderItem item = new GiftWrapDecorator(
                new GiftWrapDecorator(new BaseProduct("Book", 20.00))
        );

        assertEquals("Book + Gift Wrap + Gift Wrap", item.getDescription());
        assertEquals(30.00, item.getCost(), 0.001);
    }

    @Test
    @DisplayName("Singleton: AppConfig always returns the same instance")
    void testSingletonInstance() 
    {
        AppConfig first = AppConfig.getInstance();
        AppConfig second = AppConfig.getInstance();

        assertSame(first, second);
        assertEquals(0.08, first.getTaxRate(), 0.0001);
    }
}
