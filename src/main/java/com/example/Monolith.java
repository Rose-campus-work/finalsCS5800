package com.example;

import java.util.*;

public class Monolith 
{
    public static void main(String[] args) 
    {
        // Assemble validation chain
        ValidationHandler validator = new NonEmptyOrderValidator();
        validator.setNext(new FraudCheckValidator());

        // Wire monolith facade
        OrderProcessingFacade facade = new OrderProcessingFacade(
                validator,
                new StripePaymentAdapter(),
                List.of(new EmailNotifier(), new WarehouseNotifier()),
                AppConfig.getInstance()
        );

        // Build request using Builder + Decorator
        Order order = new Order.Builder("ORD-1001")
                .email("Doe@example.com")
                .addItem(new GiftWrapDecorator(new BaseProduct("Mechanical Keyboard", 120.00)))
                .addItem(new BaseProduct("USB-C Cable", 15.00))
                .express(true)
                .build();

        // Execute request -> response
        OrderReceipt receipt = facade.placeOrder(order, new VipPricing());
        System.out.println("Response DTO: " + receipt);
    }

    // 1. SINGLETON PATTERN: Centralized application configuration
    static class AppConfig 
    {
        private static AppConfig instance;
        private final double taxRate = 0.08;
        private AppConfig() {}

        public static synchronized AppConfig getInstance() 
        {
            if (instance == null) instance = new AppConfig();
            return instance;
        }

        public double getTaxRate() { return taxRate; }
    }

    // 2. DECORATOR PATTERN: Dynamically add features/costs to order items
    interface OrderItem 
    {
        String getDescription();
        double getCost();
    }

    static class BaseProduct implements OrderItem 
    {
        private final String name;
        private final double price;
        public BaseProduct(String name, double price) { this.name = name; this.price = price; }
        public String getDescription() { return name; }
        public double getCost() { return price; }
    }

    abstract static class ItemDecorator implements OrderItem 
    {
        protected final OrderItem wrapped;
        public ItemDecorator(OrderItem wrapped) { this.wrapped = wrapped; }
    }

    static class GiftWrapDecorator extends ItemDecorator 
    {
        public GiftWrapDecorator(OrderItem wrapped) { super(wrapped); }
        public String getDescription() { return wrapped.getDescription() + " + Gift Wrap"; }
        public double getCost() { return wrapped.getCost() + 5.00; }
    }

    // 3. BUILDER PATTERN: Step-by-step construction of complex Order objects
    static class Order 
    {
        final String orderId;
        final String customerEmail;
        final List<OrderItem> items;
        final boolean expressShipping;

        private Order(Builder b) 
        {
            this.orderId = b.orderId;
            this.customerEmail = b.customerEmail;
            this.items = List.copyOf(b.items);
            this.expressShipping = b.expressShipping;
        }

        static class Builder 
        {
            private final String orderId;
            private String customerEmail = "guest@example.com";
            private final List<OrderItem> items = new ArrayList<>();
            private boolean expressShipping = false;

            public Builder(String orderId) { this.orderId = orderId; }
            public Builder email(String email) { this.customerEmail = email; return this; }
            public Builder addItem(OrderItem item) { this.items.add(item); return this; }
            public Builder express(boolean express) { this.expressShipping = express; return this; }
            public Order build() { return new Order(this); }
        }
    }

    // 4. STRATEGY PATTERN: Interchangeable discount calculation algorithms
    interface PricingStrategy 
    {
        double applyDiscount(double subtotal);
    }

    static class RegularPricing implements PricingStrategy 
    {
        public double applyDiscount(double subtotal) { return subtotal; }
    }

    static class VipPricing implements PricingStrategy 
    {
        public double applyDiscount(double subtotal) { return subtotal * 0.85; } // 15% off
    }

    // 5. CHAIN OF RESPONSIBILITY PATTERN: Sequential order validation pipeline
    abstract static class ValidationHandler 
    {
        protected ValidationHandler next;
        public ValidationHandler setNext(ValidationHandler next) { this.next = next; return next; }
        public void validate(Order order) 
        {
            check(order);
            if (next != null) next.validate(order);
        }
        protected abstract void check(Order order);
    }

    static class NonEmptyOrderValidator extends ValidationHandler 
    {
        protected void check(Order order) 
        {
            if (order.items.isEmpty()) throw new IllegalStateException("Order has no items.");
        }
    }

    static class FraudCheckValidator extends ValidationHandler 
    {
        protected void check(Order order) 
        {
            if (order.customerEmail.endsWith("@fraud.test")) throw new SecurityException("Blocked email.");
        }
    }

    // 6. ADAPTER PATTERN: Adapts a third-party payment SDK to internal PaymentGateway interface
    interface PaymentGateway 
    {
        boolean pay(String orderId, double amount);
    }

    static class LegacyStripeSdk 
    {
        public String executeCharge(int cents, String ref) 
        {
            return "CHARGE_OK:" + ref + ":" + cents;
        }
    }

    static class StripePaymentAdapter implements PaymentGateway //converts dollars to cents and adapts to the legacy SDK
    {
        private final LegacyStripeSdk sdk = new LegacyStripeSdk();
        public boolean pay(String orderId, double amount) 
        {
            int cents = (int) Math.round(amount * 100);
            return sdk.executeCharge(cents, orderId).startsWith("CHARGE_OK");
        }
    }

    // 7. OBSERVER PATTERN: Notify multiple services upon order confirmation
    interface OrderObserver 
    {
        void onOrderConfirmed(Order order, double totalCharged);
    }

    static class EmailNotifier implements OrderObserver 
    {
        public void onOrderConfirmed(Order order, double total) 
        {
            System.out.println("[Email] Sent receipt to " + order.customerEmail + " for $" + String.format("%.2f", total));
        }
    }

    static class WarehouseNotifier implements OrderObserver 
    {
        public void onOrderConfirmed(Order order, double total) 
        {
            System.out.println("[Warehouse] Queued shipment for Order " + order.orderId + " (Express: " + order.expressShipping + ")");
        }
    }

    // Structured immutable response DTO
    record OrderReceipt(String orderId, double totalCharged, boolean confirmed) {}

    // Refactored Facade with Dependency Injection
    static class OrderProcessingFacade 
    {
        private final ValidationHandler validationChain;
        private final PaymentGateway paymentGateway;
        private final List<OrderObserver> observers;
        private final AppConfig config;

        public OrderProcessingFacade(ValidationHandler validationChain, PaymentGateway paymentGateway, List<OrderObserver> observers, AppConfig config) 
        {
            this.validationChain = validationChain;
            this.paymentGateway = paymentGateway;
            this.observers = List.copyOf(observers);
            this.config = config;
        }

        public OrderReceipt placeOrder(Order order, PricingStrategy pricingStrategy) 
        {
            // 1. Validate request via Chain of Responsibility
            validationChain.validate(order);

            // 2. Calculate subtotal using Decorated items + Strategy + Singleton config
            double subtotal = order.items.stream().mapToDouble(OrderItem::getCost).sum();
            double discounted = pricingStrategy.applyDiscount(subtotal);
            double shipping = order.expressShipping ? 15.00 : 0.00;
            double finalTotal = (discounted * (1.0 + config.getTaxRate())) + shipping;

            // 3. Execute payment through Adapter
            boolean paid = paymentGateway.pay(order.orderId, finalTotal);
            if (!paid) 
            {
                throw new RuntimeException("Payment failed for order: " + order.orderId);
            }

            // 4. Notify downstream listeners via Observer
            observers.forEach(observer -> observer.onOrderConfirmed(order, finalTotal));

            // 5. Return structured response
            return new OrderReceipt(order.orderId, finalTotal, true);
        }
    }
}
